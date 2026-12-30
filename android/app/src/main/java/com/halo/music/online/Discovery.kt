package com.halo.music.online

import com.halo.music.library.Song
import kotlinx.coroutines.*

private val tags = Regex("""(?i)[\[(]?[ ]*(?:official (?:music )?(?:video|audio)|lyric(?:s| video)|audio only|visualizer| - topic)[ ]*[\])]?""")
private val punctuation = Regex("""[^\p{L}\p{M}\p{N}]+""")
fun musicKey(text: String) = punctuation.replace(tags.replace(text.lowercase(), ""), " ").trim()
fun recording(title: String, artist: String): String {
    val lead = musicKey(artist.substringBefore(",").substringBefore(" & ").substringBefore(" feat."))
    return musicKey(title).removePrefix("$lead ") + "|" + lead
}
fun Song.recording() = recording(title, artist)
fun LinkedTrack.recording() = recording(title, artist)

/** What the listener's own sources and the other catalogue have for [query], beside YouTube Music's answer. Neither can fail the search. */
suspend fun YouTubeMusic.beside(query: String, jio: Boolean, sources: Sources): Pair<List<Song>, List<LinkedTrack>> = supervisorScope {
    val extra = async { if (jio) JioSaavn.search(query) else emptyList() }
    val own = async { sources.search(query) }
    suspend fun <T> List<T>.orNone(job: Deferred<List<T>>) = try { job.await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); this } catch (_: Exception) { this }
    emptyList<Song>().orNone(own) to emptyList<LinkedTrack>().orNone(extra)
}

suspend fun YouTubeMusic.combined(query: String, jio: Boolean, sources: Sources): Pair<List<Song>,List<LinkedTrack>> = supervisorScope {
    val extra = async { if (jio) runCatching { JioSaavn.search(query) }.getOrDefault(emptyList()) else emptyList() }
    val own = async {
        try {
            sources.search(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }
    val primary = runCatching { search(query) }.onFailure { if (it is CancellationException) throw it }
    val songs = (primary.getOrDefault(emptyList()) + own.await()).distinctBy { it.recording() }
    val seen = songs.mapTo(hashSetOf()) { it.recording() }
    val other = extra.await().filter { seen.add(it.recording()) }
    if (other.isEmpty() && songs.isEmpty()) primary.getOrThrow()
    songs to other
}

private val unrelated = Regex("""(?i)\b(reaction|tutorial|interview|podcast|compilation|playlist|hour|full album|shorts|karaoke)\b""")
fun station(seed: Song, history: List<Song>, same: List<Song>, near: List<Song>, charts: List<Song>): List<Song> {
    val seen = history.mapTo(hashSetOf()) { it.recording() }
    val ids = history.mapTo(hashSetOf()) { it.id }
    val artist = seed.recording().substringAfterLast('|')
    val familiar = same.filter { artist.isNotBlank() && it.recording().substringAfterLast('|') == artist }
    val relatedArtists = (familiar + near).map { it.recording().substringAfterLast('|') }.filter { it.isNotBlank() }.toSet()
    val hot = charts.filter { it.recording().substringAfterLast('|') in relatedArtists }
    val ranked = buildList {
        for (i in 0 until maxOf(familiar.size, near.size)) {
            familiar.getOrNull(i)?.let { add(it) }
            near.getOrNull(i)?.let { add(it) }

        }
    }
    val eligible = ranked.filter { it.id !in ids && it.recording() !in seen && !unrelated.containsMatchIn(it.title) }
    return (eligible.take(2) + hot.take(1) + eligible.drop(2)).filter { it.durationMs in 60_000..600_000 && !unrelated.containsMatchIn(it.title) &&
        ids.add(it.id) && seen.add(it.recording()) }.take(8)
}
