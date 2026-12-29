import SwiftUI

struct Root: View {
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    @State private var tab = Tabs.home
    @State private var query = ""
    @State private var open = false
    enum Tabs { case home, library, search }

    var body: some View {
        @Bindable var player = player
        bar
            // The page moves itself, both ways; the system only lends it the screen.
            .fullScreenCover(isPresented: $open) { NowPlaying { show(false) }.presentationBackground(.clear) }
            .alert("That did not work", isPresented: Binding(get: { player.trouble != nil }, set: { if !$0 { player.trouble = nil } })) { Button("OK") {} } message: { Text(player.trouble ?? "") }
    }

    private func show(_ on: Bool) { var now = Transaction(); now.disablesAnimations = true; withTransaction(now) { open = on } }

    private var tabs: some View {
        TabView(selection: $tab) {
            Tab("Home", systemImage: "house.fill", value: Tabs.home) { Home { query = $0; tab = .search } }
            Tab("Library", systemImage: "music.note.square.stack.fill", value: Tabs.library) { LibraryPage() }
            Tab("Search", systemImage: "magnifyingglass", value: Tabs.search, role: .search) { SearchPage(query: $query) }
        }
    }

    @ViewBuilder private var bar: some View {
        if #available(iOS 26, *) {
            if player.song != nil { tabs.tabBarMinimizeBehavior(.onScrollDown).tabViewBottomAccessory { MiniPlayer { show(true) } } } else { tabs }
        } else {
            tabs.safeAreaInset(edge: .bottom) {
                if player.song != nil { MiniPlayer { show(true) }.padding(.vertical, 6).background(.regularMaterial, in: .rect(cornerRadius: 16)).padding(.horizontal, 10).padding(.bottom, 52) }
            }
        }
    }
}

struct MiniPlayer: View {
    let open: () -> Void
    @Environment(Player.self) private var player
    var body: some View {
        HStack(spacing: 10) {
            Button(action: open) {
                HStack(spacing: 10) {
                    Cover(song: player.song, corner: 6).frame(width: 32).onGeometryChange(for: CGRect.self) { Dock.settled($0.frame(in: .global)) } action: { Dock.shared.cover = $0 }
                    VStack(alignment: .leading, spacing: 0) {
                        Text(player.song?.title ?? "").font(.subheadline.weight(.semibold)).lineLimit(1)
                        Text(player.mix.map { "Mixing from \($0.from.title)" } ?? player.song?.artist ?? "").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }.contentShape(.rect)
            }.buttonStyle(.plain).accessibilityIdentifier("mini")
            if player.loading { ProgressView().frame(width: 36) } else {
                Button { player.toggle() } label: { Image(systemName: player.playing ? "pause.fill" : "play.fill").font(.title3).frame(width: 36, height: 36).contentShape(.rect) }
                    .buttonStyle(.plain).accessibilityLabel(player.playing ? "Pause" : "Play")
            }
            Button { player.next() } label: { Image(systemName: "forward.fill").font(.body).frame(width: 36, height: 36).contentShape(.rect) }
                .buttonStyle(.plain).accessibilityLabel("Next")
        }.padding(.horizontal, 14)
    }
}

struct Home: View {
    let search: (String) -> Void
    @Environment(Store.self) private var store
    @Environment(Library.self) private var library
    @Environment(Player.self) private var player
    @State private var adding = false
    @State private var customising = false
    @Environment(Account.self) private var account
    @State private var feed: [YouTubeMusic.Shelf] = []
    @Environment(Updates.self) private var updates
    private var online: Bool { store.settings.online }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 28) {
                    if let new = updates.found { UpdateCard(update: new) }
                    if library.songs.isEmpty { welcome }
                    if !store.data.recent.isEmpty { shelf("Recently Played", store.data.recent) }
                    let most = store.data.recent.filter { store.data.plays[$0.id, default: 0] > 2 }.sorted { store.data.plays[$0.id]! > store.data.plays[$1.id]! }
                    if most.count > 2 { shelf("On Repeat", most) }
                    if !store.data.liked.isEmpty { shelf("Favourites", store.data.liked) }
                    if !library.songs.isEmpty { shelf("On This iPhone", library.songs) }
                    ForEach(feed) { shelf in FeedShelf(shelf: shelf) }
                }.padding(.vertical, 12)
            }
            .navigationTitle("Home")
            .task(id: "\(account.signedIn) \(online)") { feed = online ? (try? await YouTubeMusic.home()) ?? [] : [] }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) { Button("Add Music", systemImage: "plus") { adding = true } }
                ToolbarItem(placement: .topBarTrailing) { Button("Settings", systemImage: "gearshape") { customising = true } }
            }
            .modifier(Importing(on: $adding))
            .sheet(isPresented: $customising) { Customise() }
        }
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Bring your music").font(.title2.bold())
            Text("Add songs from Files, or copy them to the Appy Music folder there. Or search YouTube Music.").foregroundStyle(.secondary)
            Button("Add Music", systemImage: "plus") { adding = true }.buttonStyle(.borderedProminent).buttonBorderShape(.capsule).controlSize(.large)
        }.padding(20).frame(maxWidth: .infinity, alignment: .leading).background(.quaternary.opacity(0.5), in: .rect(cornerRadius: 22, style: .continuous)).padding(.horizontal, 20)
    }

    private func shelf(_ title: String, _ songs: [Song]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title).font(.title2.bold()).padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(Array(songs.prefix(20).enumerated()), id: \.element.id) { i, song in
                        Button { player.play(Array(songs.prefix(100)), from: i) } label: {
                            VStack(alignment: .leading, spacing: 3) {
                                Cover(song: song, corner: 12).frame(width: 150).padding(.bottom, 4)
                                Text(song.title).font(.subheadline.weight(.medium)).lineLimit(1)
                                Text(song.artist).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                            }.frame(width: 150, alignment: .leading)
                        }.buttonStyle(Press()).contextMenu { SongMenu(song: song) }
                    }
                }.scrollTargetLayout()
            }.contentMargins(.horizontal, 20, for: .scrollContent).scrollTargetBehavior(.viewAligned)
        }
    }
}

/// One row of the listener's YouTube Music home feed.
struct FeedShelf: View {
    let shelf: YouTubeMusic.Shelf
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(shelf.title).font(.title2.bold()).padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 14) {
                    ForEach(shelf.tiles) { tile in FeedTile(tile: tile) }
                }.scrollTargetLayout()
            }.contentMargins(.horizontal, 20, for: .scrollContent).scrollTargetBehavior(.viewAligned)
        }
    }
}

struct FeedTile: View {
    let tile: YouTubeMusic.Shelf.Tile
    @Environment(Player.self) private var player
    var body: some View {
        if let song = tile.song {
            Button { player.radio(song) } label: { card }.buttonStyle(Press()).contextMenu { SongMenu(song: song) }
        } else {
            NavigationLink { YouTubePage(tile: tile) } label: { card }.buttonStyle(Press())
        }
    }
    private var card: some View {
        VStack(alignment: .leading, spacing: 3) {
            Cover(song: tile.face, corner: 12).frame(width: 150).padding(.bottom, 4)
            Text(tile.title).font(.subheadline.weight(.medium)).lineLimit(1)
            Text(tile.subtitle).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
        }.frame(width: 150, alignment: .leading)
    }
}

struct Importing: ViewModifier {
    @Binding var on: Bool
    @Environment(Library.self) private var library
    func body(content: Content) -> some View {
        content.fileImporter(isPresented: $on, allowedContentTypes: [.audio], allowsMultipleSelection: true) { picked in
            if case .success(let urls) = picked { Task { await library.take(urls) } }
        }
    }
}

struct SearchPage: View {
    @Binding var query: String
    @Environment(Store.self) private var store
    @Environment(Library.self) private var library
    @Environment(Player.self) private var player
    @State private var category = 0
    @State private var lists: [YouTubeMusic.Shelf.Tile] = []
    @State private var catalogue: [LinkedTrack] = []
    @State private var notice = ""
    @State private var place = Place.youtube
    @State private var found: [Song] = []
    @State private var busy = false
    @State private var problem: String?
    enum Place: String, CaseIterable { case mine = "My Music", youtube = "All" }

    var body: some View {
        NavigationStack {
            List {
                if store.settings.online { Picker("Where", selection: $place) { ForEach(Place.allCases, id: \.self) { Text($0.rawValue) } }
                    .pickerStyle(.segmented).listRowSeparator(.hidden).listRowBackground(Color.clear) }
                if place == .youtube && store.settings.online {
                    Picker("Category", selection: $category) {
                        Text("Songs").tag(0)
                        Text("Playlists").tag(1)
                        if store.settings.musicOnly == false { Text("Videos").tag(2) }
                    }.pickerStyle(.segmented)
                }
                if !notice.isEmpty { Text(notice) }
                if place == .youtube && store.settings.online && !query.isEmpty && lists.isEmpty && found.isEmpty && catalogue.isEmpty {
                    if busy { ProgressView() } else { Text(problem ?? "No results in this category") }
                }
                ForEach(lists) { list in
                    Button(list.title) {
                        Task {
                            do {
                                let tracks = try await YouTubeMusic.songs(list.id, mine:false)
                                if !tracks.isEmpty { player.play(tracks) } else { notice = "No songs available" }
                            } catch { notice = error.localizedDescription }
                        }
                    }
                }
                ForEach(Array(found.enumerated()), id: \.element.id) { i, song in
                    SongRow(song: song) {
                        // A YouTube song starts its own radio; elsewhere the rest of the list follows.
                        if song.isYouTube { player.radio(song) } else { player.play(found, from: i) }
                    }
                }
                ForEach(catalogue, id: \.self) { track in
                    Button(track.title + " · " + track.artist) {
                        Task {
                            notice = "Finding recording…"
                            if let match = try? await Importer.look(track, waits:[]), let song = match.song {
                                notice = ""
                                player.radio(song)
                            } else { notice = "No matching recording available" }
                        }
                    }
                }
            }
            .listStyle(.plain)
            .overlay {
                if !lists.isEmpty || !catalogue.isEmpty || (place == .youtube && store.settings.online && !query.isEmpty) { EmptyView() }
                else if busy && found.isEmpty { ProgressView() }
                else if let problem { ContentUnavailableView("Nothing came back", systemImage: "wifi.exclamationmark", description: Text(problem)) }
                else if found.isEmpty && !query.isEmpty { ContentUnavailableView.search(text: query) }
                else if found.isEmpty { ContentUnavailableView("Find a song", systemImage: "magnifyingglass", description: Text("On this iPhone, or on YouTube Music")) }
            }
            .onChange(of: store.settings.musicOnly) { _, value in if value != false && category == 2 { category = 0 } }
            .navigationTitle("Search")
            .searchable(text: $query, prompt: "Songs and Artists")
            .task(id: "\(query)|\(place)|\(category)|\(store.settings.online)|\(store.settings.musicOnly ?? true)") { await look() }
        }
    }


    private func look() async {
        problem = nil
        notice = ""
        lists = []; catalogue = []; found = []
        let place = store.settings.online ? place : .mine
        let words = query.trimmingCharacters(in: .whitespaces)
        guard !words.isEmpty else { found = place == .mine ? library.songs : []; busy = false; return }
        if place == .mine { found = library.search(words); busy = false; return }
        busy = true
        do {
            try await Task.sleep(for: .milliseconds(450))
            let songs: [Song]
            if category == 1 {
                let pages = try await YouTubeMusic.searchLists(words)
                try Task.checkCancellation()
                lists = pages
                songs = []
            } else if category == 2 && store.settings.musicOnly == false {
                songs = try await YouTubeMusic.search(words, videos:true)
            } else {
                async let extra = try? PlaylistLink.catalogue(words)
                async let own = MusicSources.search(words, servers: store.settings.servers)
                let primary = try? await YouTubeMusic.search(words)
                let more = await extra ?? []
                try Task.checkCancellation()
                let personal = await own
                if primary == nil && more.isEmpty && personal.isEmpty { throw Failure("Search unavailable") }
                // The listener's own come first: they are few, often lossless, and would be lost under YouTube's.
                songs = personal + (primary ?? [])
                var keys = Set(songs.map { recordingKey($0.title,$0.artist) })
                catalogue = more.filter { keys.insert(recordingKey($0.title,$0.artist)).inserted }
            }
            try Task.checkCancellation()
            var seen = Set<String>()
            found = songs.filter { seen.insert(recordingKey($0.title,$0.artist)).inserted }
        } catch {
            guard !Task.isCancelled else { return }
            found = []
            problem = error.localizedDescription
        }
        busy = false
    }


}


struct LibraryPage: View {
    @Environment(Account.self) private var account
    @Environment(Store.self) private var store
    @Environment(Library.self) private var library
    @Environment(Player.self) private var player
    @State private var adding = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    NavigationLink { SongList(title: "Favourites", songs: store.data.liked) } label: { Label("Favourites", systemImage: "star") }
                    NavigationLink { DownloadsPage() } label: { Label("Downloads", systemImage: "arrow.down.circle") }
                    NavigationLink { Albums() } label: { Label("Albums", systemImage: "square.stack") }
                    NavigationLink { SongList(title: "Recently Played", songs: store.data.recent) } label: { Label("Recently Played", systemImage: "clock") }
                    if account.signedIn, store.settings.online { NavigationLink { YouTubePlaylists() } label: { Label("YouTube Music", systemImage: "play.rectangle") } }
                }
                Section("Playlists") {
                    ForEach(store.data.playlists) { list in
                        NavigationLink { PlaylistPage(id: list.id) } label: { HStack(spacing: 12) { Cover(song: list.songs.first, corner: 6).frame(width: 44); VStack(alignment: .leading) { Text(list.name); Text("\(list.songs.count) songs").font(.subheadline).foregroundStyle(.secondary) } } }
                    }.onDelete { store.data.playlists.remove(atOffsets: $0) }
                    if store.settings.online { NavigationLink { LinkPage() } label: { Label("Import From a Link", systemImage: "link") } }
                    Button("New Playlist", systemImage: "plus") { store.data.playlists.append(Playlist(name: "Playlist \(store.data.playlists.count + 1)")) }
                }
                Section {
                    let songs = (store.settings.songsSort ?? .library).sorted(library.songs, reversed: store.settings.songsReversed ?? false)
                    if songs.isEmpty { Button("Add Music from Files", systemImage: "plus") { adding = true } } else {
                        PlayButtons(songs: songs)
                    }
                    ForEach(Array(songs.enumerated()), id: \.element.id) { i, song in SongRow(song: song) { player.play(songs, from: i) } }
                } header: { HStack { Text("Songs"); Spacer(); if !library.songs.isEmpty { SortMenu() } } }
            }
            .listStyle(.plain).navigationTitle("Library")
            .toolbar { Button("Add Music", systemImage: "plus") { adding = true } }
            .refreshable { await library.scan() }
            .modifier(Importing(on: $adding))
        }
    }
}

/// Beside the heading, so that it takes no room from the songs.
private struct SortMenu: View {
    @Environment(Store.self) private var store
    var body: some View {
        let order = store.settings.songsSort ?? .library
        Menu {
            Picker("Sort by", selection: Binding(get: { order }, set: { store.settings.songsSort = $0 })) { ForEach(SongOrder.allCases, id: \.self) { Text($0.rawValue).tag($0) } }
            Toggle("Reverse Order", isOn: Binding(get: { store.settings.songsReversed ?? false }, set: { store.settings.songsReversed = $0 }))
        } label: { Label(order.rawValue, systemImage: "arrow.up.arrow.down").font(.subheadline) }
        .accessibilityLabel("Sort Songs")
    }
}

struct Albums: View {
    @Environment(Library.self) private var library
    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 16)], spacing: 20) {
                ForEach(library.albums) { album in
                    NavigationLink { SongList(title: album.title, songs: album.songs, numbered: true) } label: {
                        VStack(alignment: .leading, spacing: 3) {
                            Cover(song: album.songs.first, corner: 12)
                            Text(album.title).font(.subheadline.weight(.medium)).lineLimit(1)
                            Text(album.artist).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }.buttonStyle(.plain)
                }
            }.padding(20)
        }.navigationTitle("Albums").overlay { if library.albums.isEmpty { ContentUnavailableView("No albums yet", systemImage: "square.stack") } }
    }
}

struct SongList: View {
    let title: String
    let songs: [Song]
    var numbered = false
    @Environment(Player.self) private var player
    var body: some View {
        List {
            if numbered { Cover(song: songs.first, corner: 16).frame(width: 220).frame(maxWidth: .infinity).listRowSeparator(.hidden).listRowBackground(Color.clear) }
            PlayButtons(songs: songs)
            ForEach(Array(songs.enumerated()), id: \.element.id) { i, song in SongRow(song: song, number: numbered ? (song.track > 0 ? song.track : i + 1) : nil) { player.play(songs, from: i) } }
        }
        .listStyle(.plain).navigationTitle(title).navigationBarTitleDisplayMode(numbered ? .inline : .large)
        .overlay { if songs.isEmpty { ContentUnavailableView("Nothing here yet", systemImage: "music.note") } }
    }
}

struct PlaylistPage: View {
    @Environment(Account.self) private var account
    @State private var savingCopy = false
    @State private var message = ""
    let id: Playlist.ID
    @Environment(Store.self) private var store
    @Environment(Player.self) private var player
    @State private var naming = false
    @State private var name = ""
    var body: some View {
        if let at = store.data.playlists.firstIndex(where: { $0.id == id }) {
            let list = store.data.playlists[at]
            List {
                PlayButtons(songs: list.songs)
                if account.signedIn && store.settings.online {
                    let ids = list.songs.filter { $0.isYouTube }.map { $0.rest }
                    Button("Save private copy to YouTube Music") {
                        savingCopy = true
                        Task {
                            defer { savingCopy = false }
                            do {
                                try await YouTubeMusic.savePrivate(list.name, ids:ids)
                                message = "Saved. Refresh your account playlists on your other devices."
                            } catch { message = error.localizedDescription }
                        }
                    }.disabled(ids.isEmpty || savingCopy)
                    Text(String(ids.count) + " YouTube songs eligible. Local files and later edits stay on this phone.").font(.caption)
                    if !message.isEmpty { Text(message) }
                }
                ForEach(Array(list.songs.enumerated()), id: \.element.id) { i, song in SongRow(song: song) { player.play(list.songs, from: i) } }
                    .onDelete { store.data.playlists[at].songs.remove(atOffsets: $0) }
                    .onMove { store.data.playlists[at].songs.move(fromOffsets: $0, toOffset: $1) }
            }
            .listStyle(.plain).navigationTitle(list.name)
            .toolbar { ToolbarItem { EditButton() }; ToolbarItem { Button("Rename", systemImage: "pencil") { name = list.name; naming = true } } }
            .alert("Rename Playlist", isPresented: $naming) { TextField("Name", text: $name); Button("Save") { if !name.isEmpty { store.data.playlists[at].name = name } }; Button("Cancel", role: .cancel) {} }
        }
    }
}
