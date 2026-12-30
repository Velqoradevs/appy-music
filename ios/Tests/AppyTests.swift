import AVFoundation
import AppyEngine
import UIKit
import XCTest
@testable import AppyMusic

/// The shared matcher has a Song of its own.
private typealias Song = AppyMusic.Song

/// Runs the real analyser, models and mixer on the simulator, rendering to a file instead of a speaker.
@MainActor final class AppyTests: XCTestCase {
    func testDiscoveryAndListening() throws {
        XCTAssertEqual(recordingKey("Glow", "Nova"), recordingKey("Nova - Glow (Official Audio)", "Nova - Topic"))
        XCTAssertNotEqual(recordingKey("Glow (Live)", "Nova"), recordingKey("Glow", "Nova"))
        XCTAssertThrowsError(try RemoteSource.secure("http://example.org/music/"))
        var time = ListeningTime()
        let key = UUID()
        XCTAssertFalse(time.record(key,position:0,duration:60))
        XCTAssertFalse(time.record(key,position:25,duration:60))
        for pos in 26...54 { XCTAssertFalse(time.record(key,position:Double(pos),duration:60)) }
        XCTAssertTrue(time.record(key,position:55,duration:60))
        XCTAssertFalse(time.record(key,position:56,duration:60))
    }

    private var seed: URL { URL(filePath: ProcessInfo.processInfo.environment["APPY_SEED"] ?? "/tmp/appy-songs") }

    private func songs() throws -> [Song] {
        try ["Test Band - First Light 124.wav", "Test Band - Second Sun 120.wav"].map { name in
            let to = Folders.music.appending(path: name)
            if !FileManager.default.fileExists(atPath: to.path) { try FileManager.default.copyItem(at: seed.appending(path: name), to: to) }
            let file = try AVAudioFile(forReading: to)
            return Song(id: "file:" + name, title: name, artist: "Test Band", album: "", duration: Double(file.length) / file.fileFormat.sampleRate)
        }
    }

    private func measure(_ analyzer: Analyzer, _ songs: [Song]) async throws {
        analyzer.prepare(songs.map { ($0, Library.url($0)) })
        let started = Date.now
        for _ in 0..<3000 where !songs.allSatisfy(analyzer.isMeasured) { try await Task.sleep(for: .milliseconds(200)) }
        XCTAssertTrue(songs.allSatisfy(analyzer.isMeasured), "the songs were not measured")
        print("APPY measuring took \(Int(Date.now.timeIntervalSince(started))) s")
    }

    func testTempoIsFound() async throws {
        let analyzer = Analyzer(), songs = try songs()
        try await measure(analyzer, songs)
        for (song, bpm) in zip(songs, [124.0, 120.0]) {
            let found = analyzer.analysis(song)
            print("APPY \(song.title): \(found.bpm) BPM, key \(found.key), confidence \(found.beatConfidence), \(found.downbeats.count) downbeats")
            XCTAssertEqual(found.bpm, bpm, accuracy: 0.6)
            XCTAssertGreaterThan(found.beatConfidence, 0.55)
        }
    }

    /// Plays the end of one song into the next and checks the beats met, using the sound that came out.
    func testMixIsOnTheBeat() async throws {
        let analyzer = Analyzer(), songs = try songs()
        try await measure(analyzer, songs)
        let store = Store(file: Folders.streamed.appending(path: "test-store.json"))
        store.settings = Settings()
        let format = AVAudioFormat(standardFormatWithSampleRate: 44_100, channels: 2)!
        let player = Player(store: store, library: Library(), analyzer: analyzer, fetcher: Fetcher(store: store), offline: format)
        var made = 0.0
        player.now = { made }
        player.play(songs)
        for _ in 0..<100 where !player.playing { try await Task.sleep(for: .milliseconds(50)) }
        XCTAssertTrue(player.playing, player.trouble ?? "did not start")

        let url = FileManager.default.temporaryDirectory.appending(path: "mix.wav")
        try? FileManager.default.removeItem(at: url)
        let out = try AVAudioFile(forWriting: url, settings: [AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 44_100, AVNumberOfChannelsKey: 2, AVLinearPCMBitDepthKey: 16], commonFormat: .pcmFormatFloat32, interleaved: false)
        let buffer = AVAudioPCMBuffer(pcmFormat: player.engine.manualRenderingFormat, frameCapacity: 1024)!
        func render(_ seconds: Double, write: Bool) throws {
            for _ in 0..<Int(seconds * 44_100 / 1024) {
                XCTAssertEqual(try player.engine.renderOffline(1024, to: buffer), .success)
                if write { try out.write(from: buffer) }
                made += 1024 / 44_100
                player.tick()
            }
        }
        try render(1, write: false)
        let plan = try XCTUnwrap(player.upcoming, "nothing was planned")
        print("APPY plan \(plan.style) \(plan.start)-\(plan.end) on the beat: \(plan.beatMatched)")
        XCTAssertTrue(plan.beatMatched)
        player.seek(plan.start - 14)
        var heardMix = false
        for _ in 0..<70 { try render(1, write: true); heardMix = heardMix || player.mix != nil; if heardMix, player.mix == nil { break } }
        XCTAssertTrue(heardMix, "no mix happened")
        XCTAssertNil(player.mix, "the mix never ended")
        XCTAssertEqual(player.index, 1)
        try render(8, write: true)
        print("APPY beat errors, ms: \(player.beatErrors.map { Int(($0 * 1000).rounded()) })")
        XCTAssertLessThan(abs(player.beatErrors.last ?? 1), 0.015, "the beats were not lined up")
        let kept = XCTAttachment(contentsOfFile: url)
        kept.name = "mix"
        kept.lifetime = .keepAlways
        add(kept)
    }

    func testLinksAreRecognised() {
        let id = "5Rrf7mqN8uus2AaQQQNdc1"
        for (link, service, album) in [("https://open.spotify.com/intl-de/playlist/\(id)?si=abc", PlaylistLink.Service.spotify, false), ("spotify:album:\(id)", .spotify, true),
            ("https://music.apple.com/in/playlist/my-mix/pl.u-abc123?ls=1", .apple, false), ("https://music.amazon.co.uk/albums/B0ABCDEF12?trackAsin=B0X", .amazon, true),
            ("https://music.youtube.com/playlist?list=PLabc_-1&si=q", .youtube, false), ("https://www.deezer.com/en/album/302127", .deezer, true)] {
            XCTAssertEqual(PlaylistLink.place(link)?.service, service, link)
            XCTAssertEqual(PlaylistLink.place(link)?.album, album, link)
        }
        for link in ["https://evilspotify.com/playlist/\(id)", "https://open.spotify.com.evil.example/playlist/\(id)", "https://jiosaavn.com.evil.example/album/a/b", "https://music.amazon.com.evil.example/playlists/B0ABCDEF12"] { XCTAssertNil(PlaylistLink.place(link), link) }
        XCTAssertEqual(PlaylistLink.link(in: "Listen: https://open.spotify.com/playlist/\(id)."), "https://open.spotify.com/playlist/\(id)")
        XCTAssertEqual(PlaylistLink.plain("Rock &amp; Roll &#39;24"), "Rock & Roll '24")
    }

    /// Against the real services. One that turns this data centre away is named, and the rest still have to work.
    func testLinksAreRead() async throws {
        var worked = 0
        for (link, least) in [("https://open.spotify.com/playlist/5Rrf7mqN8uus2AaQQQNdc1", 400), ("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj", 14),
            ("https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb", 40), ("https://music.amazon.in/user-playlists/a322b42ca2d04f40b5cab88dec96bcb7sune", 10),
            ("https://www.jiosaavn.com/featured/trending-today/I3kvhipIy73uCJW60TJk1Q__", 10), ("https://www.deezer.com/en/album/302127", 10), ("https://music.youtube.com/playlist?list=PLMC9KNkIncKtPzgY-5rmhvj7fax8fdxoj", 150)] {
            do {
                let list = try await PlaylistLink.read(link)
                print("APPY link \(list.service) | \(list.name) | \(list.tracks.count) | cut \(list.cutShort) | \(list.tracks.last?.title ?? "") - \(list.tracks.last?.artist ?? "")")
                XCTAssertGreaterThanOrEqual(list.tracks.count, least, link)
                worked += 1
            } catch { print("APPY link failed \(link): \(error.localizedDescription)") }
        }
        XCTAssertGreaterThanOrEqual(worked, 5)
    }

    func testMatcherAndUpdates() {
        let matcher = SongMatcher()
        let hits = [Hit(id: "live", title: "Blinding Lights (Live)", artist: "The Weeknd", seconds: 260), Hit(id: "cover", title: "Blinding Lights", artist: "Somebody Else", seconds: 201), Hit(id: "it", title: "Blinding Lights", artist: "The Weeknd", seconds: 200)]
        XCTAssertEqual(matcher.pick(title: "Blinding Lights", artist: "The Weeknd", seconds: 200, hits: hits), "it")
        XCTAssertEqual(matcher.pick(title: "\u{15e}\u{131}mar\u{131}k", artist: "Tarkan", seconds: 0, hits: [Hit(id: "t", title: "Simarik", artist: "Tarkan", seconds: 190)]), "t")
        XCTAssertEqual(matcher.pick(title: "\u{591c}\u{306b}\u{99c6}\u{3051}\u{308b}", artist: "YOASOBI", seconds: 261, hits: [Hit(id: "y", title: "\u{591c}\u{306b}\u{99c6}\u{3051}\u{308b}", artist: "YOASOBI", seconds: 262)]), "y")
        XCTAssertNil(matcher.problem)
        XCTAssertNil(matcher.pick(title: "Nothing Like It", artist: "Nobody", seconds: 100, hits: hits))
        func release(_ tag: String, _ file: String, _ extra: String = "") -> String { "{\"tag_name\":\"\(tag)\",\"html_url\":\"https://github.com/a/b/releases/tag/\(tag)\",\"body\":\"- **New** [thing](https://x)\",\"assets\":[{\"name\":\"\(file)\"}]\(extra)}" }
        let all = Data("[\(release("v1.10.0", "AppyMusic-1.10.0-iPhone.ipa")),\(release("v1.9.0", "AppyMusic-1.9.0-iPhone.ipa")),\(release("v2.0.0", "AppyMusic-2.0.0-Android.apk")),\(release("v3.0.0", "AppyMusic-3.0.0-iPhone.ipa", ",\"prerelease\":true"))]".utf8)
        XCTAssertEqual(Updates.pick(all, "1.1.0")?.version, "1.10.0")
        XCTAssertEqual(Updates.pick(all, "1.1.0")?.notes, ["New thing"])
        XCTAssertNil(Updates.pick(all, "1.10.0"))
    }

    func testLocalOnlyContactsNothing() async throws {
        Web.allow(false)
        defer { Web.allow(true) }
        for work: () async throws -> Void in [{ _ = try await YouTubeMusic.search("a") }, { _ = try await PlaylistLink.read("https://www.deezer.com/en/album/302127") },
            { _ = try await YouTubeMusic.address(Song(id: "yt:x", title: "", artist: "", album: "", duration: 0), light: false) }] {
            do { try await work(); XCTFail("went online") } catch { XCTAssertTrue(error.localizedDescription.contains("Local Music Only"), error.localizedDescription) }
        }
    }

    /// A made-up session, checked against the formula worked out by hand; and it goes nowhere it should not.
    func testSessionStaysWhereItBelongs() {
        let session = GoogleSession(cookie: "A=1; SAPISID=abc/def; B=x=y", authUser: "0")
        XCTAssertTrue(session.signature("https://music.youtube.com")!.wholeMatch(of: /SAPISIDHASH \d{10}_[0-9a-f]{40}/) != nil)
        XCTAssertNil(GoogleSession(cookie: "A=1").signature("https://music.youtube.com"))
        let was = GoogleSession.current.withLock { let old = $0; $0 = session; return old }
        defer { GoogleSession.current.withLock { $0 = was } }
        let player = URLRequest(url: URL(string: "https://www.youtube.com/youtubei/v1/player?key=1")!)
        XCTAssertFalse(SignedPlayer.canInit(with: player), "the session is used without being asked for")
        SignedPlayer.on.withLock { $0 += 1 }
        defer { SignedPlayer.on.withLock { $0 -= 1 } }
        XCTAssertTrue(SignedPlayer.canInit(with: player))
        for other in ["https://evil.example/youtubei/v1/player", "http://www.youtube.com/youtubei/v1/player", "https://www.youtube.com/watch?v=1", "https://example.org/"] {
            XCTAssertFalse(SignedPlayer.canInit(with: URLRequest(url: URL(string: other)!)), other)
        }
    }

    /// Old recordings and voice have one channel, and some files a low rate. They play, on both sides, and stereo still does after them.
    func testMonoPlays() async throws {
        let file = Folders.streamed.appending(path: "mono-test.wav")
        try? FileManager.default.removeItem(at: file)
        let mono = AVAudioFormat(standardFormatWithSampleRate: 22_050, channels: 1)!
        do {
            let out = try AVAudioFile(forWriting: file, settings: [AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 22_050, AVNumberOfChannelsKey: 1, AVLinearPCMBitDepthKey: 16])
            let tone = AVAudioPCMBuffer(pcmFormat: mono, frameCapacity: 22_050 * 8)!
            tone.frameLength = tone.frameCapacity
            for i in 0..<Int(tone.frameLength) { tone.floatChannelData![0][i] = 0.5 * sinf(Float(i) * 2 * .pi * 440 / 22_050) }
            try out.write(from: tone)
        }
        let store = Store(file: Folders.streamed.appending(path: "test-store-3.json"))
        store.settings = Settings()
        store.settings.normalize = false
        store.settings.automix = false
        let engine = AVAudioEngine(), format = AVAudioFormat(standardFormatWithSampleRate: 44_100, channels: 2)!
        try engine.enableManualRenderingMode(.offline, format: format, maximumFrameCount: 4096)
        let deck = Deck(engine: engine)
        func peaks(_ url: URL) throws -> (Float, Float) {
            try deck.load(Player.Item(song: Song(id: "x", title: "x", artist: "", album: "", duration: 8)), url, at: 0)
            if !engine.isRunning { try engine.start() }
            deck.play()
            let buffer = AVAudioPCMBuffer(pcmFormat: engine.manualRenderingFormat, frameCapacity: 1024)!
            var left: Float = 0, right: Float = 0
            for _ in 0..<80 {
                _ = try engine.renderOffline(1024, to: buffer)
                for i in 0..<Int(buffer.frameLength) { left = max(left, abs(buffer.floatChannelData![0][i])); right = max(right, abs(buffer.floatChannelData![1][i])) }
            }
            return (left, right)
        }
        let one = try peaks(file)
        XCTAssertGreaterThan(one.0, 0.2)
        XCTAssertEqual(one.0, one.1, accuracy: 0.02)
        let stereo = try songs()[0]
        XCTAssertGreaterThan(try peaks(Library.url(stereo)).0, 0.05)
        XCTAssertGreaterThan(try peaks(file).1, 0.2)
    }

    func testSoundIsUntouchedAtRest() async throws {
        let song = try songs()[0], store = Store(file: Folders.streamed.appending(path: "test-store-2.json"))
        store.settings = Settings()
        store.settings.normalize = false
        store.settings.automix = false
        let format = AVAudioFormat(standardFormatWithSampleRate: 44_100, channels: 2)!
        let player = Player(store: store, library: Library(), analyzer: Analyzer(), fetcher: Fetcher(store: store), offline: format)
        player.play([song])
        for _ in 0..<100 where !player.playing { try await Task.sleep(for: .milliseconds(50)) }
        let buffer = AVAudioPCMBuffer(pcmFormat: player.engine.manualRenderingFormat, frameCapacity: 1024)!
        for _ in 0..<200 { _ = try player.engine.renderOffline(1024, to: buffer) }
        XCTAssertGreaterThan(player.takePeak(), 0.3)
        XCTAssertLessThan(player.takePeak(), 0.01)
    }

    /// YouTube's sound comes as fragmented MP4, which has to open like any other file.
    func testFragmentedAudioOpens() async throws {
        let from = seed.appending(path: "other/fragmented.m4a"), to = Folders.streamed.appending(path: "fragmented.m4a")
        try? FileManager.default.removeItem(at: to)
        try FileManager.default.copyItem(at: from, to: to)
        try await Fetcher.settle(to, expecting: 20)
        let file = try AVAudioFile(forReading: to)
        XCTAssertEqual(Double(file.length) / file.fileFormat.sampleRate, 20, accuracy: 0.5)
        file.framePosition = file.length / 2
        let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: 4096)!
        try file.read(into: buffer)
        XCTAssertEqual(buffer.frameLength, 4096)
    }

    func testWebSources() async throws {
        let songs = try await YouTubeMusic.search("daft punk instant crush")
        XCTAssertFalse(songs.isEmpty)
        XCTAssertTrue(songs.allSatisfy { $0.art?.hasPrefix("https://") == true }, "covers are missing")
        print("APPY YouTube: \(songs.first.map { "\($0.title) | \($0.artist) | \($0.album) | \($0.duration)" } ?? "-")")
        let radio = try await YouTubeMusic.radio(songs[0])
        XCTAssertGreaterThan(radio.count, 5)
        let words = await LyricsFinder().lyrics(Song(id: "x", title: "Banana Pancakes", artist: "Jack Johnson", album: "", duration: 191))
        print("APPY lyrics: \(words?.source ?? "none"), \(words?.lines.count ?? 0) lines, by word: \(words?.lines.contains { !$0.words.isEmpty } ?? false)")
        XCTAssertGreaterThan(words?.lines.count ?? 0, 5)
    }

    private func testServer(password: String) -> Server {
        let server: Server = Server(name: "Test Server", url: "http://localhost:8123", user: "test")
        let key: String = "server-" + server.id
        Secrets.set(key, password)
        XCTAssertEqual(Secrets.get(key), password, "the keychain did not keep the password")
        return server
    }

    /// The server turns a wrong password away, and the listener reads the server's own words for it.
    func testServerPassword() async throws {
        let wrong: Server = testServer(password: "wrong")
        var said: String = "nothing"
        do { try await Subsonic.test(wrong) } catch { said = error.localizedDescription }
        XCTAssertEqual(said, "Wrong username or password")
        let right: Server = testServer(password: "sesame")
        try await Subsonic.test(right)
    }

    /// Local Music Only holds back the listener's own server too.
    func testLocalOnlyLeavesServersAlone() async throws {
        let server: Server = testServer(password: "sesame")
        Web.allow(false)
        var said: String = "went online"
        do { try await Subsonic.test(server) } catch { said = error.localizedDescription }
        Web.allow(true)
        XCTAssertTrue(said.contains("Local Music Only"), said)
    }

    /// A list is kept whole, stays kept for the next start, plays from the phone, and can be let go again.
    @MainActor func testDownloadsStay() async throws {
        let store = Store(file: FileManager.default.temporaryDirectory.appending(path: UUID().uuidString + ".json"))
        store.settings.online = true
        store.settings.highQuality = false
        let fetcher = Fetcher(store: store)
        let server: Server = testServer(password: "sesame")
        store.settings.servers = [server]
        let songs = try await Subsonic.search(server, "test band")
        XCTAssertEqual(songs.count, 2)
        fetcher.keepAll(songs)
        XCTAssertTrue(fetcher.isBusy)
        for _ in 0..<150 where fetcher.isBusy { try await Task.sleep(for: .seconds(1)) }
        XCTAssertFalse(fetcher.isBusy, "still busy: \(fetcher.problem ?? "-")")
        let next = Fetcher(store: store)
        next.resume()
        for song in songs {
            XCTAssertTrue(next.isKept(song), "\(song.title) is not kept")
            XCTAssertEqual(next.file(song)?.deletingLastPathComponent().lastPathComponent, "kept")
            XCTAssertTrue(store.data.kept.contains { $0.id == song.id })
            next.forget(song)
            XCTAssertFalse(next.isKept(song))
        }
        XCTAssertTrue(store.data.kept.isEmpty)
    }

    /// YouTube often refuses data centres, where this runs, so a refusal is reported rather than failed.
    func testYouTubePlays() async throws {
        let song = Song(id: "yt:khnokW3Mw24", title: "Instant Crush", artist: "Daft Punk", album: "", duration: 338)
        do {
            let url = try await Fetcher(store: Store(file: Folders.streamed.appending(path: "s3.json"))).fetch(song)
            let file = try AVAudioFile(forReading: url)
            print("APPY YouTube sound: \(Double(file.length) / file.fileFormat.sampleRate) s, \(file.fileFormat)")
            XCTAssertGreaterThan(Double(file.length) / file.fileFormat.sampleRate, 300)
        } catch {
            var request = URLRequest(url: URL(string: "https://www.youtube.com/watch?v=\(song.rest)&hl=en")!)
            request.setValue("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15", forHTTPHeaderField: "User-Agent")
            let page = String(decoding: try await URLSession.shared.data(for: request).0, as: UTF8.self)
            let why = page.range(of: "\"playabilityStatus\":").map { String(page[$0.lowerBound...].prefix(230)) } ?? "no answer in \(page.count) characters"
            print("APPY YouTube sound refused: \(error). YouTube says: \(why)")
            // Only YouTube turning this machine away excuses it. If it would have played here, the app is at fault.
            XCTAssertFalse(why.contains("\"status\":\"OK\""), "YouTube was willing, and the app could not play it")
            throw XCTSkip("YouTube refused this machine: \(error.localizedDescription)")
        }
    }

    /// Backing vocals sung over the line are lit on their own, whether the source marks them or only brackets them.
    /// LRCLIB's word times, and Apple's kind of file as the other sources send it.
    func testTimedWordsAreRead() {
        let file = """
        version: '1.0'
        metadata:
          title: Example
        lines:
        - text: I've been here, waiting
          start_ms: 2000
          end_ms: 4000
          words:
          - text: 'I''ve '
            start_ms: 2010
          - text: 'been '
            start_ms: 2400
          - text: 'here, '
            start_ms: 2800
            end_ms: 3100
          - text: waiting
            start_ms: 3200
        - text: >-
            A line so long that it was
            folded over two rows
          start_ms: 5000
        plain: |
          nothing from here on
        """
        let lines = Lyricsfile.parse(file)
        XCTAssertEqual(lines.map(\.text), ["I've been here, waiting", "A line so long that it was folded over two rows"])
        XCTAssertEqual(lines[0].words.map(\.text), ["I've ", "been ", "here, ", "waiting"])
        XCTAssertEqual(lines[0].words.map(\.end), [2.4, 2.8, 3.1, 4])
        XCTAssertTrue(lines[1].words.isEmpty)
        XCTAssertTrue(Lyricsfile.parse("[00:01.00] an lrc file").isEmpty)

        let apple = Ttml.parse(#"<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="1:09.615" end="1:15.9"><span begin="1:09.615" end="1:13.119">Mujhko</span> <span begin="1:13.119" end="1:13.856">itna</span> <span ttm:role="x-bg"><span begin="1:14" end="1:15">(haan)</span></span><span ttm:role="x-translation">Tell me</span></p><p begin="80" end="82">Only a line</p></div></body></tt>"#)
        XCTAssertEqual(apple.map(\.text), ["Mujhko itna", "Only a line"])
        XCTAssertEqual(apple[0].words.map(\.start), [69.615, 73.119])
        XCTAssertEqual(apple[0].behindText, "haan")
        XCTAssertEqual(apple[1].start, 80)
    }

    /// Lyrics are kept, and come back as they were.
    func testLyricsAreKept() async throws {
        let song = Song(id: "x:kesariya-test", title: "Kesariya", artist: "Arijit Singh", album: "", duration: 268)
        let found = await LyricsFinder().lyrics(song)
        print("APPY Kesariya: \(found?.source ?? "none"), by word: \(found?.byWord ?? false)")
        let lyrics = try XCTUnwrap(found, "no lyrics")
        let kept = try XCTUnwrap(LyricsFinder.saved(song))
        XCTAssertEqual(kept.0.lines, lyrics.lines)
    }

    @MainActor func testBackupComesBack() throws {
        func place() -> URL { FileManager.default.temporaryDirectory.appending(path: UUID().uuidString + ".json") }
        let song = Song(id: "file:a.m4a", title: "A", artist: "B", album: "", duration: 60)
        let old = Store(file: place()), file = place()
        old.settings.accent = 3
        old.data.playlists = [Playlist(name: "Mine", songs: [song])]
        old.played(song); old.played(song)
        try XCTUnwrap(old.backup()).write(to: file)
        let new = Store(file: place())
        XCTAssertTrue(new.restore(file))
        XCTAssertEqual(new.settings.accent, 3)
        XCTAssertEqual(new.data.playlists.first?.songs, [song])
        XCTAssertEqual(ListeningPage.top(new.data, []).first?.plays, 2)
        try Data("{}".utf8).write(to: file)
        XCTAssertFalse(new.restore(file))
        XCTAssertEqual(new.settings.accent, 3)
    }

    func testBackingVocals() {
        func word(_ text: String, _ at: Int, _ long: Int, _ back: Bool? = nil) -> [String: Any] {
            var w: [String: Any] = ["text": text, "time": at, "duration": long]
            if let back { w["isBackground"] = back }
            return w
        }
        let bracketed: [String: Any] = ["lyrics": [["time": 1000, "text": "", "syllabus": [word("Look ", 1000, 500), word("at ", 1500, 500), word("ya ", 2000, 900), word("(Ladies ", 1200, 600), word("and)", 1800, 400)]]]]
        let marked: [String: Any] = ["lyrics": [["time": 1000, "text": "", "syllabus": [word("Look ", 1000, 500), word("(Hey)", 1400, 300, true)]]]]
        let after: [String: Any] = ["lyrics": [["time": 1000, "text": "", "syllabus": [word("Stay ", 1000, 500), word("(with ", 1500, 300), word("me)", 1800, 300)]]]]
        let one = LyricsFinder.parse(bracketed)[0], two = LyricsFinder.parse(marked)[0], three = LyricsFinder.parse(after)[0]
        XCTAssertEqual(one.text, "Look at ya")
        XCTAssertEqual(one.behindText, "Ladies and")
        XCTAssertEqual(two.text, "Look")
        XCTAssertEqual(two.behindText, "Hey")
        XCTAssertEqual(three.text, "Stay (with me)")
        XCTAssertTrue(three.behind.isEmpty)
    }

    func testSoundShape() throws {
        // Silence, but for 80 ms of 60 Hz at every whole second.
        let url = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).wav")
        defer { try? FileManager.default.removeItem(at: url) }
        let format = AVAudioFormat(standardFormatWithSampleRate: 8_000, channels: 1)!
        let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 48_000)!
        buffer.frameLength = 48_000
        for i in 0..<48_000 { buffer.floatChannelData![0][i] = i % 8_000 < 640 ? Float(sin(2 * Double.pi * 60 * Double(i) / 8_000)) * 0.3 : 0 }
        try AVAudioFile(forWriting: url, settings: format.settings).write(from: buffer)
        let shape = try XCTUnwrap(SoundShape.of(url))
        for second in 1...5 {
            let at = Double(second)
            XCTAssertGreaterThan(shape.level(at + 0.05), 0.6)
            XCTAssertGreaterThan(shape.kick(at + 0.05), 0.6)
            XCTAssertLessThan(shape.level(at + 0.5), 0.05)
            XCTAssertLessThan(shape.kick(at + 0.6), 0.05)
        }
        XCTAssertEqual(shape.level(-1), 0)
        XCTAssertEqual(shape.level(99), 0)
    }

    func testBarsGoEvenlyRoundTheCover() {
        let spots = (0..<92).map { edgeSpot((Double($0) + 0.5) / 92, side: 250, corner: 18, gap: 12) }
        for i in 0..<92 {
            let a = spots[i], b = spots[(i + 1) % 92], m = spots[91 - i]
            XCTAssertEqual(hypot(a.out.dx, a.out.dy), 1, accuracy: 1e-6)
            XCTAssertTrue((9...12.5).contains(hypot(a.at.x - b.at.x, a.at.y - b.at.y)))
            XCTAssertEqual(a.at.x + m.at.x, 250, accuracy: 0.01)
            XCTAssertEqual(a.at.y, m.at.y, accuracy: 0.01)
        }
    }

    func testCoverTintsKeepTheirQuarter() throws {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: CGSize(width: 64, height: 64), format: format).image { context in
            for (i, colour) in [UIColor(red: 0.5, green: 0.05, blue: 0.05, alpha: 1), UIColor(red: 0.05, green: 0.4, blue: 0.05, alpha: 1),
                                UIColor(red: 0.05, green: 0.1, blue: 0.6, alpha: 1), UIColor(white: 0.3, alpha: 1)].enumerated() {
                colour.setFill()
                context.fill(CGRect(x: i % 2 * 32, y: i / 2 * 32, width: 32, height: 32))
            }
        }
        let found = try XCTUnwrap(CoverTints(image)).quarters
        XCTAssertGreaterThan(found[0].x, 0.9)
        XCTAssertLessThan(found[0].y, 0.3)
        XCTAssertGreaterThan(found[1].y, 0.9)
        XCTAssertGreaterThan(found[2].z, 0.9)
        XCTAssertEqual(found[3].x, found[3].y, accuracy: 0.03)
    }

    func testSongOrder() {
        func song(_ id: String, _ title: String, _ album: String, _ track: Int, _ long: Double) -> Song { Song(id: id, title: title, artist: "", album: album, duration: long, track: track) }
        let songs = [song("1", "b", "Two", 1, 9), song("2", "a", "One", 2, 7), song("3", "C", "One", 1, 8)]
        func ids(_ order: SongOrder, _ reversed: Bool = false) -> String { order.sorted(songs, reversed: reversed).map(\.id).joined() }
        XCTAssertEqual(ids(.library), "123")
        XCTAssertEqual(ids(.library, true), "321")
        XCTAssertEqual(ids(.title), "213")
        XCTAssertEqual(ids(.length, true), "132")
        XCTAssertEqual(ids(.album), "321")
        XCTAssertEqual(ids(.album, true), "132")
    }

    func testAudioOffers() {
        func answer(_ formats: [JSON], status: String = "OK") -> JSON { ["playabilityStatus": ["status": status], "videoDetails": ["videoId": "sample00001"], "streamingData": ["adaptiveFormats": formats]] }
        let cipher = "s=abc&sp=sig&url=https%3A%2F%2Frr1.googlevideo.com%2Fvideoplayback%3Fn%3D1%26c%3DWEB_REMIX"
        let formats: [JSON] = [["mimeType": "audio/webm; codecs=opus", "averageBitrate": 160_000, "url": "https://rr1.googlevideo.com/opus"],
                               ["mimeType": "audio/mp4; codecs=mp4a", "averageBitrate": 129_000, "signatureCipher": cipher],
                               ["mimeType": "audio/mp4; codecs=mp4a", "averageBitrate": 48_000, "url": "https://rr1.googlevideo.com/light"],
                               ["mimeType": "audio/mp4; codecs=mp4a", "averageBitrate": 256_000, "url": "https://googlevideo.com.example/no"]]
        XCTAssertEqual(AudioOffer.pick(answer(formats), "sample00001", light: false), AudioOffer(url: "https://rr1.googlevideo.com/videoplayback?n=1&c=WEB_REMIX", cipher: cipher, rate: 129_000))
        XCTAssertEqual(AudioOffer.pick(answer(formats), "sample00001", light: true)?.url, "https://rr1.googlevideo.com/light")
        XCTAssertNil(AudioOffer.pick(answer(formats), "another0001", light: false))
        XCTAssertNil(AudioOffer.pick(answer(formats, status: "UNPLAYABLE"), "sample00001", light: false))
        XCTAssertNil(AudioOffer.pick([:], "sample00001", light: false))
        for bad in ["http://rr1.googlevideo.com/a", "https://a:b@rr1.googlevideo.com/a", "https://evilgooglevideo.com/a"] { XCTAssertFalse(AudioOffer.isAudioHost(bad), bad) }
    }

    /// YouTube's player of the day, read on the phone's own engine, and an address made with it.
    func testReadsThePlayer() async throws {
        XCTAssertEqual(PlayerDecoder.name(in: #"scriptUrl = 'https:\/\/www.youtube.com\/s\/player\/4c4e7363\/www-widgetapi.vflset'"#), "4c4e7363")
        XCTAssertNil(PlayerDecoder.name(in: "nothing here"))
        let decoder = PlayerDecoder()
        for old in (try? FileManager.default.contentsOfDirectory(at: Folders.support, includingPropertiesForKeys: nil)) ?? [] where old.lastPathComponent.hasPrefix("player-") { try? FileManager.default.removeItem(at: old) }
        let began = Date.now
        let stamp = try await decoder.timestamp()
        print("APPY player read in \(Date.now.timeIntervalSince(began)) s, timestamp \(stamp)")
        XCTAssertGreaterThan(stamp, 20_000)
        let letters = String("AOq0QJ8wRAIgabcdefghijklmnopqrstuvwxyz0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrst")
        let cipher = "s=\(letters)&sp=sig&url=https%3A%2F%2Frr1.googlevideo.com%2Fvideoplayback%3Fn%3DAbCdEfGhIjKlMnOp%26c%3DWEB_REMIX"
        let made = try await decoder.address(cipher)
        let parts = URLComponents(string: made)?.queryItems ?? []
        let sig = parts.first { $0.name == "sig" }?.value ?? "", n = parts.first { $0.name == "n" }?.value ?? ""
        XCTAssertTrue(AudioOffer.isAudioHost(made), made)
        XCTAssertGreaterThan(sig.count, 60)
        XCTAssertNotEqual(sig, letters)
        XCTAssertFalse(n.isEmpty)
        XCTAssertNotEqual(n, "AbCdEfGhIjKlMnOp")
        // A second one starts from what the first one kept.
        let again = PlayerDecoder(), second = Date.now
        let same = try await again.timestamp()
        XCTAssertEqual(same, stamp)
        XCTAssertLessThan(Date.now.timeIntervalSince(second), 5)
        let twice = try await again.address(cipher)
        XCTAssertEqual(URLComponents(string: twice)?.queryItems?.first { $0.name == "sig" }?.value, sig)
        do { _ = try await again.address("nonsense"); XCTFail("made an address of nonsense") } catch {}
    }

    private func words(_ parts: [(String, String?)]) -> JSON {
        ["runs": parts.map { text, page -> JSON in page.map { ["text": text, "navigationEndpoint": ["browseEndpoint": ["browseId": $0]]] } ?? ["text": text] }]
    }
    private func line(_ title: String, _ about: [(String, String?)], video: String? = nil, page: String? = nil) -> JSON {
        let columns: [JSON] = [words([(title, nil)]), words(about)].map { ["musicResponsiveListItemFlexColumnRenderer": ["text": $0]] }
        var item: JSON = ["flexColumns": columns]
        if let video { item["playlistItemData"] = ["videoId": video] }
        if let page { item["navigationEndpoint"] = ["browseEndpoint": ["browseId": page]] }
        return ["musicResponsiveListItemRenderer": item]
    }

    func testSearchPage() {
        let dot: (String, String?) = (" • ", nil)
        let card: JSON = ["title": words([("Seedhe Maut", "UCabc")]), "subtitle": words([("Artist", nil), dot, ("12.4M monthly audience", nil)]),
                          "buttons": [["command": ["watchPlaylistEndpoint": ["playlistId": "RDAOx"]]], ["command": ["watchPlaylistEndpoint": ["playlistId": "RDEMx"]]]],
                          "contents": [line("KODAK", [("Song", nil), dot, ("6:04", nil)], video: "v1")]]
        func section(_ row: JSON) -> JSON { ["itemSectionRenderer": ["contents": [row]]] }
        let sections: [JSON] = [["musicCardShelfRenderer": card],
                                section(line("Hola Amigo", [("Song", nil), dot, ("KR$NA", "UC1"), (" & ", nil), ("Seedhe Maut", "UCabc")], video: "v2")),
                                section(line("King", [("Artist", nil), dot, ("38.8M monthly audience", nil)], page: "UC2")),
                                section(line("Lunch Break", [("Album", nil), dot, ("Seedhe Maut", "UCabc")], page: "MPREb_1")),
                                section(line("A Show", [("Podcast", nil)], page: "MPSP1"))]
        let found = YouTubeMusic.found(in: ["contents": ["sectionListRenderer": ["contents": sections]]])
        XCTAssertEqual(found.artist?.title, "Seedhe Maut")
        XCTAssertEqual(found.artist?.subtitle, "12.4M monthly audience")
        XCTAssertEqual(found.lists, ArtistLists(shuffle: "RDAOx", mix: "RDEMx"))
        XCTAssertEqual(found.best.map(\.artist), ["Seedhe Maut"])
        XCTAssertEqual(found.best.first?.duration, 364)
        XCTAssertEqual(found.songs.map(\.artist), ["KR$NA, Seedhe Maut"])
        XCTAssertEqual(found.artists.map(\.title), ["King"])
        XCTAssertEqual(found.albums.map(\.id), ["MPREb_1"])
        XCTAssertTrue(found.playlists.isEmpty)
        // Somebody called what was typed goes before whom the page opened with.
        let rapper = YouTubeMusic.row(line("KR$NA", [("242M monthly audience", nil)], page: "UC1")["musicResponsiveListItemRenderer"] as! JSON)!
        XCTAssertEqual(YouTubeMusic.better("krshna", found, [rapper])?.title, "KR$NA")
        XCTAssertNil(YouTubeMusic.better("seedhe mout", found, [rapper]))
        XCTAssertEqual(YouTubeMusic.better("king", found, [rapper])?.title, "King")
        // A song looked for by name is the first answer itself, not only what comes under it.
        let watch: JSON = ["watchEndpoint": ["videoId": "v9"]]
        let title: JSON = ["runs": [["text": "Banana Pancakes", "navigationEndpoint": watch]]]
        let song: JSON = ["title": title, "subtitle": words([("Song", nil), dot, ("Jack Johnson", "UC9"), dot, ("3:12", nil)]),
                          "contents": [line("Go On", [("Song", nil), dot, ("Jack Johnson", "UC9")], video: "v8")]]
        let named = YouTubeMusic.found(in: ["contents": ["sectionListRenderer": ["contents": [["musicCardShelfRenderer": song]]]]])
        XCTAssertNil(named.artist)
        XCTAssertEqual(named.songs.map(\.title), ["Banana Pancakes", "Go On"])
        XCTAssertEqual(named.songs.first?.id, "yt:v9")
        XCTAssertEqual(named.songs.first?.artist, "Jack Johnson")
        XCTAssertEqual(named.songs.first?.duration, 192)
    }

    func testNames() {
        XCTAssertTrue(Names.alike("krshna", "KR$NA"))
        XCTAssertTrue(Names.alike("ap dilon", "AP Dhillon"))
        XCTAssertTrue(Names.alike("beyonce", "Beyoncé"))
        XCTAssertFalse(Names.alike("red", "ked"))
        XCTAssertFalse(Names.alike("ap", "AP Dhillon"))
        XCTAssertEqual(Names.split("Pritam, Arijit Singh & Amitabh Bhattacharya"), ["Pritam", "Arijit Singh", "Amitabh Bhattacharya"])
    }

    func testWaysToASong() {
        XCTAssertEqual(YouTubeMusic.ways(signedIn: false).prefix(4), [.open, .open, .open, .open])
        XCTAssertEqual(YouTubeMusic.ways(signedIn: true).first, .own)
        XCTAssertTrue(YouTubeMusic.ways(signedIn: true).contains(.open))
    }

    func testDrawerAndMixMark() {
        XCTAssertTrue(Drawer.opens(0.1, 3)); XCTAssertFalse(Drawer.opens(0.9, -3)); XCTAssertTrue(Drawer.opens(0.6, 0)); XCTAssertFalse(Drawer.opens(0.2, 0.4))
        for toEnd in [true, false] {
            let places = MixGlow.stops(toEnd: toEnd).map(\.location)
            XCTAssertEqual(places, places.sorted()); XCTAssertEqual(places.first, 0); XCTAssertEqual(places.last, 1)
        }
    }
}
