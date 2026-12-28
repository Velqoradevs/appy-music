import AppyEngine
import AVFoundation
import SwiftUI

/// How loud a song is, and how much of that is bass, 25 times a second, both 0 to 1. For drawing, never for mixing.
struct SoundShape: Sendable {
    static let rate = 25.0
    let levels: [Float], lows: [Float]

    func level(_ at: Double) -> Double { SoundShape.read(levels, at) }

    /// How far the bass stands above what it was just before, falling away after: a kick, for songs whose beat is not known.
    func kick(_ at: Double) -> Double {
        var best = 0.0
        for back in 0..<6 {
            let then = at - Double(back) / SoundShape.rate
            var before = 0.0
            for i in 1...8 { before += SoundShape.read(lows, then - Double(i) / SoundShape.rate) / 8 }
            let rise = min(1, max(0, (SoundShape.read(lows, then) - before) * 2.2))
            best = max(best, rise * exp(-Double(back) * 0.32))
        }
        return best
    }

    private static func read(_ from: [Float], _ at: Double) -> Double {
        let x = at * rate - 0.5
        guard x >= 0, x < Double(from.count) else { return 0 }
        let i = Int(x), a = Double(from[i]), b = i + 1 < from.count ? Double(from[i + 1]) : a
        return a + (b - a) * (x - Double(i))
    }

    /// Listens through a file a piece at a time. Nil when it cannot be read, or is so long that it is a mix of its own.
    static func of(_ url: URL) -> SoundShape? {
        guard let file = try? AVAudioFile(forReading: url), file.length > 0 else { return nil }
        let hertz = file.processingFormat.sampleRate, seconds = Double(file.length) / hertz
        guard seconds >= 1, seconds <= 900, let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: 1 << 16) else { return nil }
        let size = Int(seconds * rate) + 1
        var all = [Double](repeating: 0, count: size), low = all, counts = [Int](repeating: 0, count: size)
        let glide = 1 - exp(-2 * Double.pi * 150 / hertz)
        var bass = 0.0, frame = 0
        while file.framePosition < file.length {
            if Task.isCancelled { return nil }
            guard (try? file.read(into: buffer)) != nil, buffer.frameLength > 0, let data = buffer.floatChannelData else { break }
            let right = data[buffer.format.channelCount > 1 ? 1 : 0]
            for n in 0..<Int(buffer.frameLength) {
                let x = Double(data[0][n] + right[n]) / 2
                bass += (x - bass) * glide
                let i = min(size - 1, Int(Double(frame) / hertz * rate))
                all[i] += x * x; low[i] += bass * bass; counts[i] += 1
                frame += 1
            }
        }
        /// Against the song's own loud parts, so a quiet master moves as much as a loud one.
        func scaled(_ sums: [Double]) -> [Float] {
            let rms = zip(sums, counts).map { $1 == 0 ? 0 : ($0 / Double($1)).squareRoot() }
            let top = rms.sorted()[min(size - 1, Int(Double(size) * 0.96))]
            return rms.map { top < 1e-4 ? 0 : Float(min(1, $0 / top)) }
        }
        return SoundShape(levels: scaled(all), lows: scaled(low))
    }
}

/// The point `part` of the way around a rounded square, clockwise from the middle of its top edge, `gap` outside it, and the way out from there.
func edgeSpot(_ part: Double, side: Double, corner: Double, gap: Double) -> (at: CGPoint, out: CGVector) {
    let r = corner + gap, flat = side - 2 * corner, quarter = flat + .pi / 2 * r
    // Counted from the start of the top edge, so each side is one straight and the corner after it.
    let s = (part * 4 * quarter + flat / 2).truncatingRemainder(dividingBy: 4 * quarter)
    let turns = Int(s / quarter), along = s - Double(turns) * quarter
    var at = CGPoint(x: corner + along, y: -gap), out = CGVector(dx: 0, dy: -1)
    if along > flat {
        let a = (along - flat) / r
        out = CGVector(dx: sin(a), dy: -cos(a))
        at = CGPoint(x: side - corner + out.dx * r, y: corner + out.dy * r)
    }
    for _ in 0..<turns { at = CGPoint(x: side - at.y, y: at.x); out = CGVector(dx: -out.dy, dy: out.dx) }
    return (at, out)
}

/// A quiet screen for an iPhone on its stand: the time, the cover with the sound moving around it and the words being sung. A tap leaves it.
struct AmbientPage: View {
    @Environment(Player.self) private var player
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var lyrics: Lyrics?
    @State private var shape: SoundShape?
    @State private var drift = false
    @State private var bright = UIScreen.main.brightness
    private var moving: Bool { store.settings.ambientMotion != false && !still }

    var body: some View {
        ZStack {
            Backdrop(song: player.song).opacity(0.55).ignoresSafeArea()
            VStack(spacing: 22) {
                TimelineView(.everyMinute) { time in Text(time.date, format: .dateTime.hour(.defaultDigits(amPM: .omitted)).minute()).font(.system(size: 88, weight: .semibold, design: .rounded)).monospacedDigit() }
                LiveCover(shape: moving ? shape : nil).frame(maxWidth: moving ? 250 : 280).padding(.vertical, moving ? 24 : 0)
                VStack(spacing: 3) { Text(player.song?.title ?? "").font(.title3.bold()).lineLimit(1); Text(player.song?.artist ?? "").foregroundStyle(.white.opacity(0.55)).lineLimit(1) }
                words.frame(height: 116, alignment: .top)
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
        .task(id: "\(player.song?.id ?? "")|\(moving)") {
            shape = nil
            // The song may still be on its way when the page opens.
            for _ in 0..<20 where moving {
                guard let song = player.song else { return }
                if let url = AppModel.shared.fetcher.file(song) {
                    let work = Task.detached(priority: .utility) { SoundShape.of(url) }
                    let found = await withTaskCancellationHandler { await work.value } onCancel: { work.cancel() }
                    if !Task.isCancelled { withAnimation(.smooth(duration: 0.9)) { shape = found } }
                    return
                }
                guard (try? await Task.sleep(for: .seconds(1))) != nil else { return }
            }
        }
    }

    private var now: Int { guard let lyrics, lyrics.timed else { return -1 }; return lyrics.lines.lastIndex { $0.start <= player.position + 0.15 } ?? -1 }

    /// The line being sung, lit word by word where the words are timed, over the one that comes next.
    private var words: some View {
        let lines = lyrics?.timed == true ? lyrics?.lines ?? [] : [], now = self.now
        let line = lines.indices.contains(now) ? lines[now] : nil
        let next = lines.dropFirst(now + 1).first { !$0.text.isEmpty }
        return VStack(spacing: 8) {
            if let line, !line.text.isEmpty {
                Group {
                    if moving, store.settings.wordLyrics, !line.words.isEmpty { LyricRow.Sung(words: line.words, lift: true) } else { Text(line.text) }
                }
                .font(.title2.bold()).lineLimit(3).minimumScaleFactor(0.8)
            }
            if let next { Text(next.text).font(.body.weight(.medium)).lineLimit(2).opacity(0.4) }
        }
        .multilineTextAlignment(.center).id(now)
        .transition(moving ? .asymmetric(insertion: .opacity.combined(with: .offset(y: 26)), removal: .opacity.combined(with: .offset(y: -26))) : .opacity)
        .animation(.smooth(duration: 0.5), value: now)
    }
}

/// The cover with the song's own loudness as a ring of bars around it. What is heard now stands at the top and runs down
/// both sides, and the cover and the glow behind it move with the beat.
private struct LiveCover: View {
    let shape: SoundShape?
    @Environment(Player.self) private var player
    @Environment(Analyzer.self) private var analyzer
    @Environment(\.scenePhase) private var phase
    /// The player reports its place a few times a second; between reports the clock carries on.
    @State private var anchor = (at: 0.0, date: Date.now)
    /// The cover's own colour, brightened so it shows on black.
    @State private var tint = Color.white
    private static let bars = 92, trail = 1.5, reach = 40.0

    var body: some View {
        let live = shape != nil && player.playing && phase == .active && !Heat.high
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !live)) { time in
            let at = anchor.at + (player.playing ? min(0.6, max(0, time.date.timeIntervalSince(anchor.date))) * AppModel.shared.store.settings.speed : 0)
            let pulse = live ? beat(at) : 0
            Cover(song: player.song, corner: 18).scaleEffect(1 + 0.035 * pulse)
                .background {
                    if let shape { Canvas { context, size in draw(shape, at, pulse, &context, size) }.padding(-LiveCover.reach).opacity(live ? 1 : 0.35).transition(.opacity) }
                }
        }
        .onChange(of: player.position, initial: true) { _, at in anchor = (at, .now) }
        .task(id: player.song?.art) {
            tint = Cover.colours(player.song)[0]
            if let song = player.song, let image = await Covers.load(song, AppModel.shared.store.settings.servers), let found = LiveCover.colour(image), !Task.isCancelled { tint = found }
        }
    }

    private static func colour(_ image: UIImage) -> Color? {
        guard let small = image.cgImage else { return nil }
        // Sixteen dots of the cover, and the liveliest of them.
        var dots = [UInt8](repeating: 0, count: 64)
        let drawn = dots.withUnsafeMutableBytes { bytes -> Bool in
            guard let context = CGContext(data: bytes.baseAddress, width: 4, height: 4, bitsPerComponent: 8, bytesPerRow: 16, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            context.interpolationQuality = .medium
            context.draw(small, in: CGRect(x: 0, y: 0, width: 4, height: 4))
            return true
        }
        guard drawn else { return nil }
        var best: (score: CGFloat, hue: CGFloat, saturation: CGFloat) = (-1, 0, 0)
        for i in stride(from: 0, to: 64, by: 4) {
            var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
            UIColor(red: CGFloat(dots[i]) / 255, green: CGFloat(dots[i + 1]) / 255, blue: CGFloat(dots[i + 2]) / 255, alpha: 1).getHue(&h, saturation: &s, brightness: &b, alpha: &a)
            let score = s * (0.4 + b)
            if score > best.score { best = (score, h, s) }
        }
        return Color(hue: Double(best.hue), saturation: Double(min(0.8, best.saturation)), brightness: 0.95)
    }

    /// The beat Automix found, or where nothing was found the kick in the sound itself.
    private func beat(_ at: Double) -> Double {
        guard let shape, let song = player.song else { return 0 }
        let analysis = analyzer.analysis(song)
        if analysis.isUsable, let found = BeatPhase.shared.at(analysis: analysis, position: at), let since = found.first?.doubleValue, let length = found.second?.doubleValue {
            return min(1, since / 0.05) * exp(-max(0, since - 0.05) * 3.4 / min(1, max(0.35, length))) * (0.45 + 0.55 * shape.level(at))
        }
        return shape.kick(at)
    }

    private func draw(_ shape: SoundShape, _ at: Double, _ pulse: Double, _ context: inout GraphicsContext, _ size: CGSize) {
        let side = size.width - 2 * LiveCover.reach
        let middle = CGPoint(x: size.width / 2, y: size.height / 2), far = size.width / 2
        context.fill(Path(ellipseIn: CGRect(x: middle.x - far, y: middle.y - far, width: far * 2, height: far * 2)),
                     with: .radialGradient(Gradient(colors: [tint.opacity(0.3 + 0.5 * pulse), .clear]), center: middle, startRadius: side * 0.3, endRadius: far))
        context.translateBy(x: LiveCover.reach, y: LiveCover.reach)
        for i in 0..<LiveCover.bars {
            let part = (Double(i) + 0.5) / Double(LiveCover.bars), down = 1 - abs(part * 2 - 1)
            let spot = edgeSpot(part, side: side, corner: 18, gap: 12)
            let level = shape.level(at - down * LiveCover.trail)
            let long = (0.08 + level * level * (1 - 0.35 * down) * (0.82 + 0.18 * pulse)) * 19
            var bar = Path()
            bar.move(to: spot.at)
            bar.addLine(to: CGPoint(x: spot.at.x + spot.out.dx * long, y: spot.at.y + spot.out.dy * long))
            context.stroke(bar, with: .color((down > 0.5 ? tint : .white).opacity(0.3 + 0.6 * level)), style: StrokeStyle(lineWidth: 3, lineCap: .round))
        }
    }
}
