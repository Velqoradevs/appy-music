import SwiftUI

struct SearchPage: View {
    @Binding var query: String
    @Environment(Store.self) private var store
    @Environment(Library.self) private var library
    @Environment(Player.self) private var player
    @State private var place = Place.youtube
    @State private var show = Show.all
    @State private var found: Found?
    @State private var own: [Song] = []
    @State private var catalogue: [LinkedTrack] = []
    @State private var words: [String] = []
    /// The search the results are for, once it was sent off with the keyboard or a suggestion.
    @State private var sent = ""
    @State private var busy = false
    @State private var problem: String?
    @State private var notice = ""
    enum Place: String, CaseIterable { case mine = "My Music", youtube = "All" }
    enum Show: String, CaseIterable { case all = "All", songs = "Songs", artists = "Artists", albums = "Albums", playlists = "Playlists", videos = "Videos" }

    private var typed: String { query.trimmingCharacters(in: .whitespaces) }
    private var online: Bool { store.settings.online && place == .youtube }
    private var musicOnly: Bool { store.settings.musicOnly ?? true }

    var body: some View {
        NavigationStack {
            List {
                if store.settings.online { picker }
                if typed.isEmpty { recent } else if online { results } else { mine }
            }
            .listStyle(.plain)
            .overlay { if typed.isEmpty, (store.settings.searches ?? []).isEmpty, place == .youtube { ContentUnavailableView("Find an artist or a song", systemImage: "magnifyingglass", description: Text("On this iPhone, or on YouTube Music")) } }
            .navigationTitle("Search")
            .searchable(text: $query, prompt: "Artists, Songs, Albums")
            .onSubmit(of: .search) { send(typed) }
            .onChange(of: musicOnly) { _, on in if on, show == .videos { show = .all } }
            .task(id: "\(typed)|\(online)") { await look() }
            .task(id: "\(typed)|\(sent)|\(online)") { await suggest() }
        }
    }

    // MARK: What is on the page

    private var picker: some View {
        Picker("Where", selection: $place) { ForEach(Place.allCases, id: \.self) { Text($0.rawValue) } }
            .pickerStyle(.segmented).listRowSeparator(.hidden).listRowBackground(Color.clear)
    }

    @ViewBuilder private var recent: some View {
        let before: [String] = store.settings.searches ?? []
        if place == .mine { songs(library.songs) } else if !before.isEmpty {
            Section {
                ForEach(before, id: \.self) { word in Button { query = word; send(word) } label: { Label(word, systemImage: "clock").foregroundStyle(.primary) } }
                    .onDelete { store.settings.searches?.remove(atOffsets: $0) }
            } header: { HStack { Text("Recent Searches"); Spacer(); Button("Clear") { store.settings.searches = [] }.font(.subheadline) } }
        }
    }

    @ViewBuilder private var mine: some View {
        let hits: [Song] = library.search(typed)
        if hits.isEmpty { Text("Nothing on this iPhone matches “\(typed)”.").foregroundStyle(.secondary).listRowSeparator(.hidden) } else { songs(hits) }
    }

    @ViewBuilder private var results: some View {
        ForEach(words.prefix(4), id: \.self) { word in
            Button { query = word; send(word) } label: { Label(word, systemImage: "magnifyingglass").foregroundStyle(.primary) }.accessibilityIdentifier("suggestion")
        }
        chips
        if !notice.isEmpty { Text(notice).listRowSeparator(.hidden) }
        if let found { answer(found) } else if let problem { Text(problem).foregroundStyle(.secondary).listRowSeparator(.hidden) } else if busy { ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden) }
    }

    private var chips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Show.allCases.filter { $0 != .videos || !musicOnly }, id: \.self) { kind in
                    let on: Bool = kind == show
                    Button { show = kind } label: { Text(kind.rawValue).font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(height: 32).foregroundStyle(on ? AnyShapeStyle(.background) : AnyShapeStyle(.primary)).background(on ? AnyShapeStyle(.primary) : AnyShapeStyle(.quaternary), in: .capsule) }
                        .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }.contentMargins(.horizontal, 20, for: .scrollContent).listRowInsets(EdgeInsets(top: 6, leading: 0, bottom: 6, trailing: 0)).listRowSeparator(.hidden).listRowBackground(Color.clear)
    }

    @ViewBuilder private func answer(_ found: Found) -> some View {
        let wantsSongs: Bool = show == .all || show == .songs
        if show == .all, let artist = found.artist { ArtistCard(artist: artist, lists: found.lists, songs: found.best) }
        // The listener's own come first: they are few, often lossless, and would be lost under YouTube's.
        if wantsSongs { songs(own); songs(found.songs) }
        if show == .all || show == .artists { tiles("Artists", found.artists) }
        if show == .all || show == .albums { tiles("Albums", found.albums) }
        if show == .all || show == .playlists { tiles("Playlists", found.playlists) }
        if !musicOnly, show == .all || show == .videos { songs(found.videos) }
        if wantsSongs { ForEach(catalogue, id: \.self) { track in Button(track.title + " · " + track.artist) { find(track) } } }
        if found.isEmpty, own.isEmpty, catalogue.isEmpty, !busy { Text("Nothing was found for “\(typed)”.").foregroundStyle(.secondary).listRowSeparator(.hidden) }
    }

    @ViewBuilder private func tiles(_ title: String, _ all: [YouTubeMusic.Shelf.Tile]) -> some View {
        if !all.isEmpty { Section { ForEach(all) { TileRow(tile: $0) } } header: { if show == .all { Text(title) } } }
    }

    private func songs(_ all: [Song]) -> some View {
        ForEach(Array(all.enumerated()), id: \.element.id) { i, song in
            SongRow(song: song) {
                remember(typed)
                // A YouTube song starts its own radio; elsewhere the rest of the list follows.
                if song.isYouTube { player.radio(song) } else { player.play(all, from: i) }
            }
        }
    }

    // MARK: Looking

    private func remember(_ word: String) {
        guard word.count > 1 else { return }
        store.settings.searches = Array(([word] + (store.settings.searches ?? []).filter { $0.caseInsensitiveCompare(word) != .orderedSame }).prefix(12))
    }
    private func send(_ word: String) { sent = word; words = []; remember(word) }

    private func suggest() async {
        guard online, typed.count > 1, typed != sent else { words = []; return }
        try? await Task.sleep(for: .milliseconds(180))
        guard !Task.isCancelled else { return }
        let fresh: [String] = await YouTubeMusic.suggestions(typed)
        if !Task.isCancelled { words = fresh }
    }

    private func find(_ track: LinkedTrack) {
        notice = "Finding recording…"
        Task {
            if let match = try? await Importer.look(track, waits: []), let song = match.song { notice = ""; player.radio(song) } else { notice = "No matching recording available" }
        }
    }

    /// The last answer stays until the next one is here, so the page does not blink with every letter.
    private func look() async {
        problem = nil
        notice = ""
        guard online, typed.count > 1 else { found = nil; own = []; catalogue = []; busy = false; return }
        busy = true
        try? await Task.sleep(for: .milliseconds(380))
        guard !Task.isCancelled else { return }
        let asked: String = typed, servers: [Server] = store.settings.servers
        async let extra = try? PlaylistLink.catalogue(asked)
        async let personal = MusicSources.search(asked, servers: servers)
        var page: Found?
        do { page = try await YouTubeMusic.everything(asked) } catch {
            // The plain search still answers where the full page could not be read.
            if let plain = try? await YouTubeMusic.search(asked) { page = Found(songs: plain) } else if !Task.isCancelled { problem = error.localizedDescription }
        }
        guard !Task.isCancelled else { return }
        found = page
        let mineToo: [Song] = await personal, others: [LinkedTrack] = await extra ?? []
        guard !Task.isCancelled else { return }
        var keys = Set<String>()
        own = mineToo.filter { keys.insert(recordingKey($0.title, $0.artist)).inserted }
        for song in (page?.best ?? []) + (page?.songs ?? []) { keys.insert(recordingKey(song.title, song.artist)) }
        // Names from another catalogue only help where YouTube Music brought up little.
        catalogue = (page?.songs.count ?? 0) > 3 ? [] : others.filter { keys.insert(recordingKey($0.title, $0.artist)).inserted }
        if page == nil, !own.isEmpty || !catalogue.isEmpty { found = Found(); problem = nil }
        busy = false
    }
}
