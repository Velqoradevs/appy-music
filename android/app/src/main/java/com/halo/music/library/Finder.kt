package com.halo.music.library

import java.text.Normalizer

private val Marks = Regex("""[\u0300-\u036f]+""")
private val Dollar = Regex("""\$(?=\p{L})|(?<=\p{L})\$""")
private val Gaps = Regex("""[^\p{L}\p{M}\p{N}]+""")

/** Text as it is compared: no capitals, accents or punctuation, and KR$NA as it is said. */
internal fun plain(text: String) = Gaps.replace(Marks.replace(Normalizer.normalize(text.lowercase().replace(Dollar, "s"), Normalizer.Form.NFD), ""), " ").trim()

/** Whether [a] becomes [b] by no more than [most] letters changed, added, dropped or swapped with the next. */
internal fun near(a: String, b: String, most: Int): Boolean {
    if (kotlin.math.abs(a.length - b.length) > most) return false
    var before = IntArray(0)
    var above = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        for (j in 1..b.length) {
            row[j] = minOf(above[j] + 1, row[j - 1] + 1, above[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
        }
        if (row.min() > most) return false
        before = above
        above = row
    }
    return above[b.length] <= most
}

/** How well [word] is found in [words]: 3 whole, 2 the start of one, 1 inside one or misspelt, 0 not. */
private fun fit(word: String, words: List<String>): Int {
    var best = 0
    for (w in words) {
        val now = when {
            w == word -> 3
            w.startsWith(word) -> 2
            word.length >= 3 && word in w -> 1
            word.length >= 4 && near(word, w, if (word.length >= 8) 2 else 1) -> 1
            else -> 0
        }
        if (now > best) best = now
    }
    return best
}

/**
 * How well something matches a [query] already made [plain]. [fields] go from the most telling to the least, each with
 * its weight. Every word of the query has to be found somewhere, in any order. 0 is not a match.
 */
internal fun score(query: String, vararg fields: Pair<String, Int>): Int {
    val asked = query.split(' ').filter { it.isNotEmpty() }
    if (asked.isEmpty()) return 0
    val texts = fields.map { (text, weight) -> Triple(plain(text), weight, Unit) }
    val split = texts.map { it.first.split(' ') }
    var sum = 0
    for (word in asked) {
        val best = split.indices.maxOf { fit(word, split[it]) * texts[it].second }
        if (best == 0) return 0
        sum += best
    }
    val lead = texts.first().first
    return sum + when { lead == query -> 60; lead.startsWith(query) -> 25; query in lead -> 10; else -> 0 }
}
