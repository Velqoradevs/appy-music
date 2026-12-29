import SwiftUI
import Foundation

private final class DAVListing: NSObject, XMLParserDelegate {
    var links: [String] = []
    private var href: String?
    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName: String?, attributes: [String:String]) {
        if elementName == "href" { href = "" }
    }
    func parser(_ parser: XMLParser, foundCharacters string: String) { href?.append(string) }
    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName: String?) {
        if elementName == "href", let value = href { links.append(value); href = nil }
    }
}

private final class NoRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) { completionHandler(nil) }
}

struct RemoteSource: Identifiable, Codable, Hashable {
    var id = UUID().uuidString
    var address: String
    var user: String
    var dav: Bool
    static var saved: [RemoteSource] {
        get { (try? JSONDecoder().decode([RemoteSource].self, from: Data(Secrets.get("remote-sources").utf8))) ?? [] }
        set { if let data = try? JSONEncoder().encode(newValue) { Secrets.set("remote-sources",String(decoding:data,as:UTF8.self)) } }
    }
    static let session = URLSession(configuration: .ephemeral, delegate: NoRedirect(), delegateQueue: nil)
    static func secure(_ text: String) throws -> URL {
        guard let url = URL(string:text), url.scheme == "https", url.host != nil, url.user == nil, url.password == nil else {
            throw Failure("Use an HTTPS address without embedded credentials.")
        }
        return url
    }
    func request(_ url: URL) throws -> URLRequest {
        try Web.check()
        let base = try Self.secure(address)
        guard url.scheme == base.scheme, url.host == base.host, url.port == base.port, url.user == nil, url.password == nil else { throw Failure("Unexpected server") }
        var req = URLRequest(url:url)
        if dav && !user.isEmpty {
            let auth = Data((user + ":" + Secrets.get(id)).utf8).base64EncodedString()
            req.setValue("Basic " + auth, forHTTPHeaderField:"Authorization")
        }
        return req
    }
    func results(_ query: String) async throws -> [Song] {
        let base = try Self.secure(address)
        let prefix = "remote:" + id + ":"
        if dav {
            var req = try request(base)
            req.httpMethod = "PROPFIND"
            req.setValue("1", forHTTPHeaderField:"Depth")
            let (data, response) = try await Self.session.data(for:req)
            guard (response as? HTTPURLResponse)?.statusCode == 207 else { throw Failure("Check the WebDAV folder address and account.") }
            let parser = XMLParser(data:data)
            let listing = DAVListing()
            parser.shouldProcessNamespaces = true
            parser.delegate = listing
            guard parser.parse() else { throw Failure("Invalid WebDAV response") }
            return listing.links.compactMap { link in
                guard let url = URL(string:link,relativeTo:base)?.absoluteURL,
                      (try? request(url)) != nil, ["mp3","m4a","flac","wav","aiff"].contains(url.pathExtension.lowercased()) else { return nil }
                let name = url.deletingPathExtension().lastPathComponent
                guard query.isEmpty || name.localizedCaseInsensitiveContains(query) else { return nil }
                return Song(id:prefix + url.absoluteString, title:name, artist:base.host ?? "", album:"", duration:0)
            }
        }
        let req = try request(base.appending(path:"search").appending(queryItems:[URLQueryItem(name:"q",value:query), URLQueryItem(name:"quality",value:"LOSSLESS")]))
        let json = try await Web.json(req,"Add-on")
        return (json["tracks"] as? [JSON] ?? []).compactMap { row in
            guard let key = row["id"] as? String, let name = row["title"] as? String else { return nil }
            return Song(id:prefix + key, title:name, artist:row["artist"] as? String ?? "", album:row["album"] as? String ?? "", duration:row["duration"] as? Double ?? 0)
        }
    }
    static func download(_ song: Song, to file: URL) async throws {
        try Web.check()
        let fields = song.rest.split(separator:":",maxSplits:1)
        guard fields.count == 2, let source = saved.first(where: { $0.id == String(fields[0]) }) else { throw Failure("Source removed") }
        let key = String(fields[1])
        let req: URLRequest
        if source.dav { req = try source.request(secure(key)) }
        else {
            let url = try secure(source.address).appending(path:"stream").appending(component:key).appending(queryItems:[URLQueryItem(name:"quality",value:"LOSSLESS")])
            let info = try await Web.json(source.request(url),"Add-on")
            guard let link = info["url"] as? String, info["encrypted"] as? Bool != true else { throw Failure("Direct audio unavailable") }
            req = URLRequest(url:try secure(link))
        }
        let (temp, response) = try await session.download(for:req)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw Failure("Audio unavailable") }
        try? FileManager.default.removeItem(at:file)
        try FileManager.default.moveItem(at:temp,to:file)
    }
}

struct RemoteMusicPage: View {
    @Environment(Player.self) private var player
    @State private var sources: [RemoteSource] = []
    /// Until they are read, nothing may be added: it would be saved over them.
    @State private var ready = false
    @State private var address = ""
    @State private var user = ""
    @State private var password = ""
    @State private var dav = true
    @State private var query = ""
    @State private var songs: [Song] = []
    @State private var status = ""
    @State private var loading = false
    var body: some View {
        Form {
            Section("Add source") {
                Picker("Type", selection:$dav) { Text("WebDAV").tag(true); Text("Add-on").tag(false) }
                TextField(dav ? "HTTPS folder URL" : "HTTPS add-on base URL", text:$address)
                if dav { TextField("Username",text:$user); SecureField("Password",text:$password) }
                Button("Save") {
                    do {
                        let base = try RemoteSource.secure(address)
                        let source = RemoteSource(address:base.absoluteString,user:dav ? user : "",dav:dav)
                        if dav { Secrets.set(source.id,password) }
                        sources.append(source)
                        RemoteSource.saved = sources
                        address = ""; user = ""; password = ""; status = ""
                    } catch { status = error.localizedDescription }
                }
            }.textInputAutocapitalization(.never).autocorrectionDisabled().disabled(!ready)
            Section("Search or browse") {
                TextField("Song or artist",text:$query)
                ForEach(sources) { source in
                    Button((source.dav ? "WebDAV · " : "Add-on · ") + (URL(string:source.address)?.host ?? "")) {
                        loading = true
                        songs = []
                        status = "Loading…"
                        Task {
                            defer { loading = false }
                            do { songs = try await source.results(query); status = songs.isEmpty ? "No songs" : "" }
                            catch { status = error.localizedDescription }
                        }
                    }
                }.onDelete { offsets in
                    for index in offsets { Secrets.set(sources[index].id,nil) }
                    sources.remove(atOffsets:offsets)
                    RemoteSource.saved = sources
                    songs = []
                }
            }.disabled(loading)
            if !status.isEmpty { Text(status) }
            ForEach(songs) { song in Button(song.title + " · " + song.artist) { player.play([song]) } }
        }.navigationTitle("WebDAV and Add-ons")
        .task {
            guard !ready else { return }
            sources = await Task.detached { RemoteSource.saved }.value
            ready = true
        }
    }
}
