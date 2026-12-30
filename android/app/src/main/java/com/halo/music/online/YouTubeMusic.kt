package com.halo.music.online

import android.content.Context
import android.util.Log
import com.halo.music.HaloApp
import com.halo.music.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Downloads are set to wait for Wi-Fi, and there is none. */
class NeedsWifi : IOException("Downloads are set to Wi-Fi only")

/**
 * YouTube Music through NewPipeExtractor, the library BitChord uses. A song is saved to the
 * phone before it plays, so Automix can measure it like any other file.
 */
class YouTubeMusic(private val context: Context) {
    private val cache = File(context.cacheDir, "yt").apply { mkdirs() }
    private val kept = File(context.filesDir, "yt").apply { mkdirs() }
    private val locks = ConcurrentHashMap<String, Mutex>()
    /** The bitrate each saved song came in, in kbps. */
    private val rates by lazy { context.getSharedPreferences("yt-rates", Context.MODE_PRIVATE) }

    private val started by lazy { NewPipe.init(Http, Localization("en", "US"), ContentCountry("US")) }

    /** A method this version of Android lacks comes as an Error, which nothing above expects and which would close the app. */
    private inline fun <T> reading(block: () -> T): T = try { started; block() } catch (e: LinkageError) { throw IOException("YouTube cannot be read on this phone: ${e.message}", e) }

    suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) { reading {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
        extractor.fetchPage()
        songs(extractor.initialPage.items)
    } }

    private fun songs(items: List<InfoItem>): List<Song> = items.filterIsInstance<StreamInfoItem>()
        .filter { it.duration in 30..1_200 }
        .map { item ->
            val id = item.url.substringAfter("v=").substringBefore('&')
            val thumb = item.thumbnails.maxByOrNull { it.height }?.url
            online(id, item.name, item.uploaderName.orEmpty().removeSuffix(" - Topic"), item.duration * 1000, thumb)
        }.distinctBy { it.id }

    /** A public playlist from its link, a page at a time. */
    suspend fun playlist(url: String): LinkedList = withContext(Dispatchers.IO) { reading {
        val info = try { PlaylistInfo.getInfo(ServiceList.YouTube, url) } catch (e: Exception) { throw IOException("That playlist is private, or the link is wrong", e) }
        val items = ArrayList<InfoItem>(info.relatedItems)
        var next = info.nextPage
        while (next != null && items.size < 5_000) {
            val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, next)
            if (more.items.isEmpty()) break
            items += more.items
            next = more.nextPage
        }
        LinkedList("YouTube", info.name.removePrefix("Album - "), songs(items).map { LinkedTrack(it.title, it.artist, it.durationMs, it) }, cutShort = next != null)
    } }

    /** A song that lives on YouTube. The same video always gets the same id. */
    fun online(id: String, title: String, artist: String, durationMs: Long, thumb: String?): Song {
        val key = Sources.songId(id)
        return Song(key, title, artist.ifEmpty { "YouTube Music" }, "YouTube Music", key, durationMs, 0, 0, 0, "", id, thumb)
    }

    fun file(song: Song): File = Sources.fileName(song.remoteId!!).let { name -> File(kept, name).takeIf { it.exists() } ?: File(cache, name) }
    fun isReady(song: Song) = song.remoteId == null || file(song).exists()
    fun isKept(song: Song) = song.remoteId != null && File(kept, Sources.fileName(song.remoteId)).exists()

    suspend fun categories(query: String, videos: Boolean): Pair<List<Song>, List<Pair<String,String>>> = withContext(Dispatchers.IO) { reading {
        val kind = if (videos) YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS else YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(kind), "")
        extractor.fetchPage()
        val items = extractor.initialPage.items
        songs(items) to items.filterIsInstance<org.schabi.newpipe.extractor.playlist.PlaylistInfoItem>().map { it.name to it.url }.distinctBy { it.second }
    } }

    suspend fun similar(song: Song, history: List<Song>): List<Song> = withContext(Dispatchers.IO) {
        started
        val seed = song.remoteId?.takeUnless(Sources::isSource)
        val artist = async { runCatching { search(song.artist) }.getOrDefault(emptyList()) }
        val app = HaloApp.get()
        val only = app.store.data.value.settings.musicOnly
        val current = history.lastOrNull()?.remoteId?.takeUnless(Sources::isSource) ?: seed
        val near = current?.let { id -> runCatching { app.google.stationTracks(id, only) }.getOrNull() }.orEmpty()
        val charts = app.newFeed.state.value.shelves.filter { it.title.contains("trending", true) || it.title.contains("top songs", true) }
            .flatMap { it.items }.mapNotNull { it.song }
        val same = artist.await()
        val hits = charts.map { it.recording() }.toSet()
        val popular = (near + same).filter { it.recording() in hits }
        station(song, history, same, near, popular)
    }

    suspend fun keep(song: Song) {
        val settings = HaloApp.get().store.data.value.settings
        if (settings.downloadOnWifiOnly && metered()) throw NeedsWifi()
        val id = Sources.fileName(song.remoteId!!)
        withContext(Dispatchers.IO) {
            locks.getOrPut(id) { Mutex() }.withLock {
                started
                val to = File(kept, id)
                if (to.exists()) return@withLock
                val streamed = File(cache, id)
                // A song streamed at a lower quality than downloads ask for is fetched again.
                if (streamed.exists() && enough(rates.getInt(id, 160), settings.downloadQuality)) {
                    val part = File(kept, "$id.part")
                    streamed.copyTo(part, overwrite = true)
                    part.renameTo(to)
                } else save(song, settings.downloadQuality, to)
            }
        }
    }

    fun forget(song: Song) { File(kept, Sources.fileName(song.remoteId!!)).delete() }

    /** Saves [song]'s audio, once however many callers ask. */
    suspend fun fetch(song: Song): Unit = withContext(Dispatchers.IO) {
        val id = Sources.fileName(song.remoteId ?: return@withContext)
        locks.getOrPut(id) { Mutex() }.withLock {
            started
            // Played again, so it is not the next to be dropped.
            if (isReady(song)) { file(song).setLastModified(System.currentTimeMillis()); return@withLock }
            val settings = HaloApp.get().store.data.value.settings
            save(song, if (metered()) settings.mobileQuality else settings.wifiQuality, File(cache, id))
            trim()
        }
    }

    /** Downloads [song] at [quality] into [to], which appears only when it is whole. */
    private suspend fun save(song: Song, quality: Int, to: File) {
        val id = song.remoteId!!
        val app = HaloApp.get()
        val sources = app.sources
        if (Sources.isSource(id)) {
            if (sources.knows(id)) return note(song, to.name, sources.download(id, quality, to))
            // Kept from a source that is no longer there: the same song is looked for on YouTube Music.
            val same = if (!app.store.data.value.settings.online) null else PlaylistLink.match(listOf(LinkedTrack(song.title, song.artist, song.durationMs)), ::search) { _, _, _ -> }.first().song?.remoteId?.takeUnless(Sources::isSource)
            return save(song.copy(remoteId = same ?: throw IOException("Its source has been removed")), quality, to)
        }
        if (quality != 0) for (better in sources.matches(song).take(3)) {
            try {
                return note(song, to.name, sources.download(better.remoteId!!, 3, to, losslessOnly = true))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w("YouTubeMusic", "No lossless source for ${song.title}")
            }
        }
        val part = File(to.path + ".part")
        try {
            val signedIn = app.google.session.value != null
            var byOwn = false
            val own = AudioRoute(if (signedIn) 1 else 2, refused = { decoder.stale(); if (signedIn) ownRefused() }) { byOwn = true; ask(id, quality) }
            val open = AudioRoute(TRIES) { byOwn = false; extractAudio(id, quality) }
            // Without a sign-in YouTube Music gives out addresses and then refuses nearly all of them, so there it is asked last.
            val ownFirst = signedIn && android.os.SystemClock.elapsedRealtime() >= ownRestsUntil
            var last: AudioAddress? = null
            val stream = fetchAudio(if (ownFirst) listOf(own, open) else listOf(open, own)) { address ->
                val goOn = address.continues(last)
                last = address
                download(address, part, goOn)
                if (byOwn) ownFailures = 0
            }
            if (!part.renameTo(to)) throw IOException("Could not save $id")
            rates.edit().putInt(to.name, stream.kbps).apply()
        } finally {
            if (part.exists()) part.delete()
        }
    }

    /** As YouTube Music's own page would ask, with the listener's sign-in where there is one: some networks are turned away without it. */
    private suspend fun ask(id: String, quality: Int): AudioAddress? {
        val found = try { playerAudio(HaloApp.get().google.player(id, decoder.timestamp()), id, ceiling(quality)) } catch (_: SessionExpired) { null } ?: return null
        val cipher = found.cipher ?: return found
        val url = decoder.address(cipher)
        if (!isAudioHost(url)) throw IOException("Unexpected address")
        return found.copy(url = url, cipher = null)
    }

    @Volatile private var ownFailures = 0
    @Volatile private var ownRestsUntil = 0L

    /** The account's own addresses were refused three times running: the other way goes first for a while, so no song waits for that. */
    private fun ownRefused() {
        if (++ownFailures < 3) return
        ownFailures = 0
        ownRestsUntil = android.os.SystemClock.elapsedRealtime() + 10 * 60_000
        Log.w("YouTubeMusic", "The account's addresses are being refused")
    }

    private val decoder by lazy {
        PlayerDecoder(context) { url -> Http.execute(Request.newBuilder().get(url).build()).let { if (it.responseCode() == 200) it.responseBody() else throw IOException("HTTP ${it.responseCode()}") } }
    }

    /** One at a time: each runs YouTube's player code, and several at once take many times as long as one after another. */
    private val extracting = Mutex()

    private suspend fun extractAudio(id: String, quality: Int): AudioAddress = extracting.withLock { reading {
        val page = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
        page.fetchPage()
        val streams = page.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        val stream = withinRate(streams, ceiling(quality)) { it.averageBitrate }
            ?: throw IOException("No audio stream for $id")
        AudioAddress(stream.content, stream.averageBitrate, stream.itagItem?.contentLength?.takeIf { it > 0 }, itag = stream.itag.coerceAtLeast(0))
    } }

    private fun note(song: Song, name: String, got: Delivered) {
        val lossless = got.format in setOf("FLAC", "WAV", "AIFF", "ALAC")
        rates.edit().putInt(name, if (lossless) 1_411 else got.kbps).apply()
        Log.i("YouTubeMusic", "${song.title}: ${got.format} ${if (got.kbps > 0) "${got.kbps} kbps " else ""}from a source")
    }

    /** In ranges: YouTube slows a request for the whole file to about playing speed. */
    private suspend fun download(stream: AudioAddress, to: File, goOn: Boolean = false) {
        var at = if (goOn) to.length() else 0L
        java.io.FileOutputStream(to, goOn).use { out ->
            var total = stream.bytes
            while (total == null || at < total) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val connection = URL(stream.url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 20_000
                    connection.setRequestProperty("User-Agent", USER_AGENT)
                    connection.setRequestProperty("Range", "bytes=$at-${at + CHUNK - 1}")
                    val code = connection.responseCode
                    if (code == 416 && at > 0 && total == null) break
                    if (code != 200 && code != 206) throw IOException("HTTP $code")
                    if (code == 200 && at > 0) throw IOException("Server ignored audio range")
                    val range = connection.getHeaderField("Content-Range")
                    val offset = range?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull()
                    if (offset != null && offset != at) throw IOException("Unexpected audio range")
                    total = total ?: range?.substringAfter('/')?.toLongOrNull()
                    val got = connection.inputStream.use { it.copyTo(out) }
                    if (got == 0L) throw IOException("Empty audio response")
                    at += got
                    if (code == 200) break
                } finally {
                    connection.disconnect()
                }
            }
            if (at == 0L || total != null && at != total) throw IOException("Incomplete audio")
        }
    }

    /** On mobile data, or a Wi-Fi network that is counted like it. */
    fun metered(): Boolean = context.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered

    /** Whether there is a way out to the internet at all. */
    fun connected(): Boolean = context.getSystemService(android.net.ConnectivityManager::class.java).let { net ->
        net.getNetworkCapabilities(net.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun keptBytes(): Long = kept.listFiles().orEmpty().sumOf { it.length() }

    fun cachedBytes(): Long = cache.listFiles().orEmpty().sumOf { it.length() }

    /** Drops streamed songs, except downloads and what is in the queue. */
    fun clearCache(queue: List<Song>) {
        val busy = queue.mapNotNullTo(HashSet()) { it.remoteId?.let(Sources::fileName) }
        cache.listFiles().orEmpty().filter { it.name.removeSuffix(".part") !in busy }.forEach { it.delete() }
    }

    private fun trim() {
        val limit = HaloApp.get().store.data.value.settings.cacheMb.toLong() shl 20
        val files = cache.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var size = 0L
        files.forEach { size += it.length(); if (size > limit) it.delete() }
    }

    private object Http : Downloader() {
        override fun execute(request: Request): Response {
            val connection = URL(request.url()).openConnection() as HttpURLConnection
            connection.requestMethod = request.httpMethod()
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", USER_AGENT)
            request.headers().forEach { (name, values) ->
                connection.setRequestProperty(name, values.joinToString(if (name.equals("Cookie", true)) "; " else ", "))
            }
            request.dataToSend()?.let { data ->
                connection.doOutput = true
                connection.outputStream.use { it.write(data) }
            }
            val code = connection.responseCode
            val body = (if (code >= 400) connection.errorStream else connection.inputStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            return Response(code, connection.responseMessage, connection.headerFields.filterKeys { it != null }, body, connection.url.toString())
        }
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
        private const val CHUNK = 1L shl 20
        /** About one open address in four is refused, so four in a row fail for less than one song in a hundred. */
        private const val TRIES = 4

        internal fun ceiling(quality: Int) = when (quality) { 0 -> 80; 2 -> 140; else -> 170 }

        /** Whether a song at [rate] kbps is as good as [quality] would fetch. 100 and 150 sit between YouTube's own steps. */
        internal fun enough(rate: Int, quality: Int) = rate >= when (quality) { 0 -> 0; 2 -> 100; 3 -> 600; else -> 150 }

        /** The best of [all] that is within [ceiling] kbps, or the lightest there is when none are. */
        internal fun <T> withinRate(all: List<T>, ceiling: Int, rate: (T) -> Int): T? =
            all.filter { rate(it) <= ceiling }.maxByOrNull(rate) ?: all.minByOrNull(rate)
    }
}
