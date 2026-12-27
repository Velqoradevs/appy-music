import Foundation

struct LyricWord: Hashable, Codable { let start: Double; let end: Double; let text: String }
struct LyricLine: Identifiable, Hashable, Codable {
    var id: Int
    let start: Double
    let text: String
    var words: [LyricWord] = []
    /// What is sung behind the line, often while the line itself still goes on.
    var behind: [LyricWord] = []
    var behindText: String { behind.map(\.text).joined().trimmingCharacters(in: .whitespacesAndNewlines) }
    /// The last sound of the line, its backing included. Zero when only the start is known.
    var end: Double { max(words.last?.end ?? 0, behind.last?.end ?? 0) }
}
struct Lyrics: Codable {
    let lines: [LyricLine]; let timed: Bool; let source: String
    var byWord: Bool { lines.contains { !$0.words.isEmpty } }
}

/// Asks every source at once. Lines are shown as soon as anybody has them, and give way to a version timed word by word when one comes.
actor LyricsFinder {
    private var known: [String: Lyrics] = [:]
    private var good: String?
    private static let mirrors = ["https://lyricsplus.binimum.org", "https://lyricsplus.prjktla.my.id", "https://lyricsplus.atomix.one", "https://lyricsplus-seven.vercel.app"]

    func lyrics(_ song: Song, early: (@Sendable (Lyrics) async -> Void)? = nil) async -> Lyrics? {
        if let found = known[song.id] { return found }
        let saved = LyricsFinder.saved(song)
        if let saved, saved.1 || !Net.connected { known[song.id] = saved.0; return saved.0 }
        if let saved { await early?(saved.0) }
        let title = song.title.replacingOccurrences(of: #"(?i)\s*[(\[](from|feat|ft|with|official|audio|video|lyric|remaster|live)[^)\]]*[)\]]"#, with: "", options: .regularExpression)
        let artist = song.artist.components(separatedBy: CharacterSet(charactersIn: ",&")).first?.trimmingCharacters(in: .whitespaces) ?? song.artist
        let length = song.duration
        var best: Lyrics?, shown = saved != nil
        await withTaskGroup(of: Lyrics?.self) { group in
            group.addTask { await self.better(title, artist, length) }
            group.addTask { await self.plus(title, artist, length) }
            group.addTask { await self.lrclib(title, artist, length) }
            group.addTask { await self.bini(title, artist, length) }
            for await one in group {
                guard let one, !Task.isCancelled else { continue }
                if one.byWord { best = one; group.cancelAll(); break }
                if best == nil || one.timed && best?.timed == false { best = one }
                if one.timed, !shown { shown = true; await early?(one) }
            }
        }
        guard !Task.isCancelled else { return nil }
        if let best { known[song.id] = best; LyricsFinder.save(song, best) }
        return best ?? saved?.0
    }

    /// Has them waiting before anybody opens the page.
    func prepare(_ song: Song) async { _ = await lyrics(song) }

    // MARK: Kept on the phone

    private static func file(_ song: Song) -> URL { Folders.lyrics.appending(path: song.fileName + ".json") }
    /// What is kept, and whether it is as good as it gets: lyrics timed only by the line are looked for again after a week.
    static func saved(_ song: Song) -> (Lyrics, Bool)? {
        let file = file(song)
        guard let data = try? Data(contentsOf: file), let found = try? JSONDecoder().decode(Lyrics.self, from: data) else { return nil }
        let at = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
        return (found, found.byWord || at.timeIntervalSinceNow > -7 * 86_400)
    }
    static func save(_ song: Song, _ lyrics: Lyrics) { if let data = try? JSONEncoder().encode(lyrics) { try? data.write(to: file(song), options: .atomic) } }

    // MARK: The sources

    private func better(_ title: String, _ artist: String, _ duration: Double) async -> Lyrics? {
        for path in ["getLyrics", "qq/getLyrics"] {
            guard let json = await get("https://lyrics-api.boidu.dev/" + path, ["s": title, "a": artist, "d": String(Int(duration.rounded()))], seconds: 9) as? JSON, let text = json["ttml"] as? String else { continue }
            let lines = Ttml.parse(text)
            if !lines.isEmpty { return Lyrics(lines: lines, timed: true, source: "BetterLyrics") }
        }
        return nil
    }

    private func bini(_ title: String, _ artist: String, _ duration: Double) async -> Lyrics? {
        guard let json = await get("https://lyrics-api.binimum.org/", ["track": title, "artist": artist, "duration": String(Int(duration.rounded()))], seconds: 9) as? JSON,
              let hit = (json["results"] as? [JSON])?.first(where: { LyricsFinder.away($0, duration) <= 3 }), let address = hit["lyricsUrl"] as? String, let url = try? Web.url(address),
              let (data, answer) = try? await Web.session.data(for: URLRequest(url: url, timeoutInterval: 9)), (answer as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        let lines = Ttml.parse(String(decoding: data, as: UTF8.self))
        return lines.isEmpty ? nil : Lyrics(lines: lines, timed: true, source: "BiniLyrics")
    }

    /// Seconds between a published song's length and the one playing; none when either is unknown.
    private static func away(_ song: JSON, _ duration: Double) -> Double {
        let length = (song["duration"] as? NSNumber)?.doubleValue ?? 0
        return length <= 0 || duration <= 0 ? 0 : abs(length - duration)
    }

    private func get(_ base: String, _ query: KeyValuePairs<String, String>, seconds: Double) async -> Any? {
        guard let url = try? Web.url(base, query) else { return nil }
        guard let (data, answer) = try? await Web.session.data(for: URLRequest(url: url, timeoutInterval: seconds)), (answer as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return try? JSONSerialization.jsonObject(with: data)
    }

    private func plus(_ title: String, _ artist: String, _ duration: Double) async -> Lyrics? {
        for host in ([good].compactMap { $0 } + LyricsFinder.mirrors.filter { $0 != good }).prefix(3) {
            guard let json = await get(host + "/v2/lyrics/get", ["title": title, "artist": artist, "duration": String(Int(duration))], seconds: 7) as? JSON else { continue }
            good = host
            let lines = LyricsFinder.parse(json)
            return lines.isEmpty ? nil : Lyrics(lines: lines, timed: true, source: "LyricsPlus")
        }
        return nil
    }

    static func parse(_ json: JSON) -> [LyricLine] {
        func ms(_ v: Any?) -> Double? { (v as? NSNumber).map { $0.doubleValue / 1000 } }
        return (json["lyrics"] as? [JSON] ?? []).compactMap { line -> LyricLine? in
            guard let start = ms(line["time"]) else { return nil }
            var marked = false
            let all = (line["syllabus"] as? [JSON] ?? []).compactMap { s -> (LyricWord, Bool)? in
                guard let text = s["text"] as? String, let at = ms(s["time"]) else { return nil }
                let back = (s["isBackground"] as? NSNumber)?.boolValue ?? false
                if back { marked = true }
                return (LyricWord(start: at, end: at + (ms(s["duration"]) ?? 0.2), text: text), back)
            }
            let (words, behind) = marked ? (all.filter { !$0.1 }.map { $0.0 }, all.filter { $0.1 }.map { $0.0 }) : split(all.map { $0.0 })
            // A line that is all backing is a line like any other.
            let main = words.isEmpty ? behind : words, back = words.isEmpty ? [] : bare(behind)
            let clean = (main.isEmpty ? line["text"] as? String ?? "" : main.map(\.text).joined()).trimmingCharacters(in: .whitespacesAndNewlines)
            return clean.isEmpty ? nil : LyricLine(id: 0, start: min(start, main.first?.start ?? start), text: clean, words: main, behind: back)
        }.sorted { $0.start < $1.start }.enumerated().map { LyricLine(id: $0, start: $1.start, text: $1.text, words: $1.words, behind: $1.behind) }
    }

    /// Words in brackets that start before the words ahead of them have ended are sung behind the line, not after it.
    static func split(_ words: [LyricWord]) -> ([LyricWord], [LyricWord]) {
        guard let from = words.firstIndex(where: { $0.text.contains("(") }), let to = words[from...].firstIndex(where: { $0.text.contains(")") }), from > 0 || to < words.count - 1 else { return (words, []) }
        let main = Array(words[..<from] + words[(to + 1)...]), behind = Array(words[from...to])
        let overlaps = behind.contains { b in main.contains { $0.start < b.end - 0.05 && b.start < $0.end - 0.05 } }
        return overlaps ? (main, behind) : (words, [])
    }

    private static func bare(_ words: [LyricWord]) -> [LyricWord] {
        words.map { LyricWord(start: $0.start, end: $0.end, text: $0.text.replacingOccurrences(of: "(", with: "").replacingOccurrences(of: ")", with: "")) }
    }

    private func lrclib(_ title: String, _ artist: String, _ duration: Double) async -> Lyrics? {
        func words(_ song: JSON?) -> Lyrics? {
            guard let text = song?["lyricsfile"] as? String else { return nil }
            let lines = Lyricsfile.parse(text)
            return lines.filter { !$0.words.isEmpty }.count * 2 > lines.count ? Lyrics(lines: lines, timed: true, source: "LRCLIB") : nil
        }
        let exact = await get("https://lrclib.net/api/get", ["track_name": title, "artist_name": artist, "duration": String(Int(duration.rounded()))], seconds: 12) as? JSON
        if let found = words(exact) { return found }
        // A live cut, a remix or a sped-up version is another length, and its times fit nothing else.
        let hits = (await get("https://lrclib.net/api/search", ["track_name": title, "artist_name": artist], seconds: 12) as? [JSON] ?? [])
            .filter { LyricsFinder.away($0, duration) <= 5 }.sorted { LyricsFinder.away($0, duration) < LyricsFinder.away($1, duration) }
        for hit in hits where LyricsFinder.away(hit, duration) <= 2 { if let found = words(hit) { return found } }
        let all = [exact].compactMap { $0 } + hits
        for song in all { if let text = song["syncedLyrics"] as? String { let lines = LyricsFinder.lrc(text); if !lines.isEmpty { return Lyrics(lines: lines, timed: true, source: "LRCLIB") } } }
        for song in all { if let text = song["plainLyrics"] as? String, !text.isEmpty {
            return Lyrics(lines: text.components(separatedBy: "\n").enumerated().map { LyricLine(id: $0, start: 0, text: $1) }, timed: false, source: "LRCLIB")
        } }
        return nil
    }

    static func lrc(_ text: String) -> [LyricLine] {
        text.components(separatedBy: "\n").compactMap { line -> (Double, String)? in
            guard let m = line.firstMatch(of: /^\[(\d+):(\d+(?:\.\d+)?)\](.*)$/) else { return nil }
            let words = m.3.trimmingCharacters(in: .whitespaces)
            return words.isEmpty ? nil : ((Double(m.1) ?? 0) * 60 + (Double(m.2) ?? 0), words)
        }.enumerated().map { LyricLine(id: $0, start: $1.0, text: $1.1) }
    }
}

/// Apple's kind of lyrics file: a paragraph to a line, a span to a word, and what is sung behind it in a span of its own.
final class Ttml: NSObject, XMLParserDelegate {
    static func parse(_ text: String) -> [LyricLine] {
        let reader = Ttml(), parser = XMLParser(data: Data(text.utf8))
        parser.delegate = reader
        parser.parse()
        return reader.lines.sorted { $0.start < $1.start }.enumerated().map { LyricLine(id: $0, start: $1.start, text: $1.text, words: $1.words, behind: $1.behind) }
    }

    private struct Span { let start: Double?, end: Double?, role: String }
    private var lines: [LyricLine] = []
    private var spans: [Span] = []
    private var start: Double?
    private var words: [LyricWord] = [], behind: [LyricWord] = []
    private var plain = ""

    /// "12.5", "12.5s", "1:02.5" or "1:01:02.5".
    static func seconds(_ text: String?) -> Double? {
        guard let text else { return nil }
        let parts = text.replacingOccurrences(of: "s", with: "").split(separator: ":").map { Double($0) }
        return parts.isEmpty || parts.contains(nil) ? nil : parts.reduce(0) { $0 * 60 + $1! }
    }

    func parser(_: XMLParser, didStartElement name: String, namespaceURI _: String?, qualifiedName _: String?, attributes a: [String: String]) {
        if name == "p" { start = Ttml.seconds(a["begin"]); words = []; behind = []; plain = ""; spans = [] }
        else if name == "span", start != nil { spans.append(Span(start: Ttml.seconds(a["begin"]), end: Ttml.seconds(a["end"]), role: a["ttm:role"] ?? "")) }
    }
    func parser(_: XMLParser, foundCharacters text: String) {
        guard start != nil, !spans.contains(where: { $0.role.hasPrefix("x-") && $0.role != "x-bg" }) else { return }
        let back = spans.contains { $0.role == "x-bg" }
        if let span = spans.last, let from = span.start, span.role != "x-bg" {
            let word = LyricWord(start: from, end: span.end ?? from + 0.2, text: text)
            // A word whose letters arrive in pieces is still one word.
            func add(_ list: inout [LyricWord]) { if let last = list.last, last.start == word.start, last.end == word.end { list[list.count - 1] = LyricWord(start: last.start, end: last.end, text: last.text + text) } else { list.append(word) } }
            if back { add(&behind) } else { add(&words) }
        } else if text.contains(where: \.isWhitespace), text.allSatisfy(\.isWhitespace) {
            func space(_ list: inout [LyricWord]) { if let last = list.last, !last.text.hasSuffix(" ") { list[list.count - 1] = LyricWord(start: last.start, end: last.end, text: last.text + " ") } }
            if back { space(&behind) } else { space(&words); plain += " " }
        } else if !back { plain += text }
    }
    func parser(_: XMLParser, didEndElement name: String, namespaceURI _: String?, qualifiedName _: String?) {
        if name == "span" { _ = spans.popLast() }
        guard name == "p", let at = start else { return }
        start = nil
        let main = words.isEmpty ? behind : words
        let back = (words.isEmpty ? [] : behind).map { LyricWord(start: $0.start, end: $0.end, text: $0.text.replacingOccurrences(of: "(", with: "").replacingOccurrences(of: ")", with: "")) }
        let text = (main.isEmpty ? plain : main.map(\.text).joined()).trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.isEmpty { lines.append(LyricLine(id: 0, start: min(at, main.first?.start ?? at), text: text, words: main, behind: back)) }
    }
}

/// LRCLIB's own format, which carries the time of every word where someone has set it. It is YAML, of which
/// this reads the part LRCLIB writes: a list of lines, each with its words, and texts bare, quoted or folded.
enum Lyricsfile {
    private struct Row { let depth: Int, item: Bool, key: String, value: String }

    static func parse(_ document: String) -> [LyricLine] {
        let rows = rows(document)
        guard let from = rows.firstIndex(where: { $0.key == "lines" && $0.depth == 0 && !$0.item }) else { return [] }
        var out: [LyricLine] = [], depth = -1
        var text = "", start: Double?, end: Double?, inWords = false
        var words: [(String, Double?, Double?)] = []
        func flush() {
            if let at = start, !text.trimmingCharacters(in: .whitespaces).isEmpty {
                let timed = words.filter { $0.1 != nil }
                // A word lasts until the next one, unless it says otherwise; the last until its line ends.
                let sung = timed.enumerated().map { i, w -> LyricWord in
                    let next = i + 1 < timed.count ? timed[i + 1].1! : max(end ?? 0, w.1! + 0.2)
                    return LyricWord(start: w.1!, end: w.2.flatMap { $0 > w.1! ? $0 : nil } ?? next, text: w.0)
                }
                out.append(LyricLine(id: 0, start: at, text: text.trimmingCharacters(in: .whitespaces), words: sung))
            }
            text = ""; start = nil; end = nil; words = []; inWords = false
        }
        for row in rows[(from + 1)...] {
            if row.depth == 0, !row.item { break }
            if row.item, depth < 0 || row.depth == depth { flush(); depth = row.depth } else if row.item, inWords { words.append(("", nil, nil)) }
            let deep = inWords && !words.isEmpty && row.depth > depth && (row.item || row.depth > depth + 2)
            let at = Double(row.value).map { $0 / 1000 }
            switch row.key {
            case "words": inWords = true
            case "text": if deep { words[words.count - 1].0 = row.value } else { text = row.value }
            case "start_ms": if let at { if deep { words[words.count - 1].1 = at } else { start = at } }
            case "end_ms": if let at { if deep { words[words.count - 1].2 = at } else { end = at } }
            default: break
            }
        }
        flush()
        return out.sorted { $0.start < $1.start }.enumerated().map { LyricLine(id: $0, start: $1.start, text: $1.text, words: $1.words) }
    }

    private static func rows(_ document: String) -> [Row] {
        let source = document.replacingOccurrences(of: "\r", with: "").components(separatedBy: "\n")
        let entry = /^( *)(- +)?([a-z_]+):(?: (.*))?$/
        var out: [Row] = [], i = 0
        while i < source.count {
            defer { i += 1 }
            guard let m = source[i].wholeMatch(of: entry) else { continue }
            let depth = m.1.count, inner = depth + (m.2?.count ?? 0)
            var value = String(m.4 ?? "").trimmingCharacters(in: .whitespaces)
            func deeper() -> String? {
                guard i + 1 < source.count else { return nil }
                let next = source[i + 1]
                return next.allSatisfy { $0 == " " } || next.prefix { $0 == " " }.count > inner ? next.trimmingCharacters(in: .whitespaces) : nil
            }
            // Bare values keep the space at their end only when quoted, which is why LRCLIB quotes those.
            if let quote = value.first, quote == "'" || quote == "\"" {
                value = String(m.4 ?? "")
                while !closed(value, quote), i + 1 < source.count { i += 1; value += " " + source[i].trimmingCharacters(in: .whitespaces) }
                value = unquote(value, quote)
            } else if value.hasPrefix(">") || value.hasPrefix("|") {
                var parts: [String] = []
                while let next = deeper() { parts.append(next); i += 1 }
                value = parts.joined(separator: " ").trimmingCharacters(in: .whitespaces)
            } else {
                while !value.isEmpty, let next = deeper(), !next.isEmpty, source[i + 1].wholeMatch(of: entry) == nil { value += " " + next; i += 1 }
            }
            out.append(Row(depth: depth, item: m.2 != nil, key: String(m.3), value: value))
        }
        return out
    }

    private static func closed(_ value: String, _ quote: Character) -> Bool {
        let c = Array(value)
        var i = 1
        while i < c.count {
            if quote == "\"", c[i] == "\\" { i += 2; continue }
            if c[i] == quote { if quote == "'", i + 1 < c.count, c[i + 1] == "'" { i += 2; continue }; return true }
            i += 1
        }
        return false
    }

    private static func unquote(_ value: String, _ quote: Character) -> String {
        let c = Array(value)
        var out = "", i = 1
        while i < c.count {
            if c[i] == quote { if quote == "'", i + 1 < c.count, c[i + 1] == "'" { out.append("'"); i += 2; continue }; break }
            if quote == "\"", c[i] == "\\", i + 1 < c.count {
                let e = c[i + 1]
                if e == "n" || e == "t" { out.append(" ") } else if e == "x" || e == "u" {
                    let n = e == "x" ? 2 : 4
                    if i + 2 + n <= c.count, let code = UInt32(String(c[(i + 2)..<(i + 2 + n)]), radix: 16), let scalar = Unicode.Scalar(code) { out.unicodeScalars.append(scalar) }
                    i += n
                } else { out.append(e) }
                i += 2; continue
            }
            out.append(c[i]); i += 1
        }
        return out
    }
}
