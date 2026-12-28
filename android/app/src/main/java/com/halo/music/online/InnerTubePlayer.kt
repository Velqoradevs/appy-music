package com.halo.music.online

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.URI

internal data class AudioAddress(val url: String, val kbps: Int, val bytes: Long? = null)

internal class PlaybackDenied(message: String) : IOException(message)

private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull

/** Only accept direct audio URLs returned for this track. The extractor handles other formats. */
internal fun playerAudio(reply: JsonObject, id: String, ceiling: Int): AudioAddress? {
    val status = (reply["playabilityStatus"] as? JsonObject)?.text("status") ?: return null
    if (status != "OK") {
        throw PlaybackDenied(if (status == "LOGIN_REQUIRED") "YouTube requires sign in" else "YouTube declined playback")
    }
    if ((reply["videoDetails"] as? JsonObject)?.text("videoId") != id) return null
    val formats = (reply["streamingData"] as? JsonObject)?.get("adaptiveFormats") as? JsonArray ?: return null
    val audio = formats.mapNotNull { item ->
        val format = item as? JsonObject ?: return@mapNotNull null
        if (format.text("mimeType")?.substringBefore(';') !in setOf("audio/mp4", "audio/webm")) return@mapNotNull null
        val url = format.text("url") ?: return@mapNotNull null
        val uri = runCatching { URI(url) }.getOrNull() ?: return@mapNotNull null
        if (uri.scheme != "https" || uri.host?.endsWith(".googlevideo.com") != true || uri.userInfo != null) return@mapNotNull null
        val rate = (format.text("averageBitrate") ?: format.text("bitrate"))?.toIntOrNull() ?: return@mapNotNull null
        if (rate < 1000) return@mapNotNull null
        val bytes = format.text("contentLength")?.toLongOrNull()?.takeIf { it > 0 }
        AudioAddress(url, rate / 1000, bytes)
    }
    return YouTubeMusic.withinRate(audio, ceiling) { it.kbps }
}

/** Refresh a stale address once. Never retry a refusal or a rate limit through a different client. */
internal suspend fun fetchAudio(
    resolve: () -> AudioAddress?,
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
            if (!resolving && attempt == 2) usePlayer = false
            kotlinx.coroutines.delay(700L * attempt)
        }
    }
    error("Unreachable")
}
