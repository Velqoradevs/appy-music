package com.halo.music.online

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.URI

/** Where a song's sound is. With a [cipher], [url] is not usable until that has been read. */
internal data class AudioAddress(val url: String, val kbps: Int, val bytes: Long? = null, val cipher: String? = null)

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
        AudioAddress(url, rate / 1000, bytes, cipher)
    }
    return YouTubeMusic.withinRate(audio, ceiling) { it.kbps }
}

internal fun isAudioHost(url: String): Boolean = runCatching { URI(url) }.getOrNull()?.let { it.scheme == "https" && it.host?.endsWith(".googlevideo.com") == true && it.userInfo == null } == true

/** Refresh a stale address once. Never retry a refusal or a rate limit through a different client. */
internal suspend fun fetchAudio(
    resolve: suspend () -> AudioAddress?,
    extract: () -> AudioAddress,
    transfer: suspend (AudioAddress) -> Unit,
): AudioAddress {
    var usePlayer = true
    for (attempt in 1..3) {
        var resolving = true
        try {
            val direct = if (usePlayer) resolve() else null
            usePlayer = direct != null
            val stream = direct ?: extract()
            resolving = false
            transfer(stream)
            return stream
        } catch (e: IOException) {
            val reason = e.message.orEmpty()
            if (e is PlaybackDenied || reason.contains("429") || reason.contains("temporarily blocked", true) ||
                reason.contains("sign in", true) || resolving && ("403" in reason || "401" in reason) ||
                attempt == 3) throw e
            // An address that could not be had here is left to the extractor. One that went stale is asked for once more.
            if (resolving || attempt == 2) usePlayer = false
            kotlinx.coroutines.delay(700L * attempt)
        }
    }
    error("Unreachable")
}
