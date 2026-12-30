import SwiftUI

/// The menu under the app. The whole app slides aside for it on a spring, or under the finger.
@MainActor @Observable final class Drawer {
    static let shared = Drawer()
    /// 0 closed, 1 open.
    private(set) var place = 0.0
    private(set) var isOpen = false
    /// Home is at its first page, so the edge of the screen is free for this.
    var atRoot = false
    static let share = 0.72
    static let spring = Animation.spring(duration: 0.5, bounce: 0.22)

    /// Whether a drawer let go of at `place`, moving at `speed` drawers a second, goes on to open.
    nonisolated static func opens(_ place: Double, _ speed: Double) -> Bool { abs(speed) > 1.2 ? speed > 0 : place > 0.42 }

    func set(_ on: Bool) { isOpen = on; withAnimation(Drawer.spring) { place = on ? 1 : 0 } }
    func drag(_ by: Double) { place = min(1.05, max(0, (isOpen ? 1 : 0) + by)) }
    func drop(_ speed: Double) { set(Drawer.opens(place, speed)) }
}

enum DrawerPlace: String, Identifiable, CaseIterable {
    case favourites = "Favourites", downloads = "Downloads", albums = "Albums", recent = "Recently Played", link = "Import From a Link", settings = "Settings"
    var id: String { rawValue }
    var symbol: String {
        switch self {
        case .favourites: "star"
        case .downloads: "arrow.down.circle"
        case .albums: "square.stack"
        case .recent: "clock"
        case .link: "link"
        case .settings: "gearshape"
        }
    }
}

/// The app's whole screen, up under the clock and down past the bar, whatever part of it is safe to write on.
private struct Sheet: Shape {
    var corner: Double
    @MainActor static var window: UIWindow? { UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first }
    @MainActor static var screen: CGSize { window?.bounds.size ?? CGSize(width: 390, height: 844) }
    @MainActor static var insets: UIEdgeInsets { window?.safeAreaInsets ?? .zero }
    let margins: UIEdgeInsets
    @MainActor init(corner: Double) { self.corner = corner; margins = Sheet.insets }
    func path(in rect: CGRect) -> Path {
        // Closed, nothing at all is cut.
        guard corner > 0 else { return Path(rect.insetBy(dx: -400, dy: -400)) }
        let full = CGRect(x: rect.minX - margins.left, y: rect.minY - margins.top, width: rect.width + margins.left + margins.right, height: rect.height + margins.top + margins.bottom)
        return Path(roundedRect: full, cornerRadius: corner, style: .continuous)
    }
}

struct DrawerFrame<App: View>: View {
    @ViewBuilder let app: App
    @State private var drawer = Drawer.shared
    @State private var going: DrawerPlace?

    var body: some View {
        let width: Double = Sheet.screen.width * Drawer.share, p: Double = drawer.place, on: Bool = p > 0.001
        return ZStack(alignment: .leading) {
            if on { DrawerMenu(place: p) { drawer.set(false); going = $0 }.frame(width: width) }
            app
                .overlay { if on { cover(width, p).ignoresSafeArea() } else { edge(width) } }
                .clipShape(Sheet(corner: on ? 40 : 0))
                .shadow(color: .black.opacity(on ? 0.35 * p : 0), radius: on ? 26 * p : 0)
                .scaleEffect(1 - 0.15 * p, anchor: .leading)
                .offset(x: width * p)
        }
        .background { if on { DrawerGround() } }
        .sheet(item: $going) { DrawerPage(to: $0) }
    }

    private func swipe(_ width: Double) -> some Gesture {
        DragGesture(minimumDistance: 8, coordinateSpace: .global)
            .onChanged { drawer.drag($0.translation.width / width) }
            .onEnded { drawer.drop($0.velocity.width / width) }
    }
    /// Over the app while it is aside: it dims, and a tap or a swipe brings it back.
    private func cover(_ width: Double, _ p: Double) -> some View {
        Color.black.opacity(0.25 * p).contentShape(.rect).onTapGesture { drawer.set(false) }.gesture(swipe(width))
            .overlay { RoundedRectangle(cornerRadius: 40, style: .continuous).strokeBorder(.white.opacity(0.22 * p), lineWidth: 1) }
            .accessibilityLabel("Close Menu").accessibilityAddTraits(.isButton).accessibilityIdentifier("drawer-close")
    }
    /// A strip at the edge of Home. On a page opened from there, that edge belongs to going back.
    @ViewBuilder private func edge(_ width: Double) -> some View {
        if drawer.atRoot { HStack { Color.clear.frame(width: 18).contentShape(.rect).gesture(swipe(width)); Spacer(minLength: 0).allowsHitTesting(false) } }
    }
}

private struct DrawerGround: View {
    @Environment(Player.self) private var player
    var body: some View { ZStack { Color(white: 0.08); if player.song != nil { Backdrop(song: player.song) } }.ignoresSafeArea().environment(\.colorScheme, .dark) }
}

private struct DrawerMenu: View {
    let place: Double
    let go: (DrawerPlace) -> Void
    @Environment(Store.self) private var store
    @Environment(Player.self) private var player
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            pane(0) {
                HStack(spacing: 12) {
                    Cover(song: player.song, corner: 10).frame(width: 44)
                    VStack(alignment: .leading) { Text("Appy Music").font(.headline); Text(player.song?.title ?? "Nothing playing").font(.footnote).opacity(0.65).lineLimit(1) }
                }.padding(14)
            }
            pane(1) { rows([.favourites, .downloads, .albums, .recent]) }
            pane(2) { rows(store.settings.online ? [.link, .settings] : [.settings]) }
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white).padding(.leading, 16).padding(.trailing, 10).padding(.top, 14).environment(\.colorScheme, .dark)
    }
    private func rows(_ all: [DrawerPlace]) -> some View {
        VStack(spacing: 0) {
            ForEach(all) { to in
                Button { go(to) } label: { Label(to.rawValue, systemImage: to.symbol).frame(maxWidth: .infinity, alignment: .leading).frame(height: 46).padding(.horizontal, 16).contentShape(.rect) }
                    .buttonStyle(Press()).accessibilityIdentifier("drawer-" + to.rawValue)
            }
        }.padding(.vertical, 5)
    }
    /// Each pane comes in a little behind the one above it.
    private func pane(_ index: Double, @ViewBuilder _ inside: () -> some View) -> some View {
        let t: Double = min(1, max(0, place * 1.5 - 0.14 * index)), p: Double = t * t * (3 - 2 * t)
        return inside().frame(maxWidth: .infinity, alignment: .leading).pane(RoundedRectangle(cornerRadius: 26, style: .continuous), on: store.settings.glass, interactive: false)
            .opacity(p).scaleEffect(0.92 + 0.08 * p, anchor: .leading).offset(x: -(44 + 16 * index) * (1 - p))
    }
}

private struct DrawerPage: View {
    let to: DrawerPlace
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        if to == .settings { Customise() } else {
            NavigationStack {
                page.toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Done") { dismiss() } } }
            }
        }
    }
    @ViewBuilder private var page: some View {
        switch to {
        case .favourites: SongList(title: "Favourites", songs: store.data.liked)
        case .downloads: DownloadsPage()
        case .albums: Albums()
        case .recent: SongList(title: "Recently Played", songs: store.data.recent)
        case .link: LinkPage()
        case .settings: EmptyView()
        }
    }
}
