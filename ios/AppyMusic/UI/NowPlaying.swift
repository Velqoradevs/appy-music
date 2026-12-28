import AVKit
import CoreImage
import MediaPlayer
import SwiftUI

struct NowPlaying: View {
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    @Environment(Analyzer.self) private var analyzer
    /// Takes the page away at once: by then it has already moved off the screen by itself.
    let gone: () -> Void
    @State private var page = Page.cover
    /// How far down the page is: 0 open, 1 off the screen. One number for opening, dragging and closing, so they never argue.
    @State private var place = 1.0
    @State private var closing = false
    /// Where the mini player's cover is, read once as each movement starts. Watching it instead made the page measure itself without end.
    @State private var home = Dock.shared.cover
    @State private var ambient = false
    @State private var touches = 0
    enum Page { case cover, lyrics, queue }
    /// The big cover becomes the small one over the lyrics, and grows back out of it.
    @Namespace private var covers

    init(gone: @escaping () -> Void) { self.gone = gone }

    var body: some View {
        GeometryReader { screen in
            let height = screen.size.height + screen.safeAreaInsets.top + screen.safeAreaInsets.bottom
            // Edge to edge only on a phone held upright; elsewhere it would push everything off the page.
            let full = store.settings.fullCover && screen.size.width < height * 0.6
            ZStack(alignment: .top) {
                Backdrop(song: player.song, full: full && store.settings.backdrop == 0, reading: page != .cover).clipShape(.rect(cornerRadius: place > 0 ? 40 : 0, style: .continuous)).ignoresSafeArea()
                if full, page == .cover {
                    MixCover(full: true).matchedGeometryEffect(id: "cover", in: covers)
                        // The clock lies on the cover itself, and has to be seen on a white one too.
                        .overlay { LinearGradient(stops: [.init(color: .black.opacity(0.45 * (1 - place)), location: 0), .init(color: .black.opacity(0.26 * (1 - place)), location: 0.08), .init(color: .clear, location: 0.22)], startPoint: .top, endPoint: .bottom) }
                        .mask { LinearGradient(stops: Backdrop.foot((1 - place * 2.5).clamped), startPoint: .top, endPoint: .bottom) }
                        .modifier(Fly(place: place, travel: height, top: screen.safeAreaInsets.top, dock: home))
                        .padding(.top, -screen.safeAreaInsets.top).allowsHitTesting(false)
                }
                content(height, screen.safeAreaInsets.top, full)
            }
            .coordinateSpace(.named("page"))
            .offset(y: place * height)
            .background { Color.black.opacity(0.45 * (1 - place)).ignoresSafeArea() }
            .gesture(DragGesture(minimumDistance: 16)
                .onChanged { if page == .cover, !closing { if place == 0 { home = Dock.shared.cover }; place = max(0, $0.translation.height) / height } }
                .onEnded { drag in
                    guard page == .cover, !closing else { return }
                    let speed = drag.velocity.height
                    if speed > 700 || (drag.translation.height > height * 0.22 && speed > -200) { close(speed / height) } else { withAnimation(Dock.spring) { place = 0 } }
                })
        }
        .environment(\.colorScheme, .dark)
        .onAppear { withAnimation(Dock.spring) { place = 0 } }
        .onChange(of: player.song == nil) { _, none in if none { close() } }
        .fullScreenCover(isPresented: $ambient) { AmbientPage() }
        .simultaneousGesture(TapGesture().onEnded { touches += 1 })
        // Left alone with music on, the player turns into Ambient Mode. The phone's own lock would come first, so it is held off.
        .task(id: "\(player.playing) \(ambient) \(touches) \(page) \(store.settings.ambientAfter)") {
            guard store.settings.ambientAfter > 0, player.playing, !ambient else { return }
            UIApplication.shared.isIdleTimerDisabled = true
            defer { if !ambient { UIApplication.shared.isIdleTimerDisabled = false } }
            try? await Task.sleep(for: .seconds(store.settings.ambientAfter * 60))
            if !Task.isCancelled { ambient = true }
        }
    }

    /// Carries on at the finger's own speed until the page is off the screen, and only then lets it go.
    private func close(_ speed: Double = 0) {
        guard !closing else { return }
        closing = true
        if place == 0 { home = Dock.shared.cover }
        withAnimation(.interpolatingSpring(duration: 0.45, bounce: 0, initialVelocity: speed / max(0.2, 1 - place)), completionCriteria: .logicallyComplete) { place = 1 } completion: { gone() }
    }

    private func content(_ travel: Double, _ top: Double, _ full: Bool) -> some View {
        let fly = Fly(place: place, travel: travel, top: top, dock: home)
        return VStack(spacing: 0) {
            Capsule().fill(.white.opacity(0.4)).frame(width: 40, height: 5).padding(.top, 8).padding(.bottom, 10)
                .frame(maxWidth: .infinity).contentShape(.rect).onTapGesture { close() }.accessibilityLabel("Close").accessibilityAddTraits(.isButton).accessibilityIdentifier("close")
            if page == .cover {
                Spacer(minLength: 0)
                // The full cover lies behind; this only keeps its room, so nothing below it moves.
                if full { Color.clear.aspectRatio(1, contentMode: .fit).frame(maxWidth: 420).padding(.horizontal, 28) }
                else { MixCover().matchedGeometryEffect(id: "cover", in: covers).modifier(fly).padding(.horizontal, 28).zIndex(1) }
                Spacer(minLength: 0)
                heading.padding(.horizontal, 28)
            } else {
                HStack(spacing: 12) {
                    Cover(song: player.song, corner: 8).matchedGeometryEffect(id: "cover", in: covers).frame(width: 56).modifier(fly).zIndex(1)
                    heading
                }.padding(.horizontal, 24).padding(.bottom, 8)
                if page == .lyrics { LyricsPage() } else { QueuePage() }
            }
            Group {
                Scrubber().padding(.top, 18)
                transport.padding(.vertical, 18)
                VolumeBar().frame(height: 34)
                foot.padding(.top, 14).padding(.bottom, 8)
            }.padding(.horizontal, 28)
        }
        .foregroundStyle(.white)
        .animation(.smooth(duration: 0.35), value: page)
    }

    private var heading: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(player.song?.title ?? "").font(.title2.bold()).lineLimit(1).accessibilityIdentifier("title")
                Text(player.song?.artist ?? "").font(.title3).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
            }.contentTransition(.opacity).animation(.smooth, value: player.song)
            Spacer(minLength: 0)
            if let song = player.song {
                RoundButton(symbol: store.isLiked(song) ? "star.fill" : "star", label: "Favourite", on: store.isLiked(song), size: 38) { store.toggleLike(song) }
                Menu {
                    SongMenu(song: song)
                    Divider()
                    if player.hasNext { Button("Mix Into the Next Song Now", systemImage: "arrow.right.to.line") { player.mixNow() } }
                    Button("Ambient Mode", systemImage: "moon.stars") { ambient = true }
                    Menu("Sleep Timer", systemImage: "moon.zzz") {
                        ForEach([15, 30, 45, 60], id: \.self) { m in Button("\(m) minutes") { player.sleep(minutes: m) } }
                        Button("End of This Song") { player.sleep(minutes: 0) }
                        if player.sleepAt != nil { Button("Turn Off", role: .destructive) { player.sleep(minutes: nil) } }
                    }
                } label: { Image(systemName: "ellipsis").font(.system(size: 15, weight: .semibold)).frame(width: 38, height: 38).contentShape(.circle) }
                    .pane(Circle(), on: store.settings.glass).accessibilityLabel("More")
            }
        }
    }

    private var transport: some View {
        HStack {
            Spacer()
            Button { player.previous() } label: { Image(systemName: "backward.fill").font(.system(size: 32)) }.accessibilityLabel("Previous")
            Spacer()
            Button { player.toggle() } label: {
                ZStack { if player.loading { ProgressView().controlSize(.large).tint(.white) } else { Image(systemName: player.playing ? "pause.fill" : "play.fill").font(.system(size: 46)).contentTransition(.symbolEffect(.replace)) } }.frame(width: 70, height: 60)
            }.accessibilityLabel(player.playing ? "Pause" : "Play")
            Spacer()
            Button { player.next() } label: { Image(systemName: "forward.fill").font(.system(size: 32)) }.accessibilityLabel("Next")
            Spacer()
        }.buttonStyle(.plain)
    }

    private var foot: some View {
        HStack {
            RoundButton(symbol: page == .lyrics ? "quote.bubble.fill" : "quote.bubble", label: "Lyrics", on: page == .lyrics) { page = page == .lyrics ? .cover : .lyrics }
            Spacer()
            RoundButton(symbol: "Automix", label: "Automix", on: store.settings.automix) { store.settings.automix.toggle(); player.applySound() }
            Spacer()
            RoundButton(symbol: "list.bullet", label: "Queue", on: page == .queue) { page = page == .queue ? .cover : .queue }
        }.padding(.horizontal, 26)
    }
}

/// Where the mini player's cover is, so the big one can leave from there and come home to it.
@MainActor final class Dock {
    static let shared = Dock()
    static let spring = Animation.spring(duration: 0.45, bounce: 0)
    var cover: CGRect?
    /// To the nearest point. Finer than that a moving page never measures the same twice, and every new answer would lay it out again.
    nonisolated static func settled(_ r: CGRect) -> CGRect { CGRect(x: r.minX.rounded(), y: r.minY.rounded(), width: r.width.rounded(), height: r.height.rounded()) }
}

/// Carries the player's cover between its own place and the mini player's while the page moves under it.
struct Fly: ViewModifier {
    let place: Double, travel: Double, top: Double, dock: CGRect?
    @State private var here = CGRect.zero
    @Environment(\.accessibilityReduceMotion) private var still
    func body(content: Content) -> some View {
        let home = still ? nil : dock
        let small = home.map { here.width > 0 ? $0.width / here.width : 1 } ?? 1
        content
            .onGeometryChange(for: CGRect.self) { Dock.settled($0.frame(in: .named("page"))) } action: { if place == 0 || here == .zero { here = $0 } }
            .scaleEffect(1 + (small - 1) * place, anchor: .topLeading)
            // The page has already moved it down by its own travel; the rest of the way is measured from there.
            .offset(x: home.map { ($0.minX - here.minX) * place } ?? 0, y: home.map { ($0.minY - here.minY - top - travel) * place } ?? 0)
    }
}

/// Dips under a finger, and springs back.
struct Press: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.96 : 1).opacity(configuration.isPressed ? 0.85 : 1).animation(.spring(duration: 0.3, bounce: 0.2), value: configuration.isPressed)
    }
}

/// The cover, which in a mix is slowly replaced by the next one.
struct MixCover: View {
    var full = false
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    var body: some View {
        ZStack {
            if let mix = player.mix {
                Cover(song: mix.from, corner: full ? 0 : 16).scaleEffect(1 - 0.12 * mix.progress).opacity(1 - smooth(mix.progress)).blur(radius: 14 * mix.progress)
                Cover(song: mix.to, corner: full ? 0 : 16).scaleEffect(0.88 + 0.12 * mix.progress).opacity(smooth(mix.progress)).blur(radius: 14 * (1 - mix.progress))
            } else { Cover(song: player.song, corner: full ? 0 : 16) }
        }
        .frame(maxWidth: full ? .infinity : 420)
        .shadow(color: .black.opacity(full ? 0 : 0.35), radius: 24, y: 14)
        .scaleEffect(player.playing || full || !store.settings.coverPulse ? 1 : 0.84)
        .animation(.spring(duration: 0.5, bounce: 0.3), value: player.playing)
    }
    private func smooth(_ x: Double) -> Double { let t = min(1, max(0, (x - 0.2) / 0.6)); return t * t * (3 - 2 * t) }
}

struct Backdrop: View {
    @Environment(Player.self) private var player
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled
    let song: Song?
    /// Under an edge-to-edge cover: the same picture, blurred, just behind it and mirrored from its foot down.
    var full = false
    var reading = false
    static func foot(_ share: Double) -> [Gradient.Stop] {
        (0...8).map { i in let t = Double(i) / 8; return .init(color: .black.opacity(1 - share * t * t * t * (t * (t * 6 - 15) + 10)), location: i == 0 ? 0.54 : 0.54 + 0.46 * t) }
    }
    @Environment(Store.self) private var store
    @State private var image: UIImage?
    @State private var tone = Color(white: 0.15)
    var body: some View {
        ZStack {
            Color.black
            switch store.settings.backdrop {
            case 2: EmptyView()
            case 1: LinearGradient(colors: [tone, tone.mix(with: .black, by: 0.6)], startPoint: .top, endPoint: .bottom)
            default:
                Group {
                    if let image, full {
                        GeometryReader { g in
                            VStack(spacing: 0) {
                                Image(uiImage: image).resizable().interpolation(.high).frame(width: g.size.width, height: g.size.width)
                                Image(uiImage: image).resizable().interpolation(.high).scaleEffect(y: -1).frame(width: g.size.width, height: max(0, g.size.height - g.size.width))
                            }
                        }
                        .overlay { LinearGradient(stops: [.init(color: .black.opacity(0.2), location: 0), .init(color: .clear, location: 0.12), .init(color: .clear, location: 0.36), .init(color: .black.opacity(0.18), location: 0.56), .init(color: .black.opacity(0.36), location: 1)], startPoint: .top, endPoint: .bottom) }
                        .overlay { Color.black.opacity(reading ? 0.48 : 0).animation(.smooth, value: reading) }
                    } else if let image {
                        // Blurred once, when it was made, so drawing it costs next to nothing however it moves.
                        TimelineView(.animation(minimumInterval: 1 / 20, paused: !store.settings.movingBackdrop || !player.playing || scenePhase != .active || reduceMotion || lowPower || Heat.high)) { time in
                            let t = store.settings.movingBackdrop ? time.date.timeIntervalSinceReferenceDate : 0
                            GeometryReader { g in
                                let side = max(g.size.width, g.size.height)
                                ZStack {
                                    Image(uiImage: image).resizable().interpolation(.high).frame(width: side * 1.7, height: side * 1.7).rotationEffect(.degrees(t * 2.2))
                                    Image(uiImage: image).resizable().interpolation(.high).frame(width: side * 1.7, height: side * 1.7).rotationEffect(.degrees(120 - t * 3.1)).opacity(0.5)
                                }.position(x: g.size.width / 2, y: g.size.height / 2)
                            }
                            // The turning copies are far bigger than the screen: uncut, they show as tilted sheets once the page moves.
                            .clipped()
                        }
                        .onReceive(NotificationCenter.default.publisher(for: .NSProcessInfoPowerStateDidChange)) { _ in
                            lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled
                        }
                        .onAppear { lowPower = ProcessInfo.processInfo.isLowPowerModeEnabled }
                    } else { LinearGradient(colors: Cover.colours(song), startPoint: .topLeading, endPoint: .bottomTrailing) }
                }.overlay(.black.opacity(full ? 0.06 : 0.42))
            }
        }
        .animation(.smooth(duration: 1), value: image)
        .task(id: song?.id) {
            guard let song else { return }
            image = await Covers.load(song, store.settings.servers).flatMap(Backdrop.blurred)
            tone = image.flatMap(Backdrop.average) ?? Cover.colours(song)[1]
        }
    }
    /// A small, heavily blurred, richer copy, with its edges carried outwards so none of them show.
    static func blurred(_ image: UIImage) -> UIImage? {
        guard let cg = image.cgImage else { return nil }
        let from = CIImage(cgImage: cg), size = 160.0
        let small = from.transformed(by: CGAffineTransform(scaleX: size / from.extent.width, y: size / from.extent.height))
        let soft = small.clampedToExtent().applyingFilter("CIGaussianBlur", parameters: [kCIInputRadiusKey: 22]).applyingFilter("CIColorControls", parameters: [kCIInputSaturationKey: 1.5])
        return CIContext().createCGImage(soft, from: CGRect(x: 0, y: 0, width: size, height: size)).map { UIImage(cgImage: $0) }
    }
    static func average(_ image: UIImage) -> Color? {
        guard let cg = image.cgImage else { return nil }
        var pixel = [UInt8](repeating: 0, count: 4)
        guard let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        context.interpolationQuality = .medium
        context.draw(cg, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return Color(red: Double(pixel[0]) / 255, green: Double(pixel[1]) / 255, blue: Double(pixel[2]) / 255)
    }
}

struct Scrubber: View {
    @Environment(Player.self) private var player
    @Environment(Analyzer.self) private var analyzer
    @Environment(Store.self) private var store
    @State private var dragging: Double?
    var body: some View {
        let length = max(player.duration, 1), at = dragging ?? player.position
        VStack(spacing: 8) {
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(.white.opacity(0.25))
                    // Where the next song will come in.
                    if let next = player.upcoming { Capsule().fill(.white.opacity(0.3)).frame(width: max(4, g.size.width * (next.end - next.start) / length)).offset(x: g.size.width * next.start / length) }
                    Rectangle().fill(.white.opacity(0.9)).frame(width: g.size.width * min(1, at / length))
                }
                .clipShape(.capsule).frame(height: dragging == nil ? 7 : 12).frame(maxHeight: .infinity).contentShape(.rect)
                .gesture(DragGesture(minimumDistance: 0).onChanged { dragging = min(1, max(0, $0.location.x / g.size.width)) * length }.onEnded { _ in if let to = dragging { player.seek(to) }; dragging = nil })
                .animation(.snappy, value: dragging == nil)
            }.frame(height: 24)
                .accessibilityElement().accessibilityLabel("Position").accessibilityValue(clock(at)).accessibilityIdentifier("scrubber")
                .accessibilityAdjustableAction { player.seek(player.position + ($0 == .increment ? 15 : -15)) }
            ZStack {
                HStack { Text(clock(at)).accessibilityIdentifier("elapsed"); Spacer(); Text("-" + clock(length - at)) }
                Text(status).lineLimit(1).padding(.horizontal, 60).accessibilityIdentifier("status")
            }.font(.caption.weight(.medium)).monospacedDigit().foregroundStyle(.white.opacity(0.6))
        }
    }
    private var status: String {
        if let mix = player.mix { return mix.beatMatched ? "Mixing on the beat" : "Mixing" }
        if let next = player.upcoming, next.start - player.position < 30 { return "\(next.beatMatched ? "Beat mix" : "Mix") in \(clock(max(0, next.start - player.position)))" }
        if store.settings.automix, let song = player.song, analyzer.busy == song.id { return "Listening for the beat" }
        return player.stats
    }
}

/// The phone's own volume. Apple gives apps no other way to it.
struct VolumeBar: View {
    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "speaker.fill")
            #if targetEnvironment(simulator)
            Capsule().fill(.white.opacity(0.25)).overlay(alignment: .leading) { GeometryReader { g in Capsule().fill(.white.opacity(0.9)).frame(width: g.size.width * 0.7) } }.frame(height: 7)
            #else
            SystemVolume().frame(height: 22)
            #endif
            Image(systemName: "speaker.wave.3.fill")
            RoutePicker().frame(width: 30, height: 30)
        }.font(.footnote).foregroundStyle(.white.opacity(0.6))
    }
    private struct SystemVolume: UIViewRepresentable {
        func makeUIView(context: Context) -> MPVolumeView { let v = MPVolumeView(); v.showsRouteButton = false; v.tintColor = .white; return v }
        func updateUIView(_: MPVolumeView, context: Context) {}
    }
    private struct RoutePicker: UIViewRepresentable {
        func makeUIView(context: Context) -> UIView { let v = AVRoutePickerView(); v.tintColor = .white.withAlphaComponent(0.7); v.activeTintColor = .white; return v }
        func updateUIView(_: UIView, context: Context) {}
    }
}

struct QueuePage: View {
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    var body: some View {
        let next = Array(player.queue.dropFirst(player.index + 1))
        List {
            HStack(spacing: 10) {
                toggle("shuffle", "Shuffle", player.shuffled) { player.toggleShuffle() }
                toggle(player.repeating == .one ? "repeat.1" : "repeat", "Repeat", player.repeating != .off) { player.repeating = [.all, .one, .off][player.repeating.rawValue] }
                toggle("infinity", "Autoplay", store.settings.autoplay) { store.settings.autoplay.toggle() }
            }.listRowSeparator(.hidden).listRowBackground(Color.clear)
            Section {
                ForEach(next) { item in
                    Button { player.jump(to: item) } label: {
                        HStack(spacing: 12) {
                            Cover(song: item.song, corner: 6).frame(width: 44)
                            VStack(alignment: .leading) { Text(item.song.title).lineLimit(1); Text(item.song.artist).font(.subheadline).foregroundStyle(.white.opacity(0.6)).lineLimit(1) }
                            Spacer(minLength: 0)
                        }.contentShape(.rect)
                    }.buttonStyle(.plain).listRowBackground(Color.clear).listRowSeparatorTint(.white.opacity(0.15))
                }.onDelete { player.removeUpcoming(at: $0) }.onMove { player.moveUpcoming(from: $0, to: $1) }
            } header: { Text(next.isEmpty ? "Nothing after this" : "Playing Next").font(.headline).foregroundStyle(.white) }
        }
        .listStyle(.plain).scrollContentBackground(.hidden).environment(\.defaultMinListRowHeight, 56)
    }
    private func toggle(_ symbol: String, _ label: String, _ on: Bool, _ act: @escaping () -> Void) -> some View {
        Button(action: act) { Image(systemName: symbol).fontWeight(.semibold).frame(maxWidth: .infinity, minHeight: 38).foregroundStyle(on ? .black : .white).background(.white.opacity(on ? 0.9 : 0.15), in: .capsule).contentShape(.capsule) }
            .buttonStyle(.plain).accessibilityLabel(label).accessibilityAddTraits(on ? .isSelected : [])
    }
}

struct LyricsPage: View {
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    @State private var lyrics: Lyrics?
    @State private var looking = true
    /// Following the song, until the listener scrolls by hand.
    @State private var following = true
    /// The line being sung. Kept here so the page is only drawn again when it changes, not at every report of the position.
    @State private var now = -1

    var body: some View {
        Group {
            if let lyrics {
                ScrollViewReader { scroll in
                    ScrollView(showsIndicators: false) {
                        LazyVStack(alignment: .leading, spacing: 24) {
                            ForEach(lyrics.lines) { line in
                                LyricRow(line: line, timed: lyrics.timed, away: lyrics.timed ? line.id - now : 0, blurred: store.settings.lyricBlur && following, sweep: store.settings.wordLyrics)
                                    .id(line.id).onTapGesture { if lyrics.timed { player.seek(line.start); following = true } }
                            }
                            Text("Lyrics from \(lyrics.source)").font(.footnote).foregroundStyle(.white.opacity(0.4)).padding(.top, 10)
                        }.padding(.horizontal, 28).padding(.vertical, 60)
                    }
                    .accessibilityIdentifier("lyrics")
                    .simultaneousGesture(DragGesture().onChanged { _ in if following { following = false } })
                    .onChange(of: now, initial: true) { _, line in if following, line >= 0 { withAnimation(.spring(duration: 0.65, bounce: 0.08)) { scroll.scrollTo(line, anchor: UnitPoint(x: 0, y: 0.28)) } } }
                    .task(id: following) { if !following { try? await Task.sleep(for: .seconds(4)); if !Task.isCancelled { following = true } } }
                }
                .background { Follow(lyrics: lyrics, now: $now) }
                .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.08), .init(color: .black, location: 0.9), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
            } else if looking { ProgressView().tint(.white).frame(maxHeight: .infinity) }
            else { ContentUnavailableView("No lyrics found", systemImage: "quote.bubble").frame(maxHeight: .infinity) }
        }
        .task(id: player.song?.id) {
            lyrics = nil
            now = -1
            looking = true
            if let song = player.song, let found = await AppModel.shared.lyrics.lyrics(song, early: { first in await MainActor.run { if player.song?.id == song.id { lyrics = first; looking = false } } }), player.song?.id == song.id { lyrics = found }
            looking = false
        }
    }

    /// Reads the position by itself, so nothing around it has to.
    private struct Follow: View {
        let lyrics: Lyrics
        @Binding var now: Int
        @Environment(Player.self) private var player
        var body: some View {
            Color.clear.onChange(of: player.position, initial: true) { _, at in
                let line = lyrics.timed ? lyrics.lines.last { $0.start <= at + 0.15 }?.id ?? -1 : -1
                if line != now { withAnimation(.smooth(duration: 0.45)) { now = line } }
            }
        }
    }
}

/// One line, with its backing vocals smaller underneath.
struct LyricRow: View {
    let line: LyricLine
    let timed: Bool
    /// Lines from the one being sung: 0 is that one.
    let away: Int
    let blurred: Bool
    let sweep: Bool
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        let on = !timed || away == 0
        VStack(alignment: .leading, spacing: 6) {
            text(line.words, line.text, on).font(.system(size: timed ? 30 : 22, weight: .bold))
            if !line.behind.isEmpty { text(line.behind, line.behindText, on).font(.system(size: 19, weight: .semibold)).opacity(0.8) }
        }
        .opacity(on ? 1 : 0.38)
        .blur(radius: timed && blurred && !on ? min(4, Double(abs(away)) * 0.8) : 0)
        .scaleEffect(on ? 1 : 0.96, anchor: .leading)
        .frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
    }

    @ViewBuilder private func text(_ words: [LyricWord], _ plain: String, _ on: Bool) -> some View {
        if on, timed, sweep, !words.isEmpty { Sung(words: words, lift: !still) } else { Text(plain.isEmpty ? " " : plain) }
    }

    /// Lit from left to right as it is sung. The text is laid out once; only its light moves.
    private struct Sung: View {
        let words: [LyricWord]
        let lift: Bool
        @Environment(Player.self) private var player
        /// The player reports its place a few times a second; between reports the clock carries on.
        @State private var anchor = (at: 0.0, date: Date.now)
        var body: some View {
            let text = words.enumerated().reduce(Text("")) { text, word in
                let trimmed = word.offset == 0 ? String(word.element.text.drop { $0 == " " }) : word.element.text
                return text + Text(trimmed).customAttribute(SungWord(start: word.element.start, end: max(word.element.end, word.element.start + 0.08)))
            }
            TimelineView(.animation(paused: !player.playing)) { time in
                text.textRenderer(Sweep(at: anchor.at + (player.playing ? min(0.6, time.date.timeIntervalSince(anchor.date)) * AppModel.shared.store.settings.speed : 0), lift: lift))
            }
            .onChange(of: player.position, initial: true) { _, at in anchor = (at, .now) }
        }
    }
}

struct SungWord: TextAttribute { let start: Double, end: Double }

struct Sweep: TextRenderer {
    let at: Double
    let lift: Bool
    var displayPadding: EdgeInsets { EdgeInsets(top: 4, leading: 2, bottom: 4, trailing: 2) }

    func draw(layout: Text.Layout, in context: inout GraphicsContext) {
        for line in layout {
            for run in line {
                guard let word = run[SungWord.self] else { context.draw(run); continue }
                let part = min(1, max(0, (at - word.start) / (word.end - word.start)))
                var here = context
                // Rises as it is sung and stays up with the rest of the line.
                if lift { let t = min(1, max(0, (at - word.start) / max(0.25, word.end - word.start))); here.translateBy(x: 0, y: -2 * t * t * (3 - 2 * t)) }
                if part >= 1 { here.draw(run); continue }
                var dim = here
                dim.opacity = 0.4
                dim.draw(run)
                guard part > 0 else { continue }
                let box = run.typographicBounds.rect.insetBy(dx: -1, dy: -4), soft = min(14, box.width * 0.5)
                let edge = box.minX + (box.width + soft) * part
                here.clipToLayer { mask in
                    mask.fill(Path(box), with: .linearGradient(Gradient(colors: [.white, .clear]), startPoint: CGPoint(x: edge - soft, y: 0), endPoint: CGPoint(x: edge, y: 0)))
                }
                here.draw(run)
            }
        }
    }
}

/// A quiet screen for an iPhone on its stand: the time, the cover's colours and the line being sung. A tap leaves it.
struct AmbientPage: View {
    @Environment(Player.self) private var player
    @Environment(\.dismiss) private var dismiss
    @State private var lyrics: Lyrics?
    @State private var drift = false
    @State private var bright = UIScreen.main.brightness
    var body: some View {
        ZStack {
            Backdrop(song: player.song).opacity(0.55).ignoresSafeArea()
            VStack(spacing: 22) {
                TimelineView(.everyMinute) { time in Text(time.date, format: .dateTime.hour(.defaultDigits(amPM: .omitted)).minute()).font(.system(size: 88, weight: .semibold, design: .rounded)).monospacedDigit() }
                Cover(song: player.song, corner: 18).frame(maxWidth: 280)
                VStack(spacing: 3) { Text(player.song?.title ?? "").font(.title3.bold()).lineLimit(1); Text(player.song?.artist ?? "").foregroundStyle(.white.opacity(0.55)).lineLimit(1) }
                Text(line).font(.title2.bold()).multilineTextAlignment(.center).lineLimit(3).minimumScaleFactor(0.8).frame(height: 96, alignment: .top).contentTransition(.opacity).animation(.smooth, value: line)
            }
            .foregroundStyle(.white.opacity(0.88)).padding(36)
            // Creeps, so nothing stays lit in one place all night.
            // Only the creep is slow: the words around it have to be in their places at once.
            .animation(.linear(duration: 90).repeatForever(autoreverses: true)) { $0.offset(x: drift ? 10 : -10, y: drift ? -16 : 16) }
        }
        .background(.black).contentShape(.rect).onTapGesture { dismiss() }.statusBarHidden().persistentSystemOverlays(.hidden).accessibilityIdentifier("ambient")
        .onAppear { drift = true; bright = UIScreen.main.brightness; UIScreen.main.brightness = min(bright, 0.3); UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear { UIScreen.main.brightness = bright; UIApplication.shared.isIdleTimerDisabled = false }
        .task(id: player.song?.id) { lyrics = nil; if let song = player.song { lyrics = await AppModel.shared.lyrics.lyrics(song) } }
    }
    private var line: String { guard let lyrics, lyrics.timed else { return "" }; return lyrics.lines.last { $0.start <= player.position + 0.15 }?.text ?? "" }
}

private extension Double { var clamped: Double { min(1, max(0, self)) } }
