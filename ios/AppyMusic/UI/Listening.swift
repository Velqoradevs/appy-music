import SwiftUI
import UniformTypeIdentifiers

/// What the listener plays most, counted on the phone and told to nobody.
struct ListeningPage: View {
    @Environment(Store.self) private var store
    @Environment(Library.self) private var library
    @Environment(Player.self) private var player

    /// The songs that are still known, the most played first.
    static func top(_ data: Saved, _ local: [Song]) -> [(song: Song, plays: Int)] {
        var known: [String: Song] = [:]
        for song in local + data.recent + data.liked + data.kept + data.playlists.flatMap(\.songs) { known[song.id] = song }
        return data.plays.compactMap { id, count in known[id].map { ($0, count) } }.sorted { ($0.plays, $1.song.title) > ($1.plays, $0.song.title) }
    }

    var body: some View {
        let songs = ListeningPage.top(store.data, library.songs)
        let artists = Dictionary(grouping: songs, by: \.song.artist).map { ($0.key, $0.value.reduce(0) { $0 + $1.plays }) }.sorted { ($0.1, $1.0) > ($1.1, $0.0) }
        let minutes = Int(songs.reduce(0.0) { $0 + $1.song.duration * Double($1.plays) } / 60)
        List {
            Section {
                LabeledContent("Songs Played", value: store.data.plays.values.reduce(0, +).formatted())
                LabeledContent("Time Listened", value: minutes < 120 ? "\(minutes) min" : "\(minutes / 60) hours")
            } footer: { Text("Counted on this iPhone only. Nothing is sent anywhere.") }
            if !artists.isEmpty { Section("Artists") { ForEach(artists.prefix(5), id: \.0) { LabeledContent($0.0, value: "\($0.1)") } } }
            if !songs.isEmpty {
                Section("Songs") {
                    ForEach(songs.prefix(25), id: \.song.id) { one in
                        Button { player.play(songs.map(\.song), from: songs.firstIndex { $0.song.id == one.song.id } ?? 0) } label: {
                            HStack(spacing: 12) {
                                Cover(song: one.song, corner: 6).frame(width: 44)
                                VStack(alignment: .leading) { Text(one.song.title).lineLimit(1); Text(one.song.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1) }
                                Spacer(minLength: 0)
                                Text("\(one.plays)").foregroundStyle(.secondary).monospacedDigit()
                            }.contentShape(.rect)
                        }.buttonStyle(.plain)
                    }
                }
            }
        }.navigationTitle("Your Listening").navigationBarTitleDisplayMode(.inline)
    }
}

struct BackupFile: FileDocument {
    static let readableContentTypes = [UTType.json]
    let bytes: Data
    init(bytes: Data) { self.bytes = bytes }
    init(configuration: ReadConfiguration) throws { bytes = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration _: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: bytes) }
}

struct BackupPage: View {
    @Environment(Store.self) private var store
    @Environment(Player.self) private var player
    @State private var saving = false
    @State private var opening = false
    @State private var said: String?
    var body: some View {
        Form {
            Section { Button("Save a Backup", systemImage: "square.and.arrow.up") { saving = true }; Button("Restore a Backup", systemImage: "square.and.arrow.down") { opening = true } }
                footer: { Text(said ?? "Playlists, favourites, what you play and every setting, in one file. Songs, sign-ins and server passwords are not in it.") }
        }
        .navigationTitle("Backup and Restore").navigationBarTitleDisplayMode(.inline)
        .fileExporter(isPresented: $saving, document: store.backup().map(BackupFile.init), contentType: .json, defaultFilename: "Appy Music Backup") { if case .success = $0 { said = "Saved." } }
        .fileImporter(isPresented: $opening, allowedContentTypes: [.json]) { picked in
            guard case .success(let file) = picked else { return }
            said = store.restore(file) ? "Restored." : "That file is not an Appy Music backup."
            player.applySound()
        }
    }
}
