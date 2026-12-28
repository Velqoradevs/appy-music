import Foundation
import JavaScriptCore
import os

/// Reads YouTube's own player, which is needed to ask for a song properly and to make sense of the answer. The work is done by
/// the desktop app's library (shared/assets/decoder.js, built from desktop/android-decoder) in an engine of its own, with no page
/// and no network, so it goes on while the phone is locked.
final class PlayerDecoder: @unchecked Sendable {
    static let shared = PlayerDecoder()

    private struct State { var reading: Task<Int, Error>?; var since = Date.distantPast }
    private let state = OSAllocatedUnfairLock(initialState: State())
    /// Held while the engine works, one question at a time.
    private let turn = NSLock()
    private var engine: JSContext?

    /// The player's signature timestamp. Without it every song is answered as if it could not be played.
    func timestamp() async throws -> Int {
        let reading = state.withLock { now -> Task<Int, Error> in
            if let same = now.reading, Date.now.timeIntervalSince(now.since) < 3 * 3600 { return same }
            let fresh = Task { try await self.read() }
            now = State(reading: fresh, since: .now)
            return fresh
        }
        do { return try await reading.value } catch {
            stale()
            throw error
        }
    }

    /// Looks for a newer player before the next song: an address this one made was refused.
    func stale() { state.withLock { $0 = State() } }

    /// The plain address inside a ciphered one.
    func address(_ cipher: String) async throws -> String { try await ask("address", [cipher]) }

    static func name(in page: String) -> String? {
        page.firstMatch(of: #/player\\?\/([a-zA-Z0-9_-]{8})\\?\//#).map { String($0.output.1) }
    }

    private func read() async throws -> Int {
        guard let name = PlayerDecoder.name(in: try await text("https://www.youtube.com/iframe_api")) else { throw Failure("YouTube's player was not found") }
        let file = Folders.support.appending(path: "player-\(name).json")
        if let kept = try? String(contentsOf: file, encoding: .utf8), let said = try? await ask("restore", [kept]), let stamp = Int(said), stamp > 0 { return stamp }
        let source = try await text("https://www.youtube.com/s/player/\(name)/player_es6.vflset/en_US/base.js")
        guard let stamp = Int(try await ask("load", [name, source])), stamp > 0 else { throw Failure("YouTube's player has changed") }
        // Reading a player takes a phone seconds, so what came of it is kept until YouTube has a new one.
        if let kept = try? await ask("keep", []) {
            let old = (try? FileManager.default.contentsOfDirectory(at: Folders.support, includingPropertiesForKeys: nil)) ?? []
            for one in old where one.lastPathComponent.hasPrefix("player-") && one.pathExtension == "json" { try? FileManager.default.removeItem(at: one) }
            try? Data(kept.utf8).write(to: file, options: .atomic)
        }
        return stamp
    }

    private func text(_ address: String) async throws -> String {
        let (data, answer) = try await Web.session.data(from: Web.url(address))
        guard (answer as? HTTPURLResponse)?.statusCode == 200 else { throw Failure("YouTube's player did not come") }
        return String(decoding: data, as: UTF8.self)
    }

    private func ask(_ what: String, _ words: [String]) async throws -> String {
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<String, Error>) in
            // A thread of its own: reading the player goes deeper than the shared ones have room for.
            let thread = Thread { done.resume(with: Result { try self.answer(what, words) }) }
            thread.stackSize = 8 << 20
            thread.qualityOfService = .userInitiated
            thread.start()
        }
    }

    private func answer(_ what: String, _ words: [String]) throws -> String {
        turn.lock()
        defer { turn.unlock() }
        let engine = try self.engine ?? start()
        engine.exception = nil
        engine.objectForKeyedSubscript("ask")?.call(withArguments: [what, words])
        // What `ask` promised is settled by the time it has returned.
        let said = engine.objectForKeyedSubscript("answer")?.call(withArguments: [])?.toArray() as? [String] ?? []
        guard said.count == 2, said[0] == "ok" else { throw Failure("YouTube's player could not be read: \((said.last ?? engine.exception?.toString() ?? "no answer").prefix(120))") }
        return said[1]
    }

    private func start() throws -> JSContext {
        guard let file = Bundle.main.url(forResource: "decoder", withExtension: "js"), let script = try? String(contentsOf: file, encoding: .utf8), let made = JSContext() else { throw Failure("The player's reader is missing") }
        made.evaluateScript(script)
        if let problem = made.exception { throw Failure("The player's reader did not start: \(problem.toString() ?? "")") }
        engine = made
        return made
    }
}

/// One of the ways YouTube offers a song's sound. With a `cipher`, `url` is not usable until that has been read.
struct AudioOffer: Equatable {
    let url: String, cipher: String?, rate: Int

    /// AAC, the kind an iPhone plays by itself, for this song only and from YouTube's own servers.
    static func pick(_ answer: JSON, _ id: String, light: Bool) -> AudioOffer? {
        guard (answer["playabilityStatus"] as? JSON)?["status"] as? String == "OK", (answer["videoDetails"] as? JSON)?["videoId"] as? String == id,
              let formats = (answer["streamingData"] as? JSON)?["adaptiveFormats"] as? [JSON] else { return nil }
        let offers = formats.compactMap { format -> AudioOffer? in
            guard (format["mimeType"] as? String)?.hasPrefix("audio/mp4") == true, let rate = (format["averageBitrate"] ?? format["bitrate"]) as? Int else { return nil }
            if let url = format["url"] as? String { return isAudioHost(url) ? AudioOffer(url: url, cipher: nil, rate: rate) : nil }
            guard let cipher = format["signatureCipher"] as? String,
                  let url = URLComponents(string: "https://x/?" + cipher)?.queryItems?.first(where: { $0.name == "url" })?.value, isAudioHost(url) else { return nil }
            return AudioOffer(url: url, cipher: cipher, rate: rate)
        }
        return light ? offers.min { $0.rate < $1.rate } : offers.max { $0.rate < $1.rate }
    }

    static func isAudioHost(_ address: String) -> Bool {
        guard let parts = URLComponents(string: address) else { return false }
        return parts.scheme == "https" && parts.host?.hasSuffix(".googlevideo.com") == true && parts.user == nil && parts.password == nil
    }
}
