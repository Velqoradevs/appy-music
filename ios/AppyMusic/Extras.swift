import AVFoundation
import CryptoKit
import SwiftUI

func recordingKey(_ title: String, _ artist: String) -> String {
    func clean(_ value: String) -> String {
        value.lowercased().replacingOccurrences(of: #"official (music )?(audio|video)|\blyrics?\b| - topic"#, with:"", options:.regularExpression)
            .replacingOccurrences(of: #"[^\p{L}\p{M}\p{N}]+"#, with:" ", options:.regularExpression)
            .trimmingCharacters(in:.whitespaces)
    }
    let lead = clean(artist.components(separatedBy:",").first ?? artist)
    var name = clean(title)
    if name.hasPrefix(lead + " ") { name.removeFirst(lead.count + 1) }
    return name + "|" + lead
}

struct OutputProfile: Identifiable, Codable, Equatable {
    var uid: String
    var id: String { uid }
    var name: String
    var matchRate: Bool
    struct Port: Equatable, Sendable { let uid: String, portName: String }
    /// Asks the sound system, which can take its time to answer: never from a page that is being drawn.
    static var connected: Port? {
        AVAudioSession.sharedInstance().currentRoute.outputs.first { $0.portType == .usbAudio }.map { Port(uid: $0.uid, portName: $0.portName) }
    }
    static func look() async -> Port? { await Task.detached(priority: .userInitiated) { connected }.value }
}

struct OutputProfileSection: View {
    @Environment(Store.self) private var store
    @State private var port: OutputProfile.Port?
    @State private var changes = 0
    var body: some View {
        let profiles = Binding<[OutputProfile]>(get: { store.settings.outputProfiles ?? [] },
                                                 set: { store.settings.outputProfiles = $0 })
        Section("Saved USB DACs") {
            if let port, !profiles.wrappedValue.contains(where: { $0.uid == port.uid }) {
                Button("Add " + port.portName) {
                    profiles.wrappedValue.append(OutputProfile(uid: port.uid, name: port.portName, matchRate: store.settings.matchRate))
                }
            } else if profiles.wrappedValue.isEmpty { Text("Connect a USB DAC to save a profile.") }
            ForEach(profiles) { $profile in
                VStack(alignment: .leading) {
                    TextField("DAC name", text: $profile.name)
                    if port?.uid == profile.uid { Text("Connected").font(.caption) }
                    Toggle("Match sample rate", isOn: $profile.matchRate)
                }
            }.onDelete { profiles.wrappedValue.remove(atOffsets: $0) }
        }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification).receive(on: DispatchQueue.main)) { _ in changes += 1 }
        .task(id: changes) { port = await OutputProfile.look() }
    }
}

struct ListeningTime {
    private var id: UUID?
    private var previous = 0.0
    private var elapsed = 0.0
    private var sent = false
    private(set) var started = Date()
    mutating func record(_ key: UUID, position: Double, duration: Double) -> Bool {
        if key != id { self = ListeningTime(); id = key; previous = position }
        let delta = position - previous
        previous = position
        if delta > 0 && delta < 2 { elapsed += delta }
        guard !sent, duration > 30, elapsed >= min(duration / 2, 240) else { return false }
        sent = true
        return true
    }
}

enum LastFM {
    static func request(_ fields: [String:String], key: String, secret: String) async throws -> JSON {
        try Web.check()
        var args = fields
        args["api_key"] = key
        let signature = args.keys.sorted().map { $0 + (args[$0] ?? "") }.joined() + secret
        args["api_sig"] = Insecure.MD5.hash(data: Data(signature.utf8)).map { String(format: "%02x", $0) }.joined()
        args["format"] = "json"
        var parts = URLComponents()
        parts.queryItems = args.map { URLQueryItem(name: $0.key, value: $0.value) }
        var req = URLRequest(url: URL(string: "https://ws.audioscrobbler.com/2.0/")!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        req.httpBody = Data((parts.percentEncodedQuery ?? "").replacingOccurrences(of: "+", with: "%2B").utf8)
        let reply = try await Web.json(req, "Last.fm")
        if reply["error"] != nil { throw Failure(reply["message"] as? String ?? "Last.fm rejected the request") }
        return reply
    }
    static func submit(_ song: Song, started: Date) async throws {
        let sk = Secrets.get("lf-session")
        guard !sk.isEmpty else { return }
        _ = try await request(["method":"track.scrobble", "artist":song.artist, "track":song.title,
                               "timestamp":String(Int(started.timeIntervalSince1970)), "sk":sk],
                              key: Secrets.get("lf-key"), secret: Secrets.get("lf-secret"))
    }
}

struct ScrobblePage: View {
    @Environment(Store.self) private var store
    @State private var key = ""
    @State private var secret = ""
    @State private var username = ""
    @State private var password = ""
    @State private var signed = false
    @State private var message = ""
    @State private var busy = false
    var body: some View {
        Form {
            if signed {
                Toggle("Send listening history", isOn: Binding(get: { store.settings.scrobble == true },
                                                               set: { store.settings.scrobble = $0 }))
                Button("Disconnect", role: .destructive) {
                    store.settings.scrobble = false
                    for name in ["lf-key","lf-secret","lf-session"] { Secrets.set(name, nil) }
                    signed = false
                }
            } else {
                Section("Your Last.fm API credentials") {
                    TextField("API key", text: $key)
                    SecureField("Shared secret", text: $secret)
                    TextField("Username", text: $username)
                    SecureField("Password", text: $password)
                    Button("Connect") {
                        busy = true
                        Task {
                            defer { busy = false; password = "" }
                            do {
                                let result = try await LastFM.request(["method":"auth.getMobileSession","username":username,"password":password], key:key, secret:secret)
                                guard let session = result["session"] as? JSON, let token = session["key"] as? String else { throw Failure("Login failed") }
                                Secrets.set("lf-session",token)
                                Secrets.set("lf-key",key)
                                Secrets.set("lf-secret",secret)
                                store.settings.scrobble = false
                                signed = true
                                message = ""
                                secret = ""
                            } catch { message = error.localizedDescription }
                        }
                    }.disabled([username,password,key,secret].contains(""))
                }.disabled(busy).textInputAutocapitalization(.never).autocorrectionDisabled()
            }
            if !message.isEmpty { Text(message) }
        }.navigationTitle("Last.fm")
        // The keychain can keep one waiting, so it is not asked while the page is made.
        .task { signed = await Task.detached { !Secrets.get("lf-session").isEmpty }.value }
    }
}
