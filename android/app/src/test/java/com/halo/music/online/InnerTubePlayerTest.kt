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

    @Test fun refreshesExpiredAddressBeforeFallingBack() = runBlocking {
        val fresh = audio.copy(url = "https://audio.googlevideo.com/two")
        val addresses = listOf(audio, fresh).iterator()
        val result = fetchAudio({ addresses.next() }, { error("Unexpected extraction") }) {
            if (it == audio) throw IOException("HTTP 403")
        }
        assertEquals(fresh, result)
    }

    @Test fun usesExtractorForUnsupportedFormats() = runBlocking {
        assertEquals(audio, fetchAudio({ null }, { audio }) {})
    }

    /** What YouTube Music really answers a signed-out phone, for any song. */
    @Test fun unplayableReplyIsLeftToTheExtractor() = runBlocking {
        val reply = Json.parseToJsonElement("""{"playabilityStatus":{"status":"UNPLAYABLE","reason":"The page needs to be reloaded."}}""").jsonObject
        assertEquals(audio, fetchAudio({ playerAudio(reply, id, 170) }, { audio }) {})
    }

    @Test fun failedRequestIsLeftToTheExtractor() = runBlocking {
        var asked = 0
        assertEquals(audio, fetchAudio({ asked++; throw IOException("YouTube Music answered 400") }, { audio }) {})
        assertEquals(1, asked)
    }

    @Test fun respectsRefusalAndRateLimit() = runBlocking {
        val denial = Json.parseToJsonElement("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""").jsonObject
        assertFailsWith<PlaybackDenied> {
            fetchAudio({ playerAudio(denial, id, 170) }, { error("Unexpected extraction") }) {}
        }
        var requests = 0
        assertFailsWith<IOException> {
            fetchAudio({ requests++; audio }, { error("Unexpected extraction") }) { throw IOException("HTTP 429") }
        }
        assertEquals(1, requests)
    }
}
