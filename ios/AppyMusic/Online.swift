import AVFoundation
import CryptoKit
import Foundation
import Network
import os
import YouTubeKit

typealias JSON = [String: Any]

enum Web {
    static let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 25
        c.httpAdditionalHeaders = ["User-Agent": "AppyMusic"]
        return URLSession(configuration: c)
    }()

    /// Local Music Only shuts this, and nothing goes out.
    private static let open = OSAllocatedUnfairLock(initialState: true)
    static func allow(_ on: Bool) { open.withLock { $0 = on } }
    static func check() throws { if !open.withLock({ $0 }) { throw Failure("Local Music Only is on. Switch it off under Customise to go online.") } }

    static func json(_ request: URLRequest, _ who: String) async throws -> JSON {
        try check()
        let (data, answer) = try await session.data(for: request)
        let code = (answer as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 || code == 403 { throw Failure("\(who) refused the sign-in") }
        guard (200..<300).contains(code) else { throw Failure("\(who) answered \(code)") }
        guard let json = try? JSONSerialization.jsonObject(with: data) as? JSON else { throw Failure("\(who) sent something unexpected") }
        return json
    }

    static func url(_ base: String, _ query: KeyValuePairs<String, String> = [:]) throws -> URL {
        try check()
        guard var parts = URLComponents(string: base) else { throw Failure("That address is not right") }
        if !query.isEmpty {
            parts.queryItems = query.map { URLQueryItem(name: $0.key, value: $0.value) }
            // URLComponents leaves "+" alone, and servers read it as a space.
            parts.percentEncodedQuery = parts.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        }
        guard let url = parts.url, let host = url.host() else { throw Failure("That address is not right") }
        guard url.scheme == "https" || url.scheme == "http" && near(host) else { throw Failure("Use an https address: this one would send everything unprotected") }
        return url
    }

    /// Plain http only inside the listener's own network, where a home server has no certificate.
    static func near(_ host: String) -> Bool {
        if host == "localhost" || host.hasSuffix(".local") { return true }
        guard let ip = IPv4Address(host) else { return false }
        let b = [UInt8](ip.rawValue)
        return b[0] == 10 || b[0] == 127 || b[0] == 192 && b[1] == 168 || b[0] == 172 && (16..<32).contains(b[1]) || b[0] == 169 && b[1] == 254
    }
}

private extension Dictionary where Key == String, Value == Any {
    func text(_ key: String) -> String? {
        switch self[key] { case let s as String: s; case let n as NSNumber: n.stringValue; case let a as [Any]: a.first as? String; default: nil }
    }
    func obj(_ key: String) -> JSON { self[key] as? JSON ?? [:] }
    func list(_ key: String) -> [JSON] { self[key] as? [JSON] ?? (self[key] as? JSON).map { [$0] } ?? [] }
}

/// Every object called `key`, however deep, in order.
func find(_ key: String, in value: Any) -> [JSON] {
    if let list = value as? [Any] { return list.flatMap { find(key, in: $0) } }
    guard let object = value as? JSON else { return [] }
    if let hit = object[key] as? JSON { return [hit] }
    return object.sorted { $0.key < $1.key }.flatMap { find(key, in: $0.value) }
}

/// Navidrome, Airsonic, Gonic and anything else that speaks Subsonic.
enum Subsonic {
    static func url(_ server: Server, _ method: String, _ extra: KeyValuePairs<String, String> = [:]) throws -> URL {
        // The password itself is never sent: only a hash of it with a fresh salt.
        let salt = UUID().uuidString.prefix(12).lowercased()
        let token = Insecure.MD5.hash(data: Data((Secrets.get("server-" + server.id) + salt).utf8)).map { String(format: "%02x", $0) }.joined()
        let base = server.url.hasSuffix("/") ? String(server.url.dropLast()) : server.url
        let signed = try Web.url("\(base)/rest/\(method).view", ["u": server.user, "t": token, "s": salt, "v": "1.16.1", "c": "AppyMusic", "f": "json"])
        return signed.appending(queryItems: extra.map { URLQueryItem(name: $0.key, value: $0.value) })
    }

    private static func ask(_ server: Server, _ method: String, _ extra: KeyValuePairs<String, String> = [:]) async throws -> JSON {
        let answer = try await Web.json(URLRequest(url: url(server, method, extra)), server.name).obj("subsonic-response")
        guard answer.text("status") == "ok" else { throw Failure(answer.obj("error").text("message") ?? "The server refused") }
        return answer
    }

    static func test(_ server: Server) async throws { _ = try await ask(server, "ping") }

    static func search(_ server: Server, _ query: String) async throws -> [Song] {
        try await ask(server, "search3", ["query": query, "songCount": "50", "artistCount": "0", "albumCount": "0"]).obj("searchResult3").list("song").compactMap { t in
            guard let id = t.text("id") else { return nil }
            return Song(id: "sub:\(server.id):\(id)", title: t.text("title") ?? "", artist: t.text("artist") ?? server.name, album: t.text("album") ?? "",
                        duration: Double(t.text("duration") ?? "") ?? 0, track: Int(t.text("track") ?? "") ?? 0, art: t.text("coverArt").map { "sub:\(server.id):\($0)" })
        }
    }

    /// "sub:<server>:<id>" as its server and id.
    static func parts(_ text: String, _ servers: [Server]) -> (Server, String)? {
        let p = text.split(separator: ":", maxSplits: 2).map(String.init)
        guard p.count == 3, let server = servers.first(where: { $0.id == p[1] }) else { return nil }
        return (server, p[2])
    }
}

enum MusicSources {
    static func search(_ query: String, servers: [Server]) async -> [Song] {
        await withTaskGroup(of: [Song].self) { group in
            for server in servers {
                group.addTask { (try? await Subsonic.search(server, query)) ?? [] }
            }
            for source in RemoteSource.saved {
                group.addTask { (try? await source.results(query)) ?? [] }
            }
            var songs: [Song] = []
            for await batch in group { songs += batch }
            return songs
        }
    }

    static func matches(_ song: Song, servers: [Server]) async -> [Song] {
        let results = await search(song.title + " " + song.artist, servers: servers)
        let key = recordingKey(song.title, song.artist)
        return results.filter {
            song.duration > 0 && $0.duration > 0 && abs(song.duration - $0.duration) <= 3 &&
            recordingKey($0.title, $0.artist) == key && !$0.artist.isEmpty
        }
    }
}

/// YouTube Music's own search, radio and sound, with YouTubeKit for the sound it does not give.
enum YouTubeMusic {
    /// `mine` asks as the listener, and only then is their session sent.
    static func ask(_ path: String, _ body: JSON, mine: Bool = false) async throws -> JSON {
        var request = URLRequest(url: URL(string: "https://music.youtube.com/youtubei/v1/\(path)?prettyPrint=false")!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
        let session = mine ? GoogleSession.current.withLock { $0 } : nil
        if mine, session == nil { throw Failure("Sign in to YouTube Music first") }
        var client: JSON = ["clientName": "WEB_REMIX", "clientVersion": session?.clientVersion ?? "1.20261201.01.00", "hl": "en", "gl": Locale.current.region?.identifier ?? "US"]
        var context: JSON = [:]
        if let session {
            session.sign(&request, origin: "https://music.youtube.com")
            if let visitor = session.visitorData { client["visitorData"] = visitor }
            if let id = session.pageId ?? session.dataSyncId?.components(separatedBy: "||").first, !id.isEmpty { context["user"] = ["onBehalfOfUser": id] }
        }
        context["client"] = client
        request.httpBody = try JSONSerialization.data(withJSONObject: body.merging(["context": context]) { a, _ in a })
        return try await Web.json(request, "YouTube Music")
    }

    static func runs(_ value: Any?) -> [String] { ((value as? JSON)?["runs"] as? [JSON])?.compactMap { $0["text"] as? String } ?? [] }

    static func song(_ id: String, _ title: String, _ about: [String], _ time: String?, _ thumbs: Any, strict: Bool = true) -> Song? {
        // "Artist", " & ", "Artist", " • ", "Album", " • ", "3:45"
        let parts = about.joined().components(separatedBy: " • ")
        let length = (time ?? parts.last ?? "").split(separator: ":").compactMap { Double($0) }.reduce(0) { $0 * 60 + $1 }
        guard !strict || length >= 30 && length <= 1200 else { return nil }
        let art = pictures(thumbs).last
        return Song(id: "yt:" + id, title: title, artist: parts.first ?? "YouTube Music", album: parts.count > 2 ? parts[1] : "", duration: length,
                    art: art?.replacingOccurrences(of: #"=w\d+-h\d+"#, with: "=w800-h800", options: .regularExpression))
    }

    /// The addresses in the first list of thumbnails, smallest first, however deeply it is wrapped.
    static func pictures(_ value: Any) -> [String] {
        guard let object = value as? JSON else { return [] }
        if let list = object["thumbnails"] as? [JSON] { return list.compactMap { $0["url"] as? String } }
        for (_, inner) in object {
            let found = pictures(inner)
            if !found.isEmpty { return found }
        }
        return []
    }

    static func search(_ query: String, videos: Bool = false) async throws -> [Song] {
        let answer = try await ask("search", ["query": query, "params": videos ? "EgWKAQIQAWoKEAkQBRAKEAMQBA==" : "EgWKAQIIAWoKEAkQBRAKEAMQBA=="])
        return find("musicResponsiveListItemRenderer", in: answer).compactMap { item in
            guard let id = (item["playlistItemData"] as? JSON)?["videoId"] as? String else { return nil }
            let columns = (item["flexColumns"] as? [JSON] ?? []).map { runs(($0["musicResponsiveListItemFlexColumnRenderer"] as? JSON)?["text"]) }
            guard columns.count > 1 else { return nil }
            return song(id, columns[0].joined(), columns[1], nil, item["thumbnail"] ?? [:])
        }
    }

    struct Shelf: Identifiable, Hashable {
        struct Tile: Identifiable, Hashable { let id: String; let title, subtitle: String; let art: String?; let song: Song?; let browse: String?
            /// Something for Cover to draw.
            var face: Song { Song(id: "", title: title, artist: "", album: title, duration: 0, art: art) }
        }
        var id: String { title }
        let title: String
        let tiles: [Tile]
    }

    private static func tile(_ node: JSON) -> Shelf.Tile? {
        let title = runs(node["title"]).joined(), about = runs(node["subtitle"])
        guard !title.isEmpty else { return nil }
        let go = node["navigationEndpoint"] as? JSON, art = pictures(node["thumbnailRenderer"] ?? [:]).last
        if let id = (go?["watchEndpoint"] as? JSON)?["videoId"] as? String {
            let who = about.joined().components(separatedBy: " • ").first { $0 != "Song" && $0 != "Video" } ?? ""
            let song = Song(id: "yt:" + id, title: title, artist: who, album: "", duration: 0, art: art)
            return Shelf.Tile(id: id, title: title, subtitle: who, art: art, song: song, browse: nil)
        }
        // Podcast pages have nothing to open here.
        guard let id = (go?["browseEndpoint"] as? JSON)?["browseId"] as? String, id.hasPrefix("VL") || id.hasPrefix("MPRE") || isArtist(id) else { return nil }
        return Shelf.Tile(id: id, title: title, subtitle: about.joined(), art: art, song: nil, browse: id)
    }

    /// The listener's own home feed.
    static func home() async throws -> [Shelf] {
        // Anyone's page while nobody is signed in.
        shelves(in: try await ask("browse", ["browseId": "FEmusic_home"], mine: GoogleSession.current.withLock { $0 != nil }))
    }

    static func shelves(in page: JSON) -> [Shelf] {
        var shelves: [Shelf] = []
        for shelf in find("musicCarouselShelfRenderer", in: page) {
            guard let head = find("title", in: shelf["header"] ?? [:]).first else { continue }
            let title = runs(head).joined()
            var seen = Set<String>(), tiles: [Shelf.Tile] = []
            for entry in shelf["contents"] as? [JSON] ?? [] {
                if let node = entry["musicTwoRowItemRenderer"] as? JSON, let tile = tile(node), seen.insert(tile.id).inserted { tiles.append(tile) }
            }
            if !tiles.isEmpty, !title.isEmpty, !shelves.contains(where: { $0.title == title }) { shelves.append(Shelf(title: title, tiles: tiles)) }
        }
        return shelves
    }

    static func searchLists(_ words: String) async throws -> [Shelf.Tile] {
        let page = try await ask("search", ["query": words])
        var seen = Set<String>()
        return find("musicResponsiveListItemRenderer", in: page).compactMap { item in
            guard let endpoint = item["navigationEndpoint"] as? JSON,
                  let browse = endpoint["browseEndpoint"] as? JSON,
                  let id = browse["browseId"] as? String, id.hasPrefix("VL"), seen.insert(id).inserted,
                  let column = (item["flexColumns"] as? [JSON])?.first?["musicResponsiveListItemFlexColumnRenderer"] as? JSON else { return nil }
            return Shelf.Tile(id:id, title:runs(column["text"]).joined(), subtitle:"Playlist", art:nil, song:nil, browse:id)
        }
    }

    static func savePrivate(_ name: String, ids: [String]) async throws {
        let reply = try await ask("playlist/create", ["title":name, "privacyStatus":"PRIVATE", "videoIds":ids], mine:true)
        guard reply["playlistId"] != nil else { throw Failure("YouTube Music did not create the playlist.") }
    }

    static func deletePrivate(_ id: String) async throws {
        guard id.hasPrefix("VLPL") else { throw Failure("This is a system playlist.") }
        let reply = try await ask("playlist/delete", ["playlistId":String(id.dropFirst(2))], mine:true)
        if reply["error"] != nil { throw Failure("Only the owner can delete this playlist.") }
    }

    static func playlists() async throws -> [Shelf.Tile] {
        let own = find("musicTwoRowItemRenderer", in: try await ask("browse", ["browseId": "FEmusic_liked_playlists"], mine: true)).compactMap(tile)
        var lists: [Shelf.Tile] = [Shelf.Tile(id: "VLLM", title: "Liked Music", subtitle: "Songs you liked on YouTube Music", art: nil, song: nil, browse: "VLLM")]
        for list in own where list.id.hasPrefix("VL") && list.id != "VLLM" { lists.append(list) }
        lists.insert(Shelf.Tile(id:"FEmusic_history", title:"YouTube Music history", subtitle:"Account activity", art:nil, song:nil, browse:"FEmusic_history"), at:0)
        return lists
    }

    /// Every song of a playlist or album, a page at a time.
    static func songs(_ browse: String, mine: Bool = true) async throws -> [Song] {
        try await list(browse, mine: mine).songs
    }

    /// A list behind a link: anyone's if it is public, and the listener's own private ones when they are signed in.
    static func linked(_ id: String) async throws -> LinkedList {
        let browse = id.hasPrefix("VL") ? id : "VL" + id
        var found = (name: "", songs: [Song]())
        do { found = try await list(browse, mine: false) } catch { if GoogleSession.current.withLock({ $0 == nil }) { throw error } }
        if found.songs.isEmpty, GoogleSession.current.withLock({ $0 != nil }) { found = try await list(browse, mine: true) }
        return LinkedList(service: "YouTube", name: found.name.isEmpty ? "YouTube Playlist" : found.name, tracks: found.songs.map { LinkedTrack(title: $0.title, artist: $0.artist, seconds: $0.duration, song: $0) })
    }

    /// Makes a private playlist in the listener's own account.
    static func create(_ title: String, _ videos: [String]) async throws {
        let clean = String(title.filter { $0 != "<" && $0 != ">" }.prefix(150)), batch = 100
        let answer = try await ask("playlist/create", ["title": clean.isEmpty ? "Appy Music" : clean, "description": "", "privacyStatus": "PRIVATE", "videoIds": Array(videos.prefix(batch))], mine: true)
        guard let id = answer["playlistId"] as? String else { throw Failure("YouTube Music did not make the playlist") }
        var rest = Array(videos.dropFirst(batch))
        while !rest.isEmpty {
            let actions = rest.prefix(batch).map { ["action": "ACTION_ADD_VIDEO", "addedVideoId": $0] }
            let edit = try await ask("browse/edit_playlist", ["playlistId": id.hasPrefix("VL") ? String(id.dropFirst(2)) : id, "actions": actions], mine: true)
            // It refuses with a cheerful 200, so the words count as well.
            if let status = edit["status"] as? String, status != "STATUS_SUCCEEDED" { throw Failure("YouTube Music stopped adding songs part of the way") }
            rest.removeFirst(min(batch, rest.count))
        }
    }

    private static func list(_ browse: String, mine: Bool) async throws -> (name: String, songs: [Song]) {
        var page = try await ask("browse", ["browseId": browse], mine: mine)
        let head = find("musicResponsiveHeaderRenderer", in: page).first ?? find("musicDetailHeaderRenderer", in: page).first
        let name = runs(head?["title"]).joined()
        var out: [Song] = [], seen = Set<String>()
        // An album's rows carry no cover of their own; the page's does for all of them.
        let cover = pictures(page).last
        for _ in 0..<40 {
            for row in find("musicResponsiveListItemRenderer", in: page) {
                guard let id = (row["playlistItemData"] as? JSON)?["videoId"] as? String, seen.insert(id).inserted else { continue }
                let columns = (row["flexColumns"] as? [JSON] ?? []).map { runs(($0["musicResponsiveListItemFlexColumnRenderer"] as? JSON)?["text"]) }
                let time = ((row["fixedColumns"] as? [JSON])?.first?["musicResponsiveListItemFixedColumnRenderer"] as? JSON).flatMap { runs($0["text"]).first }
                guard let title = columns.first?.joined(), !title.isEmpty, var song = song(id, title, columns.count > 1 ? columns[1] : [], time, row["thumbnail"] ?? [:], strict: false) else { continue }
                if song.art == nil { song.art = cover }
                out.append(song)
            }
            guard let next = find("continuationItemRenderer", in: page).last, let token = (find("continuationCommand", in: next).first)?["token"] as? String else { break }
            page = try await ask("browse", ["continuation": token], mine: mine)
        }
        return (name, out)
    }

    /// What YouTube Music would play after `song`.
    static func trendingKeys() async throws -> Set<String> {
        let page = try await ask("browse", ["browseId":"FEmusic_explore"])
        var keys = Set<String>()
        for shelf in find("musicCarouselShelfRenderer", in:page) {
            guard let header = find("title",in:shelf["header"] ?? [:]).first else { continue }
            let title = runs(header).joined().lowercased()
            guard title.contains("trending") || title.contains("top songs") else { continue }
            for row in find("musicResponsiveListItemRenderer",in:shelf) {
                let columns = (row["flexColumns"] as? [JSON] ?? []).map { runs(($0["musicResponsiveListItemFlexColumnRenderer"] as? JSON)?["text"]).joined() }
                if columns.count > 1 { keys.insert(recordingKey(columns[0],columns[1].components(separatedBy:" • ")[0])) }
            }
        }
        return keys
    }

    static func radio(_ song: Song, musicOnly: Bool = true) async throws -> [Song] {
        let answer = try await ask("next", ["videoId": song.rest, "playlistId": "RDAMVM" + song.rest])
        return find("playlistPanelVideoRenderer", in: answer).compactMap { item in
            if musicOnly, let type = find("watchEndpointMusicSupportedConfigs", in:item).first?["musicVideoType"] as? String,
               type != "MUSIC_VIDEO_TYPE_ATV" { return nil }
            guard let id = item["videoId"] as? String, id != song.rest else { return nil }
            return self.song(id, runs(item["title"]).joined(), runs(item["longBylineText"]), runs(item["lengthText"]).first, item["thumbnail"] ?? [:])
        }
    }

    /// As YouTube Music's own page asks, as the listener where they are signed in: some networks are turned away without it.
    /// Nil when YouTube offers nothing this way, and YouTubeKit has its say.
    private static func direct(_ id: String, light: Bool) async throws -> URL? {
        let stamp = try await PlayerDecoder.shared.timestamp()
        let body: JSON = ["videoId": id, "contentCheckOk": true, "racyCheckOk": true, "playbackContext": ["contentPlaybackContext": ["signatureTimestamp": stamp]]]
        var offer: AudioOffer?
        if GoogleSession.current.withLock({ $0 != nil }) { offer = AudioOffer.pick((try? await ask("player", body, mine: true)) ?? [:], id, light: light) }
        // A sign-in that has run out does not keep a song from playing.
        if offer == nil { offer = AudioOffer.pick(try await ask("player", body), id, light: light) }
        guard let offer else { return nil }
        guard let cipher = offer.cipher else { return URL(string: offer.url) }
        let plain = try await PlayerDecoder.shared.address(cipher)
        return AudioOffer.isAudioHost(plain) ? URL(string: plain) : nil
    }

    /// The ways to a song's sound. `open` needs nobody to be signed in, and `kit` is YouTubeKit's.
    enum Way { case open, own, kit }

    /// Signed out, YouTube Music's own addresses are refused for nearly every song, so there they are asked for last. An open one
    /// is refused now and then, some only after the first megabyte, and the next is as likely to work as any.
    static func ways(signedIn: Bool) -> [Way] { signedIn ? [.own, .open, .open, .open, .kit] : [.open, .open, .open, .open, .own, .kit] }
    static var ways: [Way] { ways(signedIn: GoogleSession.current.withLock { $0 != nil }) }

    private static let visitor = OSAllocatedUnfairLock<String?>(initialState: nil)

    /// YouTube on Apple's headset, whose addresses come plain and play for anybody.
    private static func anyone(_ id: String, light: Bool) async throws -> URL? {
        try Web.check()
        var client: JSON = ["clientName": "VISIONOS", "clientVersion": "1.02", "deviceMake": "Apple", "deviceModel": "RealityDevice14,1", "osName": "visionOS", "osVersion": "25.6.0.23O471", "platform": "MOBILE", "hl": "en", "gl": Locale.current.region?.identifier ?? "US"]
        func ask(_ path: String, _ body: JSON) async throws -> JSON {
            var request = URLRequest(url: URL(string: "https://www.youtube.com/youtubei/v1/\(path)?prettyPrint=false")!)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; en_US)", forHTTPHeaderField: "User-Agent")
            if let name = client["visitorData"] as? String { request.setValue(name, forHTTPHeaderField: "X-Goog-Visitor-Id") }
            request.httpBody = try JSONSerialization.data(withJSONObject: body.merging(["context": ["client": client]]) { a, _ in a })
            return try await Web.json(request, "YouTube")
        }
        if let known = visitor.withLock({ $0 }) { client["visitorData"] = known } else {
            let made = (try await ask("visitor_id", [:])["responseContext"] as? JSON)?["visitorData"] as? String
            visitor.withLock { $0 = made }
            client["visitorData"] = made
        }
        let answer = try await ask("player", ["videoId": id, "contentCheckOk": true, "racyCheckOk": true])
        guard let offer = AudioOffer.pick(answer, id, light: light), offer.cipher == nil else {
            visitor.withLock { $0 = nil }
            throw Failure(((answer["playabilityStatus"] as? JSON)?["reason"] as? String) ?? "YouTube has no sound for this song")
        }
        return URL(string: offer.url)
    }

    /// AAC, the kind an iPhone plays by itself.
    static func address(_ song: Song, light: Bool, by way: Way = .open) async throws -> URL {
        try Web.check()
        if way == .open { if let url = try await anyone(song.rest, light: light) { return url }; throw Failure("YouTube has no sound for this song") }
        if way == .own { if let url = try await direct(song.rest, light: light) { return url }; throw Failure("YouTube Music has no sound for this song") }
        func ask() async throws -> [YouTubeKit.Stream] { try await YouTube(videoID: song.rest, methods: [.local]).streams.filterAudioOnly().filter { $0.fileExtension == .m4a } }
        var streams: [YouTubeKit.Stream] = []
        do { streams = try await ask() } catch {
            // YouTube turns some networks away unless somebody is signed in. The session is only used when it has to be.
            guard GoogleSession.current.withLock({ $0 != nil }) else { throw Failure("YouTube would not play this without a sign-in. Sign in with Google under Customise, then try again.") }
            do { streams = try await SignedPlayer.during(ask) } catch { throw Failure("YouTube refused this song, even signed in. Trying again later often helps.") }
        }
        guard let stream = light ? streams.lowestAudioBitrateStream() : streams.highestAudioBitrateStream() else { throw Failure("YouTube has no sound for this song") }
        try await stream.waitUntilAvailable()
        return stream.url
    }
}

/// Brings songs to the phone before they play, so Automix can measure them like any other file.
@MainActor @Observable final class Fetcher {
    @ObservationIgnored private let store: Store
    @ObservationIgnored private var busy: [String: Task<URL, Error>] = [:]
    /// Ticks when a download is kept or dropped, so lists can redraw their marks.
    private(set) var changes = 0

    init(store: Store) { self.store = store }

    // MARK: Kept for later

    /// The song arriving now, how many of this run are here, and what went wrong last.
    private(set) var arriving: Song?
    private(set) var done = 0
    private(set) var problem: String?
    @ObservationIgnored private var work: Task<Void, Never>?
    var isBusy: Bool { arriving != nil || !store.data.coming.isEmpty }
    var total: Int { done + store.data.coming.count }

    /// Finds what earlier versions kept, and carries on with what was not finished.
    func resume() {
        Net.begin()
        let known = Set(store.data.kept.map(\.id))
        var seen = known
        let old = (store.data.liked + store.data.recent + store.data.playlists.flatMap(\.songs)).filter { !$0.isLocal && seen.insert($0.id).inserted && Fetcher.inside(Folders.kept, $0) != nil }
        if !old.isEmpty { store.data.kept += old }
        if !store.data.coming.isEmpty, store.settings.online { run() }
        // A new player of YouTube's takes seconds to read, better now than when a song is asked for.
        if store.settings.online { Task.detached(priority: .utility) { _ = try? await PlayerDecoder.shared.timestamp() } }
    }

    /// Keeps all of `songs`, one after another, on beyond the page that asked.
    func keepAll(_ songs: [Song]) {
        var seen = Set(store.data.coming.map(\.id))
        let fresh = songs.filter { !$0.isLocal && !isKept($0) && seen.insert($0.id).inserted }
        guard !fresh.isEmpty else { return }
        if !isBusy { done = 0 }
        problem = nil
        store.data.coming += fresh
        run()
    }

    private func run() {
        guard work == nil else { return }
        work = Task {
            var tries = 0
            while let song = store.data.coming.first, !Task.isCancelled {
                arriving = song
                do {
                    try await keep(song)
                    store.data.coming.removeAll { $0.id == song.id }
                    done += 1; tries = 0; problem = nil
                } catch {
                    if Task.isCancelled { break }
                    // No network stops every song alike. They stay in line until it is back.
                    if !Net.connected { problem = "Waiting for the internet"; try? await Task.sleep(for: .seconds(8)); continue }
                    tries += 1
                    if tries >= 2 { problem = "\(song.title) could not be downloaded"; store.data.coming.removeAll { $0.id == song.id }; tries = 0 }
                }
            }
            arriving = nil
            work = nil
        }
    }

    /// Stops what is on its way. What has arrived stays.
    func stop() { work?.cancel(); work = nil; arriving = nil; store.data.coming = []; problem = nil }

    private static func inside(_ folder: URL, _ song: Song) -> URL? {
        ["flac", "mp3", "m4a", "wav", "aiff"].lazy.map { folder.appending(path: song.fileName + "." + $0) }.first { FileManager.default.fileExists(atPath: $0.path) }
    }

    func file(_ song: Song) -> URL? {
        if song.isLocal { let url = Library.url(song); return FileManager.default.fileExists(atPath: url.path) ? url : nil }
        return Fetcher.inside(Folders.kept, song) ?? Fetcher.inside(Folders.streamed, song)
    }
    func isReady(_ song: Song) -> Bool { file(song) != nil }
    func isKept(_ song: Song) -> Bool { _ = changes; return !song.isLocal && Fetcher.inside(Folders.kept, song) != nil }

    /// The song's file, fetched once however many callers ask.
    func fetch(_ song: Song) async throws -> URL {
        if let file = file(song) {
            try? FileManager.default.setAttributes([.modificationDate: Date.now], ofItemAtPath: file.path)
            return file
        }
        if song.isLocal { throw Failure("This file is gone") }
        try Web.check()
        if let task = busy[song.id] { return try await task.value }
        let light = !store.settings.highQuality, servers = store.settings.servers
        let task = Task.detached { try await Fetcher.save(song, light: light, servers: servers) }
        busy[song.id] = task
        defer { busy[song.id] = nil }
        let url = try await task.value
        trim()
        return url
    }

    func keep(_ song: Song) async throws {
        let from = try await fetch(song)
        if from.deletingLastPathComponent().lastPathComponent != "kept" { try FileManager.default.moveItem(at: from, to: Folders.kept.appending(path: from.lastPathComponent)) }
        await Covers.keep(song, store.settings.servers)
        Task { await AppModel.shared.lyrics.prepare(song) }
        if !store.data.kept.contains(where: { $0.id == song.id }) { store.data.kept.insert(song, at: 0) }
        changes += 1
    }
    func forget(_ song: Song) {
        if let url = Fetcher.inside(Folders.kept, song) { try? FileManager.default.removeItem(at: url); changes += 1 }
        store.data.kept.removeAll { $0.id == song.id }
        if let art = song.art, !store.data.kept.contains(where: { $0.art == art }) { try? FileManager.default.removeItem(at: Covers.keptFile(art)) }
    }
    static var keptBytes: Int { ((try? FileManager.default.contentsOfDirectory(at: Folders.kept, includingPropertiesForKeys: [.fileSizeKey])) ?? []).reduce(0) { $0 + ((try? $1.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0) } }

    private static func files() -> [(URL, Int, Date)] {
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        return ((try? FileManager.default.contentsOfDirectory(at: Folders.streamed, includingPropertiesForKeys: Array(keys))) ?? []).map {
            let v = try? $0.resourceValues(forKeys: keys)
            return ($0, v?.fileSize ?? 0, v?.contentModificationDate ?? .distantPast)
        }
    }
    static var cachedBytes: Int { files().reduce(0) { $0 + $1.1 } }
    private func trim() {
        var size = 0
        for (url, bytes, date) in Fetcher.files().sorted(by: { $0.2 > $1.2 }) {
            size += bytes
            if size > store.settings.cacheMB << 20, date.timeIntervalSinceNow < -900 { try? FileManager.default.removeItem(at: url) }
        }
    }
    func clear(except queue: [Song]) {
        let wanted = Set(queue.map(\.fileName))
        for (url, _, _) in Fetcher.files() where !wanted.contains(url.deletingPathExtension().lastPathComponent) { try? FileManager.default.removeItem(at: url) }
    }

    nonisolated private static func save(_ song: Song, light: Bool, servers: [Server]) async throws -> URL {
        let part = Folders.streamed.appending(path: song.fileName + ".part")
        if song.id.hasPrefix("remote:") {
            try await RemoteSource.download(song, to: part)
        } else if song.isYouTube {
            var upgraded = false
            if !light {
                let matches = await MusicSources.matches(song, servers: servers)
                for candidate in matches.prefix(3) {
                    try Task.checkCancellation()
                    do {
                        if candidate.id.hasPrefix("remote:") {
                            try await RemoteSource.download(candidate, to: part)
                        } else if let (server, id) = Subsonic.parts(candidate.id, servers) {
                            try await whole(Subsonic.url(server, "stream", ["id": id, "format": "raw"]), to: part)
                        } else { continue }
                        let file = try AVAudioFile(forReading: part)
                        let codec = file.fileFormat.streamDescription.pointee.mFormatID
                        if [kAudioFormatFLAC, kAudioFormatAppleLossless, kAudioFormatLinearPCM].contains(codec) {
                            upgraded = true
                            break
                        }
                    } catch {
                        try Task.checkCancellation()
                    }
                    try? FileManager.default.removeItem(at: part)
                }
            }
            if !upgraded {
                var trouble: Error?
                for way in YouTubeMusic.ways {
                    do {
                        try await ranged(YouTubeMusic.address(song, light: light, by: way), to: part)
                        trouble = nil
                        break
                    } catch {
                        try Task.checkCancellation()
                        trouble = error
                        // It has had enough of this phone for now, and asking on would only make that longer.
                        if error.localizedDescription.contains("429") { break }
                    }
                }
                if let trouble { throw trouble }
            }
        } else {
            guard let (server, id) = Subsonic.parts(song.id, servers) else { throw Failure("Its server has been removed") }
            var addresses = [try Subsonic.url(server, "stream", light ? ["id": id, "maxBitRate": "128", "format": "mp3"] : ["id": id, "format": "raw"])]
            while true {
                do { try await whole(addresses.removeFirst(), to: part); break } catch { if addresses.isEmpty { throw error } }
            }
        }
        guard let kind = sniff(part) else { try? FileManager.default.removeItem(at: part); throw Failure("That is not a kind of sound an iPhone can play") }
        let to = Folders.streamed.appending(path: song.fileName + "." + kind)
        try? FileManager.default.removeItem(at: to)
        try FileManager.default.moveItem(at: part, to: to)
        if kind == "m4a" { try await Fetcher.settle(to, expecting: song.duration) }
        return to
    }

    /// YouTube sends its sound in fragments, which the audio engine cannot always seek in. Repacked, not re-encoded.
    nonisolated static func settle(_ file: URL, expecting seconds: Double) async throws {
        if let audio = try? AVAudioFile(forReading: file), Double(audio.length) / audio.fileFormat.sampleRate > max(1, seconds * 0.9) { return }
        let whole = file.deletingPathExtension().appendingPathExtension("whole.m4a")
        try? FileManager.default.removeItem(at: whole)
        guard let export = AVAssetExportSession(asset: AVURLAsset(url: file), presetName: AVAssetExportPresetPassthrough) else { throw Failure("This song could not be unpacked") }
        do { try await export.export(to: whole, as: .m4a) } catch { try? FileManager.default.removeItem(at: file); throw error }
        _ = try FileManager.default.replaceItemAt(file, withItemAt: whole)
    }

    nonisolated private static func whole(_ url: URL, to file: URL) async throws {
        let (temp, answer) = try await Web.session.download(from: url)
        let code = (answer as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(code) else { throw Failure(code == 401 || code == 403 ? "The server refused this song" : "The server answered \(code)") }
        try? FileManager.default.removeItem(at: file)
        try FileManager.default.moveItem(at: temp, to: file)
    }

    /// In ranges: YouTube slows a request for the whole file to about playing speed.
    nonisolated private static func ranged(_ url: URL, to file: URL) async throws {
        FileManager.default.createFile(atPath: file.path, contents: nil)
        let out = try FileHandle(forWritingTo: file)
        defer { try? out.close() }
        var at = 0
        while true {
            var request = URLRequest(url: url)
            request.setValue("bytes=\(at)-\(at + (1 << 20) - 1)", forHTTPHeaderField: "Range")
            let (data, answer) = try await Web.session.data(for: request)
            guard let http = answer as? HTTPURLResponse else { throw Failure("No answer") }
            if http.statusCode == 416 { break }
            if http.statusCode == 403 { PlayerDecoder.shared.stale() }
            guard (200...206).contains(http.statusCode) else { throw Failure("YouTube answered \(http.statusCode)") }
            try out.write(contentsOf: data)
            at += data.count
            let total = http.value(forHTTPHeaderField: "Content-Range").flatMap { $0.split(separator: "/").last }.flatMap { Int($0) }
            if http.statusCode == 200 || data.isEmpty || total.map({ at >= $0 }) == true { break }
        }
        if at == 0 { throw Failure("YouTube sent nothing") }
    }

    /// What a file is by its first bytes, whatever its name says.
    nonisolated static func sniff(_ file: URL) -> String? {
        guard let handle = try? FileHandle(forReadingFrom: file), let head = try? handle.read(upToCount: 12), head.count == 12 else { return nil }
        let text = String(decoding: head, as: Unicode.ASCII.self)
        if text.hasPrefix("fLaC") { return "flac" }
        if text.hasPrefix("RIFF") { return "wav" }
        if text.hasPrefix("FORM") { return "aiff" }
        if text.dropFirst(4).hasPrefix("ftyp") { return "m4a" }
        if text.hasPrefix("ID3") || head[0] == 0xFF && head[1] & 0xE6 == 0xE2 { return "mp3" }
        return nil
    }
}
