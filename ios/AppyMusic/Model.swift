import CryptoKit
import Network
import SwiftUI

/// A song, wherever it lives. The id says where: "file:", "yt:" or "sub:<server>:".
struct Song: Codable, Hashable, Identifiable {
    let id: String
    var title: String
    var artist: String
    var album: String
    var duration: Double
    var track = 0
    /// An https address, or the name of a file in the covers folder.
    var art: String?

    var isLocal: Bool { id.hasPrefix("file:") }
    var isYouTube: Bool { id.hasPrefix("yt:") }
    var rest: String { String(id.drop { $0 != ":" }.dropFirst()) }
    /// A name a file can have, whatever is in the id.
    var fileName: String { SHA256.hash(data: Data(id.utf8)).prefix(16).map { String(format: "%02x", $0) }.joined() }
}

enum SongOrder: String, Codable, CaseIterable {
    case library = "Library Order", title = "Title", artist = "Artist", album = "Album", length = "Length"

    func sorted(_ songs: [Song], reversed: Bool) -> [Song] {
        func words(_ a: String, _ b: String) -> ComparisonResult { a.localizedStandardCompare(b) }
        func compare(_ a: Song, _ b: Song) -> ComparisonResult {
            switch self {
            case .library: return .orderedSame
            case .title: return words(a.title, b.title)
            case .artist: return words(a.artist, b.artist)
            case .album: return words(a.album, b.album)
            case .length: return a.duration == b.duration ? .orderedSame : a.duration < b.duration ? .orderedAscending : .orderedDescending
            }
        }
        if self == .library { return reversed ? Array(songs.reversed()) : songs }
        return songs.sorted { a, b in
            let first = compare(a, b)
            if first != .orderedSame { return first == (reversed ? .orderedDescending : .orderedAscending) }
            // Turning the albums round does not play each of them backwards.
            if self == .album, a.track != b.track { return a.track < b.track }
            let title = words(a.title, b.title)
            return title == .orderedSame ? a.id < b.id : title == .orderedAscending
        }
    }
}

struct Playlist: Codable, Hashable, Identifiable {
    var id = UUID()
    var name: String
    var songs: [Song] = []
}

struct Server: Codable, Hashable, Identifiable {
    var id = UUID().uuidString.prefix(8).lowercased()
    var name: String
    var url: String
    var user: String
}

struct Settings: Codable, Equatable {
    var automix = true
    /// 0 lets the planner choose; 8 and 16 fix the mix to that many bars.
    var phraseBars = 0
    var crossfade = 6.0
    var autoplay = true
    var normalize = true
    var speed = 1.0
    /// Semitones.
    var pitch = 0.0
    var balance = 0.0
    var mono = false
    var karaoke = 0.0
    var equalizer = false
    var bands = [0.0, 0, 0, 0, 0]
    /// 0 follows the phone, 1 light, 2 dark.
    var theme = 0
    var accent = 0
    /// Now Playing's background: 0 the cover, blurred, 1 its colour, 2 black.
    var backdrop = 0
    var movingBackdrop = true
    /// The cover edge to edge at the top of the player, melting into its own blur.
    var fullCover = true
    /// Minutes the open player is left alone, with music on, before Ambient Mode starts by itself. 0 is never.
    var ambientAfter = 0
    /// The sound around the cover, the beat and the sung words in Ambient Mode. Off, it is a still clock.
    var ambientMotion: Bool?
    var wordLyrics = true
    var lyricBlur = true
    var glass = true
    var coverPulse = true
    var icon = ""
    var highQuality = true
    var servers: [Server] = []
    /// Off, only the songs on this iPhone play and the app contacts nothing.
    var online = true
    var updates = true
    var cacheMB = 800
    /// Asks the output for each song's own sample rate, so a DAC is given the sound as it was recorded.
    var musicOnly: Bool?
    /// How Songs in the Library is sorted. Playlists and queues keep their own order.
    var songsSort: SongOrder?
    var songsReversed: Bool?
    var matchRate = true
    var outputProfiles: [OutputProfile]?
    var scrobble: Bool?
    /// What leaves the screen as it scrolls shrinks, fades and goes soft.
    var scrollMotion: Bool?
    /// What was looked for before, latest first.
    var searches: [String]?

    static let accents: [(String, Color)] = [
        ("Rose", Color(red: 1, green: 0.22, blue: 0.4)), ("Orange", .orange), ("Gold", Color(red: 0.9, green: 0.68, blue: 0.2)),
        ("Green", .green), ("Sky", .cyan), ("Blue", .blue), ("Violet", Color(red: 0.55, green: 0.36, blue: 1)),
    ]
    /// Everything the ear can tell apart, for knowing when the sound has to be set again.
    var sound: [Double] { [speed, pitch, balance, mono ? 1 : 0, karaoke, equalizer ? 1 : 0, normalize ? 1 : 0, automix ? 1 : 0, crossfade, Double(phraseBars)] + bands }
    var tint: Color { Settings.accents[min(max(accent, 0), Settings.accents.count - 1)].1 }
}

struct Saved: Codable {
    var settings = Settings()
    var liked: [Song] = []
    var recent: [Song] = []
    /// Songs kept for when there is no internet, and those still on their way.
    var kept: [Song] = []
    var coming: [Song] = []
    var playlists: [Playlist] = []
    var plays: [String: Int] = [:]
    var queue: [Song] = []
    var index = 0
    var place = 0.0
}

/// Everything the listener chose or made, in one file.
@MainActor @Observable final class Store {
    var data: Saved { didSet { Web.allow(data.settings.online); later() } }
    var settings: Settings { get { data.settings } set { data.settings = newValue } }
    @ObservationIgnored private var pending: Task<Void, Never>?
    @ObservationIgnored private let file: URL

    init(file: URL = Folders.support.appending(path: "store.json")) {
        self.file = file
        data = Store.read(file)
        Web.allow(data.settings.online)
    }

    /// Lays what was saved over the defaults, so a file from an older version keeps working.
    static func read(_ file: URL) -> Saved {
        func over(_ base: Any, _ top: Any) -> Any {
            guard var out = base as? [String: Any], let top = top as? [String: Any] else { return top }
            for (key, value) in top { out[key] = out[key].map { over($0, value) } ?? value }
            return out
        }
        guard let bytes = try? Data(contentsOf: file), let saved = try? JSONSerialization.jsonObject(with: bytes),
              let blank = try? JSONSerialization.jsonObject(with: JSONEncoder().encode(Saved())),
              let merged = try? JSONSerialization.data(withJSONObject: over(blank, saved)),
              let read = try? JSONDecoder().decode(Saved.self, from: merged) else { return Saved() }
        return read
    }

    private func later() {
        guard pending == nil else { return }
        pending = Task { try? await Task.sleep(for: .seconds(1)); pending = nil; save() }
    }

    func save() { if let bytes = try? JSONEncoder().encode(data) { try? bytes.write(to: file, options: .atomic) } }

    /// Everything the listener chose and made, for another phone or a fresh start. Sign-ins and server passwords stay in this phone's keychain.
    func backup() -> Data? { try? JSONEncoder().encode(data) }
    /// Puts a backup back. What is playing now is left alone. False when the file is something else.
    func restore(_ file: URL) -> Bool {
        let open = file.startAccessingSecurityScopedResource()
        defer { if open { file.stopAccessingSecurityScopedResource() } }
        guard let bytes = try? Data(contentsOf: file), let top = try? JSONSerialization.jsonObject(with: bytes) as? [String: Any], top["settings"] is [String: Any], top["playlists"] != nil else { return false }
        var back = Store.read(file)
        (back.queue, back.index, back.place, back.kept, back.coming) = (data.queue, data.index, data.place, data.kept, data.coming)
        data = back
        return true
    }

    func isLiked(_ song: Song) -> Bool { data.liked.contains { $0.id == song.id } }
    func toggleLike(_ song: Song) {
        if isLiked(song) { data.liked.removeAll { $0.id == song.id } } else { data.liked.insert(song, at: 0) }
    }
    func played(_ song: Song) {
        data.plays[song.id, default: 0] += 1
        data.recent.removeAll { $0.id == song.id }
        data.recent.insert(song, at: 0)
        data.recent = Array(data.recent.prefix(60))
    }
    func add(_ song: Song, to playlist: Playlist.ID) {
        guard let at = data.playlists.firstIndex(where: { $0.id == playlist }), !data.playlists[at].songs.contains(song) else { return }
        data.playlists[at].songs.append(song)
    }
}

enum Folders {
    static func made(_ url: URL) -> URL { try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true); return url }
    static let support = made(URL.applicationSupportDirectory)
    /// Seen in the Files app, under Appy Music.
    static let music = URL.documentsDirectory
    static let covers = made(support.appending(path: "covers"))
    static let kept = made(support.appending(path: "kept"))
    static let keptCovers = made(support.appending(path: "kept-covers"))
    static let lyrics = made(support.appending(path: "lyrics"))
    static let measured = made(support.appending(path: "measured"))
    static let streamed = made(URL.cachesDirectory.appending(path: "songs"))
}

struct Failure: LocalizedError {
    let text: String
    init(_ text: String) { self.text = text }
    var errorDescription: String? { text }
}

/// Whether there is a way out to the internet at all.
enum Net {
    nonisolated(unsafe) private static let monitor: NWPathMonitor = { let m = NWPathMonitor(); m.start(queue: .global(qos: .utility)); return m }()
    static func begin() { _ = monitor }
    static var connected: Bool { monitor.currentPath.status != .unsatisfied }
}

/// How warm the phone is, for work that can wait.
enum Heat {
    static var high: Bool { ProcessInfo.processInfo.thermalState.rawValue >= ProcessInfo.ThermalState.serious.rawValue }
}

enum Secrets {
    private static func query(_ name: String) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "com.appy.music", kSecAttrAccount: name]
    }
    static func set(_ name: String, _ value: String?) {
        SecItemDelete(query(name) as CFDictionary)
        guard let value, !value.isEmpty else { return }
        var item = query(name)
        item[kSecValueData] = Data(value.utf8)
        item[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(item as CFDictionary, nil)
    }
    static func get(_ name: String) -> String {
        var item = query(name)
        item[kSecReturnData] = true
        var found: CFTypeRef?
        guard SecItemCopyMatching(item as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return "" }
        return String(decoding: data, as: UTF8.self)
    }
}

func clock(_ seconds: Double) -> String {
    let s = max(0, Int(seconds.isFinite ? seconds : 0))
    return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}
