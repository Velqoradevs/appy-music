package com.music.bitchord.data.lyrics

/**
 * LRCLIB's own format, which carries the time of every word where someone has set it. It is YAML, of
 * which this reads the part LRCLIB writes: a list of lines, each with its words, and texts that may be
 * bare, quoted, or folded over several rows.
 */
object Lyricsfile {
    private class Row(val depth: Int, val item: Boolean, val key: String, val value: String)

    fun parse(document: String): List<LyricLine> {
        val rows = rows(document)
        val from = rows.indexOfFirst { it.key == "lines" && it.depth == 0 && !it.item }
        if (from < 0) return emptyList()
        val lines = ArrayList<LyricLine>()
        var text = ""; var start = -1L; var end = -1L
        val words = ArrayList<Triple<String, Long, Long>>()
        var inWords = false
        var depth = -1
        fun flush() {
            if (start >= 0 && text.isNotBlank()) {
                val timed = words.filter { it.second >= 0 }
                // A word lasts until the next one, unless it says otherwise; the last until its line ends.
                val runs = timed.mapIndexed { i, (raw, at, until) -> TimedRun(at, if (until > at) until else timed.getOrNull(i + 1)?.second ?: maxOf(end, at + 200), raw) }
                lines += LyricLine(start, text.trim(), words = if (runs.isEmpty()) emptyList() else wordsFromRuns(runs, spacingIsExplicit = true), sungUntilMs = end.takeIf { it > start })
            }
            text = ""; start = -1; end = -1; words.clear(); inWords = false
        }
        for (row in rows.drop(from + 1)) {
            if (row.depth == 0 && !row.item) break
            if (row.item && (depth < 0 || row.depth == depth)) { flush(); depth = row.depth }
            else if (row.item && inWords) words += Triple("", -1L, -1L)
            val deep = row.depth > depth && inWords && (row.item || row.depth > depth + 2)
            when (row.key) {
                "words" -> inWords = true
                "text" -> if (deep) words[words.lastIndex] = words.last().copy(first = row.value) else text = row.value
                "start_ms" -> row.value.toLongOrNull()?.let { if (deep) words[words.lastIndex] = words.last().copy(second = it) else start = it }
                "end_ms" -> row.value.toLongOrNull()?.let { if (deep) words[words.lastIndex] = words.last().copy(third = it) else end = it }
            }
        }
        flush()
        return lines.sortedBy { it.timeMs }
    }

    private val Entry = Regex("^( *)(- +)?([a-z_]+):(?: (.*))?$")

    private fun rows(document: String): List<Row> {
        val source = document.lines()
        val out = ArrayList<Row>()
        var i = 0
        while (i < source.size) {
            val m = Entry.find(source[i++]) ?: continue
            val depth = m.groupValues[1].length
            val item = m.groupValues[2].isNotEmpty()
            val inner = depth + m.groupValues[2].length
            var value = m.groupValues[4].trimStart()
            val quote = value.firstOrNull()?.takeIf { it == '\'' || it == '"' }
            fun more() = source.getOrNull(i)?.takeIf { it.isBlank() || it.length - it.trimStart().length > inner }
            if (quote != null) {
                while (!closed(value, quote)) value = value.trimEnd() + " " + (source.getOrNull(i++) ?: break).trim()
                value = unquote(value, quote)
            } else if (value.startsWith(">") || value.startsWith("|")) {
                val parts = ArrayList<String>()
                while (true) { parts += (more() ?: break).trim(); i++ }
                value = parts.joinToString(" ").trim()
            } else {
                value = value.trimEnd()
                // A bare text may run on in the next row, set deeper than its key.
                while (value.isNotEmpty()) { val next = more()?.takeIf { it.isNotBlank() && Entry.find(it) == null } ?: break; value += " " + next.trim(); i++ }
            }
            out += Row(depth, item, m.groupValues[3], value)
        }
        return out
    }

    private fun closed(value: String, quote: Char): Boolean {
        var i = 1
        while (i < value.length) {
            if (quote == '"' && value[i] == '\\') { i += 2; continue }
            if (value[i] == quote) { if (quote == '\'' && value.getOrNull(i + 1) == '\'') { i += 2; continue }; return true }
            i++
        }
        return false
    }

    private fun unquote(value: String, quote: Char): String {
        val out = StringBuilder()
        var i = 1
        while (i < value.length) {
            val c = value[i]
            if (quote == '\'' && c == '\'') { if (value.getOrNull(i + 1) != '\'') break; out.append('\''); i += 2; continue }
            if (quote == '"' && c == '"') break
            if (quote == '"' && c == '\\' && i + 1 < value.length) {
                when (val e = value[i + 1]) {
                    'n' -> out.append(' '); 't' -> out.append(' ')
                    'x', 'u' -> { val n = if (e == 'x') 2 else 4; value.drop(i + 2).take(n).toIntOrNull(16)?.let { out.append(it.toChar()) }; i += n }
                    else -> out.append(e)
                }
                i += 2; continue
            }
            out.append(c); i++
        }
        return out.toString()
    }
}
