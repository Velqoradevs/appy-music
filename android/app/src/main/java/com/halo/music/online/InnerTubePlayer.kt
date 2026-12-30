package com.halo.music.online

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.URI

/** Where a song's sound is. With a [cipher], [url] is not usable until that has been read. */
internal data class AudioAddress(val url: String, val kbps: Int, val bytes: Long? = null, val cipher: String? = null, val itag: Int = 0) {
    /** The same recording in the same format, so what has arrived of one is the start of the other. */
    fun continues(other: AudioAddress?) = other != null && itag > 0 && itag == other.itag && bytes != null && bytes == other.bytes
}

internal class PlaybackDenied(message: String) : IOException(message)

/** The listener's sign-in has run out. Songs still play without it. */
internal class SessionExpired : IOException("YouTube Music asked you to sign in again")

private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull

/** Only accept YouTube's own audio addresses, and only for this track. */
internal fun playerAudio(reply: JsonObject, id: String, ceiling: Int): AudioAddress? {
    val status = (reply["playabilityStatus"] as? JsonObject)?.text("status") ?: return null
    if (status == "LOGIN_REQUIRED") throw PlaybackDenied("YouTube requires sign in")
    // An out-of-date request is answered UNPLAYABLE for ordinary songs, so the extractor has its say as well.
    if (status != "OK") return null
    if ((reply["videoDetails"] as? JsonObject)?.text("videoId") != id) return null
    val formats = (reply["streamingData"] as? JsonObject)?.get("adaptiveFormats") as? JsonArray ?: return null
    val audio = formats.mapNotNull { item ->
        val format = item as? JsonObject ?: return@mapNotNull null
        if (format.text("mimeType")?.substringBefore(';') !in setOf("audio/mp4", "audio/webm")) return@mapNotNull null
        val cipher = format.text("signatureCipher").takeIf { format.text("url") == null }
        val url = format.text("url") ?: cipher?.split('&')?.firstOrNull { it.startsWith("url=") }?.let { java.net.URLDecoder.decode(it.drop(4), "UTF-8") } ?: return@mapNotNull null
        if (!isAudioHost(url)) return@mapNotNull null
        val rate = (format.text("averageBitrate") ?: format.text("bitrate"))?.toIntOrNull() ?: return@mapNotNull null
        if (rate < 1000) return@mapNotNull null
        val bytes = format.text("contentLength")?.toLongOrNull()?.takeIf { it > 0 }
        AudioAddress(url, rate / 1000, bytes, cipher, format.text("itag")?.toIntOrNull() ?: 0)
    }
    return YouTubeMusic.withinRate(audio, ceiling) { it.kbps }
}

internal fun isAudioHost(url: String): Boolean = runCatching { URI(url) }.getOrNull()?.let { it.scheme == "https" && it.host?.endsWith(".googlevideo.com") == true && it.userInfo == null } == true

/** One way to a song's address, and how often it is worth asking. [ask] gives null when this way has nothing for the song. */
internal class AudioRoute(val tries: Int, val refused: () -> Unit = {}, val ask: suspend () -> AudioAddress?)

private fun Throwable.said() = generateSequence(this) { it.cause }.take(8).joinToString(" ") { "${it.javaClass.simpleName} ${it.message.orEmpty()}" }

/** YouTube has had enough of this phone for now. Asking on would only make it longer. */
internal fun limited(e: Throwable) = e.said().let { "HTTP 429" in it || it.contains("ReCaptcha", true) }

/** An answer about the song or the network, which will be the same a second later. */
internal fun settled(e: Throwable) = e is PlaybackDenied || Regex("""SignInConfirmNotBot|temporarily blocked|AgeRestricted|GeographicRestriction|UnsupportedContentInCountry|PaidContent|PrivateContent|MusicPremium|AccountTerminated""", RegexOption.IGNORE_CASE).containsMatchIn(e.said())

/**
 * Goes along [routes] until a song has arrived. YouTube gives out addresses that it then refuses, some at once and some after
 * the first megabyte. A refused one stays refused, but the next one asked for is as likely to work as any, so it is asked for again.
 */
internal suspend fun fetchAudio(routes: List<AudioRoute>, transfer: suspend (AudioAddress) -> Unit): AudioAddress {
    var trouble: Exception? = null
    // Being asked to sign in is something the listener can act on, so it is not covered up by what fails after it.
    fun note(e: Exception) { if (trouble?.let(::settled) != true) trouble = e }
    for (route in routes) for (attempt in 1..route.tries) {
        val address = try { route.ask() ?: break } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (limited(e)) throw e
            note(e)
            if (settled(e)) break
            if (attempt < route.tries) kotlinx.coroutines.delay(500L * attempt)
            continue
        }
        try {
            transfer(address)
            return address
        } catch (e: IOException) {
            if (limited(e)) throw e
            note(e)
            route.refused()
        }
    }
    throw trouble ?: IOException("No audio for this song")
}
