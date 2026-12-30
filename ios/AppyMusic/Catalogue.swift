import Foundation

/// An artist's own endless lists: one of their songs in any order, one of them and others like them.
struct ArtistLists: Hashable { var shuffle: String?; var mix: String? }

/// Somebody who made a song. Without an `id` they are looked for by name.
struct ArtistRef: Identifiable, Hashable {
    var id: String { (browse ?? "") + name }
    let name: String
    var browse: String?
}

struct ArtistInfo {
    let browse: String, name: String, audience: String, about: String
    let art: String?
    let lists: ArtistLists
    let songs: [Song]
    /// Where all of their songs are listed.
    let all: String?
    let shelves: [YouTubeMusic.Shelf]
    var face: Song { Song(id: "", title: name, artist: name, album: name, duration: 0, art: art) }
}

/// The answer to a search: whoever it is about, and everything else by its kind.
struct Found {
    typealias Tile = YouTubeMusic.Shelf.Tile
    var artist: Tile?
    var lists = ArtistLists()
    /// A few songs of that artist.
    var best: [Song] = []
    var songs: [Song] = [], videos: [Song] = []
    var artists: [Tile] = [], albums: [Tile] = [], playlists: [Tile] = []
    var isEmpty: Bool { artist == nil && songs.isEmpty && videos.isEmpty && artists.isEmpty && albums.isEmpty && playlists.isEmpty }
}

enum Names {
    /// Text as it is compared: no capitals, accents, spaces or punctuation, and KR$NA as it is said.
    static func plain(_ text: String) -> String {
        let said = text.replacingOccurrences(of: #"\$(?=\p{L})|(?<=\p{L})\$"#, with: "s", options: .regularExpression)
        return said.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil).replacingOccurrences(of: #"[^\p{L}\p{M}\p{N}]+"#, with: "", options: .regularExpression)
    }

    /// Whether one becomes the other by no more than `most` letters changed, added, dropped or swapped with the next.
    static func near(_ first: String, _ second: String, _ most: Int) -> Bool {
        let a = Array(first), b = Array(second)
        guard abs(a.count - b.count) <= most else { return false }
        guard !a.isEmpty, !b.isEmpty else { return max(a.count, b.count) <= most }
        var before: [Int] = [], above = Array(0...b.count)
        for i in 1...a.count {
            var row = [Int](repeating: i, count: b.count + 1)
            for j in 1...b.count {
                let change = above[j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1)
                row[j] = min(change, min(above[j], row[j - 1]) + 1)
                if i > 1, j > 1, a[i - 1] == b[j - 2], a[i - 2] == b[j - 1] { row[j] = min(row[j], before[j - 2] + 1) }
            }
            before = above
            above = row
        }
        return above[b.count] <= most
    }

    /// Whether `typed` is `name` give or take a slip: "krshna" for KR$NA.
    static func alike(_ typed: String, _ name: String) -> Bool {
        let a = plain(typed), b = plain(name), short = min(a.count, b.count)
        guard short >= 3 else { return false }
        return near(a, b, short >= 7 ? 2 : short >= 5 ? 1 : 0)
    }

    /// The names in a line such as "Pritam, Arijit Singh & Amitabh Bhattacharya".
    static func split(_ line: String) -> [String] {
        let marked = line.replacingOccurrences(of: #",\s+|\s+&\s+|\s+(feat\.|ft\.)\s+"#, with: "\n", options: [.regularExpression, .caseInsensitive])
        var seen = Set<String>()
        return marked.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty && seen.insert($0).inserted }
    }
}

/// YouTube Music's own search and artist pages.
extension YouTubeMusic {
    typealias Tile = Shelf.Tile
    enum Kind { case song, video, artist, album, playlist }

    private static func kindOf(_ word: String) -> Kind? {
        switch word {
        case "Song": .song
        case "Video": .video
        case "Artist": .artist
        case "Album", "Single", "EP": .album
        case "Playlist": .playlist
        default: nil
        }
    }
    static func isArtist(_ browse: String?) -> Bool { browse?.hasPrefix("UC") == true }
    private static func goes(_ value: Any?) -> String? { (((value as? JSON)?["navigationEndpoint"] as? JSON)?["browseEndpoint"] as? JSON)?["browseId"] as? String }

    enum Row { case song(Song, video: Bool), tile(Tile, Kind) }

    /// One line of results. `by` is whose card it is on, where it does not say so itself.
    static func row(_ item: JSON, by: String? = nil) -> Row? {
        let columns: [JSON] = (item["flexColumns"] as? [JSON] ?? []).compactMap { ($0["musicResponsiveListItemFlexColumnRenderer"] as? JSON)?["text"] as? JSON }
        let title = runs(columns.first).joined()
        guard columns.count > 1, !title.isEmpty else { return nil }
        let line = runs(columns[1]).joined(), parts = line.components(separatedBy: " • "), page = goes(item)
        guard let kind: Kind = kindOf(parts[0]) ?? (isArtist(page) ? .artist : nil) else { return nil }
        let art = pictures(item["thumbnail"] ?? [:]).last
        if kind == .song || kind == .video {
            guard let id = (item["playlistItemData"] as? JSON)?["videoId"] as? String else { return nil }
            let linked = (columns[1]["runs"] as? [JSON] ?? []).filter { isArtist(goes($0)) }.compactMap { $0["text"] as? String }
            let clock = parts.last { $0.range(of: #"^\d+(:\d\d)+$"#, options: .regularExpression) != nil }
            let named = parts.dropFirst().first { $0 != clock && !$0.hasSuffix(" plays") && !$0.hasSuffix(" views") }
            let artist = linked.isEmpty ? named ?? by ?? "YouTube Music" : linked.joined(separator: ", ")
            let long = (clock ?? "").split(separator: ":").compactMap { Double($0) }.reduce(0) { $0 * 60 + $1 }
            return .song(Song(id: "yt:" + id, title: title, artist: artist, album: "", duration: long, art: large(art)), video: kind == .video)
        }
        guard let page else { return nil }
        let fits = kind == .artist ? isArtist(page) : kind == .album ? page.hasPrefix("MPRE") : page.hasPrefix("VL")
        guard fits else { return nil }
        let about = kind == .album ? line : parts.count > 1 ? parts.dropFirst().joined(separator: " • ") : line
        return .tile(Tile(id: page, title: title, subtitle: about, art: large(art), song: nil, browse: page), kind)
    }

    static func large(_ art: String?) -> String? { art?.replacingOccurrences(of: #"=w\d+-h\d+"#, with: "=w800-h800", options: .regularExpression) }

    static func lists(_ value: Any) -> ArtistLists {
        let ends = find("watchPlaylistEndpoint", in: value) + find("watchEndpoint", in: value)
        let ids = ends.compactMap { $0["playlistId"] as? String }
        return ArtistLists(shuffle: ids.first { $0.hasPrefix("RDAO") }, mix: ids.first { $0.hasPrefix("RDEM") })
    }

    static func found(in page: JSON) -> Found {
        var out = Found()
        let sections = find("sectionListRenderer", in: page).first?["contents"] as? [JSON] ?? []
        for section in sections {
            if let card = section["musicCardShelfRenderer"] as? JSON {
                let title = runs(card["title"]).joined(), said = runs(card["subtitle"]).joined().components(separatedBy: " • ")
                let page = goes((card["title"] as? JSON).flatMap { ($0["runs"] as? [JSON])?.first })
                guard said[0] == "Artist", let page, isArtist(page) else {
                    // A song, album or list is the answer itself and goes first; what comes with it follows.
                    take(topRow(card), &out)
                    for item in find("musicResponsiveListItemRenderer", in: card) { take(row(item), &out) }
                    continue
                }
                out.artist = Tile(id: page, title: title, subtitle: said.dropFirst().joined(separator: " • "), art: large(pictures(card["thumbnail"] ?? [:]).last), song: nil, browse: page)
                out.lists = lists(card)
                for item in find("musicResponsiveListItemRenderer", in: card) { if case .song(let song, _)? = row(item, by: title) { out.best.append(song) } }
            } else { for item in find("musicResponsiveListItemRenderer", in: section) { take(row(item), &out) } }
        }
        return out
    }

    /// The first answer, which is drawn as a card, read as the line of results it would otherwise be.
    private static func topRow(_ card: JSON) -> Row? {
        func column(_ text: Any?) -> JSON { ["musicResponsiveListItemFlexColumnRenderer": ["text": text ?? JSON()]] }
        let run = ((card["title"] as? JSON)?["runs"] as? [JSON])?.first
        let end = run?["navigationEndpoint"] as? JSON ?? card["onTap"] as? JSON ?? [:]
        let video = find("watchEndpoint", in: end).first?["videoId"] as? String
        return row(["flexColumns": [column(card["title"]), column(card["subtitle"])], "thumbnail": card["thumbnail"] ?? JSON(),
                    "navigationEndpoint": end, "playlistItemData": video.map { ["videoId": $0] } ?? JSON()])
    }

    private static func take(_ row: Row?, _ out: inout Found) {
        switch row {
        case .song(let song, let video)?: if video { out.videos.append(song) } else if !out.songs.contains(where: { $0.id == song.id }) { out.songs.append(song) }
        case .tile(let tile, .artist)?: out.artists.append(tile)
        case .tile(let tile, .album)?: out.albums.append(tile)
        case .tile(let tile, _)?: out.playlists.append(tile)
        case nil: break
        }
    }

    /// The artist called what was typed, where that is not whom the page opens with.
    static func better(_ typed: String, _ found: Found, _ hints: [Row]) -> Tile? {
        if let first = found.artist, Names.alike(typed, first.title) { return nil }
        let hinted = hints.compactMap { row -> Tile? in if case .tile(let tile, .artist) = row { tile } else { nil } }
        let named = (hinted + found.artists).first { Names.alike(typed, $0.title) }
        return named?.id == found.artist?.id ? nil : named
    }

    static func everything(_ words: String) async throws -> Found {
        async let coming = hinted(words)
        var out = found(in: try await ask("search", ["query": words]))
        let hints: [Row] = await coming
        if let artist = better(words, out, hints) {
            if let first = out.artist { out.artists.insert(first, at: 0) }
            let info = try? await self.artist(artist.id)
            out.artist = artist
            out.lists = info?.lists ?? ArtistLists()
            out.best = Array((info?.songs ?? []).prefix(3))
            out.artists.removeAll { $0.id == artist.id }
        }
        return out
    }

    /// What YouTube Music offers while a search is typed, in words and in things.
    private static func hinted(_ words: String) async -> [Row] {
        guard let page = try? await ask("music/get_search_suggestions", ["input": words]) else { return [] }
        return find("musicResponsiveListItemRenderer", in: page).compactMap { row($0) }
    }
    static func suggestions(_ typed: String) async -> [String] {
        guard let page = try? await ask("music/get_search_suggestions", ["input": typed]) else { return [] }
        return find("searchSuggestionRenderer", in: page).map { runs($0["suggestion"]).joined() }.filter { !$0.isEmpty }
    }

    static func artistInfo(_ browse: String, _ page: JSON) -> ArtistInfo? {
        guard let holder = page["header"], let header = find("musicImmersiveHeaderRenderer", in: holder).first ?? find("musicVisualHeaderRenderer", in: holder).first else { return nil }
        let name = runs(header["title"]).joined()
        guard !name.isEmpty else { return nil }
        let shelf = find("musicShelfRenderer", in: page).first
        let songs = (shelf?["contents"] as? [JSON] ?? []).compactMap { entry -> Song? in
            guard let item = entry["musicResponsiveListItemRenderer"] as? JSON, let id = (item["playlistItemData"] as? JSON)?["videoId"] as? String else { return nil }
            let columns = (item["flexColumns"] as? [JSON] ?? []).map { runs(($0["musicResponsiveListItemFlexColumnRenderer"] as? JSON)?["text"]).joined() }
            guard let title = columns.first, !title.isEmpty else { return nil }
            return Song(id: "yt:" + id, title: title, artist: columns.count > 1 && !columns[1].isEmpty ? columns[1] : name, album: "", duration: 0, art: large(pictures(item["thumbnail"] ?? [:]).last))
        }
        let all = ((shelf?["bottomEndpoint"] as? JSON)?["browseEndpoint"] as? JSON)?["browseId"] as? String
        return ArtistInfo(browse: browse, name: name, audience: runs(header["monthlyListenerCount"]).joined(), about: runs(header["description"]).joined(), art: large(pictures(header["thumbnail"] ?? [:]).last),
                          lists: lists(header), songs: songs, all: all?.hasPrefix("VL") == true ? all : nil, shelves: shelves(in: page))
    }

    static func artist(_ browse: String) async throws -> ArtistInfo {
        guard let info = artistInfo(browse, try await ask("browse", ["browseId": browse])) else { throw Failure("YouTube Music has no page for this artist") }
        return info
    }

    /// The page of somebody known by name, or by one of their songs.
    static func artist(_ who: ArtistRef) async throws -> ArtistInfo {
        if let browse = who.browse { return try await artist(browse) }
        let page = try await ask("search", ["query": who.name, "params": "EgWKAQIgAWoSEAUQAxAKEAQQCRAOEBUQEBAR"])
        let all = find("musicResponsiveListItemRenderer", in: page).compactMap { item -> Tile? in if case .tile(let tile, .artist)? = row(item) { tile } else { nil } }
        guard let hit = all.first(where: { Names.plain($0.title) == Names.plain(who.name) }) ?? all.first else { throw Failure("YouTube Music has no page for \(who.name)") }
        return try await artist(hit.id)
    }

    /// Everybody who made a song, each with a page of their own.
    static func makers(_ song: Song) async -> [ArtistRef] {
        let plain = Names.split(song.artist).map { ArtistRef(name: $0) }
        guard song.isYouTube, let answer = try? await ask("next", ["videoId": song.rest, "playlistId": "RDAMVM" + song.rest]),
              let own = find("playlistPanelVideoRenderer", in: answer).first(where: { $0["videoId"] as? String == song.rest }) else { return plain }
        let named = ((own["longBylineText"] as? JSON)?["runs"] as? [JSON] ?? []).compactMap { run -> ArtistRef? in
            guard let browse = goes(run), isArtist(browse), let name = run["text"] as? String else { return nil }
            return ArtistRef(name: name, browse: browse)
        }
        return named.isEmpty ? plain : named
    }

    /// The songs of one of an artist's own endless lists.
    static func listed(_ list: String, musicOnly: Bool) async throws -> [Song] {
        let answer = try await ask("next", ["playlistId": list, "params": list.hasPrefix("RDAO") ? "wAEB8gECGAE%3D" : "wAEB"])
        let rows = find("playlistPanelVideoRenderer", in: answer)
        func isSong(_ item: JSON) -> Bool {
            let type = find("watchEndpointMusicConfig", in: item).first?["musicVideoType"] as? String
            return type == nil || type == "MUSIC_VIDEO_TYPE_ATV"
        }
        let only = musicOnly ? rows.filter(isSong) : rows
        return (only.isEmpty ? rows : only).compactMap { item -> Song? in
            guard let id = item["videoId"] as? String else { return nil }
            return song(id, runs(item["title"]).joined(), runs(item["longBylineText"]), runs(item["lengthText"]).first, item["thumbnail"] ?? [:], strict: false)
        }
    }
}
