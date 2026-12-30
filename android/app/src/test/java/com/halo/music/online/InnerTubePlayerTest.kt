package com.halo.music.online

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InnerTubePlayerTest {
    private val id = "sample00001"
    private val audio = AudioAddress("https://audio.googlevideo.com/one", 128)
    private fun reply(formats: String) = Json.parseToJsonElement("""
        {"playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"$id"},
         "streamingData":{"adaptiveFormats":[$formats]}}
    """).jsonObject

    @Test fun picksAudioOnlyWithinQualityLimit() {
        val response = reply("""
            {"mimeType":"video/mp4","bitrate":139000,"url":"https://video.googlevideo.com/a"},
            {"mimeType":"audio/webm","bitrate":160000,"url":"https://audio.googlevideo.com/b"},
            {"mimeType":"audio/mp4; codecs=mp4a","averageBitrate":128000,"contentLength":"200","url":"${audio.url}"}
        """)
        assertEquals(audio.copy(bytes = 200), playerAudio(response, id, 140))
        assertEquals(160, playerAudio(response, id, 170)?.kbps)
        assertNull(playerAudio(response, "different01", 170))
    }

    @Test fun ignoresUnsupportedAndUnsafeAddresses() {
        val response = reply("""
            {"mimeType":"audio/mp4","bitrate":128000,"signatureCipher":"encoded"},
            {"mimeType":"audio/mp4","bitrate":128000,"signatureCipher":"s=abc&sp=sig&url=https%3A%2F%2Fgooglevideo.com.invalid%2Fa"},
            {"mimeType":"audio/webm","bitrate":100000,"url":"https://googlevideo.com.invalid/a"},
            {"mimeType":"audio/webm","bitrate":100000,"url":"http://audio.googlevideo.com/b"}
        """)
        assertNull(playerAudio(response, id, 170))
    }

    @Test fun keepsTheCipherOfAnAddressThatHasOne() {
        val cipher = "s=abc&sp=sig&url=https%3A%2F%2Faudio.googlevideo.com%2Fvideoplayback%3Fid%3D1"
        val found = playerAudio(reply("""{"mimeType":"audio/mp4","averageBitrate":128000,"signatureCipher":"$cipher"}"""), id, 170)
        assertEquals(AudioAddress("https://audio.googlevideo.com/videoplayback?id=1", 128, null, cipher), found)
    }

    @Test fun findsThePlayersName() {
        assertEquals("4c4e7363", PlayerDecoder.nameIn("""scriptUrl = 'https:\/\/www.youtube.com\/s\/player\/4c4e7363\/www-widgetapi.vflset\/www-widgetapi.js'"""))
        assertNull(PlayerDecoder.nameIn("nothing here"))
    }

    private fun routes(vararg asks: suspend () -> AudioAddress?) = asks.map { AudioRoute(4, ask = it) }

    @Test fun asksAgainWhenAnAddressIsRefused() = runBlocking {
        val given = (1..4).map { audio.copy(url = "https://audio.googlevideo.com/$it") }.iterator()
        val got = fetchAudio(routes({ given.next() }, { error("Not needed") })) { if (!it.url.endsWith("/4")) throw IOException("HTTP 403") }
        assertEquals("https://audio.googlevideo.com/4", got.url)
    }

    @Test fun goesOnToTheNextRoute() = runBlocking {
        val other = audio.copy(url = "https://audio.googlevideo.com/other")
        assertEquals(other, fetchAudio(routes({ audio }, { other })) { if (it == audio) throw IOException("HTTP 403") })
        assertEquals(audio, fetchAudio(routes({ null }, { audio })) {})
        // What the extractor throws is not an IOException.
        assertEquals(audio, fetchAudio(routes({ throw IllegalStateException("page not read") }, { audio })) {})
    }

    /** What YouTube Music may answer a signed-out phone, for any song. */
    @Test fun unplayableReplyIsLeftToTheNextRoute() = runBlocking {
        val reply = Json.parseToJsonElement("""{"playabilityStatus":{"status":"UNPLAYABLE","reason":"The page needs to be reloaded."}}""").jsonObject
        assertEquals(audio, fetchAudio(routes({ playerAudio(reply, id, 170) }, { audio })) {})
    }

    @Test fun aRefusalIsNotAskedAgainAndIsWhatTheListenerHears() = runBlocking {
        val denial = Json.parseToJsonElement("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""").jsonObject
        var asked = 0
        assertFailsWith<PlaybackDenied> { fetchAudio(routes({ asked++; playerAudio(denial, id, 170) }, { audio })) { throw IOException("HTTP 403") } }
        assertEquals(1, asked)
    }

    @Test fun stopsAtARateLimit() = runBlocking {
        var asked = 0
        assertFailsWith<IOException> { fetchAudio(routes({ asked++; audio }, { error("Not asked") })) { throw IOException("HTTP 429") } }
        assertEquals(1, asked)
    }

    @Test fun continuesOnlyTheSameRecording() {
        val one = audio.copy(bytes = 500, itag = 251)
        assertEquals(true, one.copy(url = "https://audio.googlevideo.com/two").continues(one))
        assertEquals(false, one.copy(bytes = 501).continues(one))
        assertEquals(false, one.copy(itag = 140).continues(one))
        assertEquals(false, audio.continues(audio))
    }

    /** Android 12 and older have no Collectors.toUnmodifiableList(): the build takes it out of the extractor. */
    @Test fun extractorRunsOnOlderAndroids() {
        val file = "org/schabi/newpipe/extractor/services/youtube/YoutubeParsingHelper.class"
        val text = String(javaClass.classLoader!!.getResourceAsStream(file)!!.readBytes(), Charsets.ISO_8859_1)
        assertEquals(false, "toUnmodifiableList" in text)
    }
}
