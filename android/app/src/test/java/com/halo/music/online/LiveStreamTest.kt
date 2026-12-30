package com.halo.music.online

import java.net.HttpURLConnection
import java.net.URL
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.downloader.*
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** Whether real songs arrive whole, signed out, from YouTube as it is today. Runs only when asked: LIVE_LINKS=1. */
class LiveStreamTest {
    private object Net : Downloader() {
        override fun execute(request: Request): Response {
            val c = URL(request.url()).openConnection() as HttpURLConnection
            c.requestMethod = request.httpMethod(); c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("User-Agent", YouTubeMusic.USER_AGENT)
            request.headers().forEach { (n, v) -> c.setRequestProperty(n, v.joinToString(", ")) }
            request.dataToSend()?.let { d -> c.doOutput = true; c.outputStream.use { it.write(d) } }
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            return Response(code, c.responseMessage, c.headerFields.filterKeys { it != null }, body, c.url.toString())
        }
    }
    @Test fun wholeSongsArrive() = runBlocking {
        if (System.getenv("LIVE_LINKS") != "1") return@runBlocking
        NewPipe.init(Net)
        val ids = "4NRXx6U8ABQ J7p4bzqLvCw kTJczUoc26U JGwWNGJdvx8 fHI8X4OXluQ dQw4w9WgXcQ".split(" ")
        val got = ids.map { id ->
            var asked = 0
            var at = 0L
            var last: AudioAddress? = null
            val whole = runCatching {
                fetchAudio(listOf(AudioRoute(4) {
                    asked++
                    val page = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id").apply { fetchPage() }
                    val s = page.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.maxBy { it.averageBitrate }
                    AudioAddress(s.content, s.averageBitrate, s.itagItem!!.contentLength, itag = s.itag)
                })) { address ->
                    if (!address.continues(last)) at = 0
                    last = address
                    while (at < address.bytes!!) {
                        val c = URL(address.url).openConnection() as HttpURLConnection
                        c.setRequestProperty("Range", "bytes=$at-${minOf(at + 1048576, address.bytes) - 1}")
                        if (c.responseCode != 206) throw IOException("HTTP ${c.responseCode}")
                        at += c.inputStream.use { it.readBytes().size }
                    }
                }
                at == last!!.bytes
            }.getOrDefault(false)
            println("LIVE $id whole=$whole asked=$asked bytes=$at")
            whole
        }
        assertTrue(got.all { it })
    }
}
