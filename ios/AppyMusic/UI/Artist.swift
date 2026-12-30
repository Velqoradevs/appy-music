import SwiftUI

/// Which artist's page is asked for, from wherever a song is listed. Whichever screen is on top shows it.
@MainActor @Observable final class Router {
    static let shared = Router()
    /// The song whose makers are wanted.
    var song: Song?
}

extension View {
    /// What leaves the screen shrinks, fades and goes soft, and comes back into focus as it returns.
    func drifts(_ axis: Axis = .vertical, soft: Bool = true) -> some View { modifier(Drift(axis: axis, soft: soft)) }
    func artistSheet(_ on: Bool) -> some View { modifier(ArtistSheet(on: on)) }
}

private struct Drift: ViewModifier {
    let axis: Axis
    let soft: Bool
    @Environment(Store.self) private var store
    @Environment(\.accessibilityReduceMotion) private var still
    func body(content: Content) -> some View {
        let on: Bool = !still && (store.settings.scrollMotion ?? true)
        // The blur is the dear part: an older or a warm iPhone goes without it.
        let blur: Double = on && soft && !Heat.high && !ProcessInfo.processInfo.isLowPowerModeEnabled ? 5 : 0
        let upright: Bool = axis == .vertical
        content.scrollTransition(.interactive, axis: axis) { view, phase in
            let away: Double = on ? min(1, abs(phase.value)) : 0
            return view.opacity(1 - 0.6 * away).scaleEffect(1 - 0.1 * away).blur(radius: blur * away).offset(y: upright ? 14 * max(0, on ? phase.value : 0) : 0)
        }
    }
}

private struct ArtistSheet: ViewModifier {
    let on: Bool
    @State private var router = Router.shared
    func body(content: Content) -> some View {
        let song: Binding<Song?> = Binding(get: { on ? router.song : nil }, set: { if $0 == nil { router.song = nil } })
        content.sheet(item: song) { song in MakersPage(song: song) }
    }
}

/// One maker goes straight to their page. Of several, the listener says whose.
private struct MakersPage: View {
    let song: Song
    @Environment(\.dismiss) private var dismiss
    @State private var makers: [ArtistRef]?
    var body: some View {
        NavigationStack {
            Group {
                if let makers {
                    if makers.count == 1 { ArtistPage(who: makers[0]) } else {
                        List(makers) { who in NavigationLink { ArtistPage(who: who) } label: { Label(who.name, systemImage: "person.crop.circle") } }.navigationTitle("Artists").navigationBarTitleDisplayMode(.inline)
                    }
                } else { ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity) }
            }.toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Done") { dismiss() } } }
        }.task { makers = await YouTubeMusic.makers(song) }
    }
}

/// Shuffle and Mix: the artist's own songs, or theirs among others like them.
struct ArtistButtons: View {
    let lists: ArtistLists
    let songs: [Song]
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    @State private var busy = ""
    var body: some View {
        HStack(spacing: 12) {
            Button { start("s", lists.shuffle) } label: { face(busy == "s" ? "Starting…" : "Shuffle", "shuffle").foregroundStyle(.white) }.buttonStyle(.borderedProminent)
            Button { start("m", lists.mix) } label: { face(busy == "m" ? "Starting…" : "Mix", "dot.radiowaves.left.and.right") }.buttonStyle(.bordered)
        }.fontWeight(.semibold).controlSize(.large).buttonBorderShape(.capsule).disabled(!busy.isEmpty || (lists.shuffle == nil && songs.isEmpty))
    }
    /// Not a Label: in a list its icon takes the tint, and was pink on the pink button.
    private func face(_ words: String, _ icon: String) -> some View {
        HStack(spacing: 8) { Image(systemName: icon).accessibilityHidden(true); Text(words) }.frame(maxWidth: .infinity)
    }
    private func start(_ which: String, _ list: String?) {
        busy = which
        Task {
            var found: [Song] = []
            if let list { found = (try? await YouTubeMusic.listed(list, musicOnly: store.settings.musicOnly ?? true)) ?? [] }
            if found.isEmpty { found = songs.shuffled() }
            if !found.isEmpty { player.play(found) }
            busy = ""
        }
    }
}

struct ArtistPage: View {
    let who: ArtistRef
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    @State private var info: ArtistInfo?
    @State private var trouble: String?
    @State private var whole = false
    @State private var turn = 0

    var body: some View {
        ScrollView {
            if let info { page(info) } else if let trouble {
                ContentUnavailableView { Label("Nothing came back", systemImage: "wifi.exclamationmark") } description: { Text(trouble) } actions: { Button("Try Again") { turn += 1 } }.padding(.top, 80)
            } else { ProgressView().padding(.top, 140).frame(maxWidth: .infinity) }
        }
        .navigationTitle(info?.name ?? who.name).navigationBarTitleDisplayMode(.inline)
        .refreshable { await load() }
        .task(id: turn) { await load() }
    }

    private func load() async {
        trouble = nil
        do { info = try await YouTubeMusic.artist(who) } catch { if !Task.isCancelled, info == nil { trouble = error.localizedDescription } }
    }

    private func page(_ info: ArtistInfo) -> some View {
        let shelves: [YouTubeMusic.Shelf] = info.shelves.filter { (store.settings.musicOnly ?? true) == false || ($0.title != "Videos" && $0.title != "Live performances") }
        return LazyVStack(alignment: .leading, spacing: 26) {
            hero(info)
            if !info.songs.isEmpty { songs(info) }
            ForEach(shelves) { shelf in FeedShelf(shelf: shelf).drifts() }
            if !info.about.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Text("About").font(.title2.bold())
                    Text(info.about).font(.callout).foregroundStyle(.secondary).lineLimit(whole ? nil : 4).onTapGesture { withAnimation { whole.toggle() } }
                }.padding(.horizontal, 20)
            }
        }.padding(.bottom, 24)
    }

    private func hero(_ info: ArtistInfo) -> some View {
        VStack(spacing: 14) {
            Cover(song: info.face, corner: 28).frame(maxWidth: 280).shadow(color: .black.opacity(0.3), radius: 22, y: 12).drifts()
            VStack(spacing: 2) {
                Text(info.name).font(.largeTitle.bold()).multilineTextAlignment(.center)
                if !info.audience.isEmpty { Text(info.audience).font(.subheadline).foregroundStyle(.secondary) }
            }
            ArtistButtons(lists: info.lists, songs: info.songs)
        }.padding(.horizontal, 20).padding(.top, 12).frame(maxWidth: .infinity)
    }

    private func songs(_ info: ArtistInfo) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Top Songs").font(.title2.bold())
                Spacer()
                if let all = info.all { NavigationLink("See All") { YouTubePage(tile: YouTubeMusic.Shelf.Tile(id: all, title: info.name, subtitle: "", art: info.art, song: nil, browse: all)) } }
            }
            ForEach(Array(info.songs.enumerated()), id: \.element.id) { i, song in SongRow(song: song) { player.play(info.songs, from: i) }.padding(.vertical, 6) }
        }.padding(.horizontal, 20)
    }
}

/// Whoever a search is about, as its first answer.
struct ArtistCard: View {
    let artist: YouTubeMusic.Shelf.Tile
    let lists: ArtistLists
    let songs: [Song]
    @Environment(Player.self) private var player
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 14) {
                Cover(song: artist.face, corner: 34).frame(width: 68)
                VStack(alignment: .leading, spacing: 2) {
                    Text(artist.title).font(.title2.bold()).lineLimit(2)
                    Text(artist.subtitle.isEmpty ? "Artist" : artist.subtitle).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.footnote.bold()).foregroundStyle(.tertiary)
            }
            // The whole of it opens the page, without the arrow a list would draw at its side.
            .background { NavigationLink("") { ArtistPage(who: ArtistRef(name: artist.title, browse: artist.id)) }.opacity(0) }
            .accessibilityElement(children: .combine).accessibilityIdentifier("artist-card")
            ArtistButtons(lists: lists, songs: songs).buttonStyle(.borderless)
            ForEach(Array(songs.prefix(3).enumerated()), id: \.element.id) { i, song in SongRow(song: song) { player.play(songs, from: i) } }
        }
        .padding(16).background(.quaternary.opacity(0.5), in: .rect(cornerRadius: 24, style: .continuous))
        .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16)).listRowSeparator(.hidden).listRowBackground(Color.clear)
    }
}

/// An artist, album or playlist among the results.
struct TileRow: View {
    let tile: YouTubeMusic.Shelf.Tile
    var body: some View {
        let artist: Bool = YouTubeMusic.isArtist(tile.browse)
        NavigationLink { if artist { ArtistPage(who: ArtistRef(name: tile.title, browse: tile.browse)) } else { YouTubePage(tile: tile) } } label: {
            HStack(spacing: 12) {
                Cover(song: tile.face, corner: artist ? 26 : 8).frame(width: 52)
                VStack(alignment: .leading, spacing: 2) { Text(tile.title).lineLimit(1); Text(tile.subtitle).font(.subheadline).foregroundStyle(.secondary).lineLimit(1) }
            }
        }.listRowBackground(Color.clear)
    }
}
