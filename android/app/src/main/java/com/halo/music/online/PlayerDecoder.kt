package com.halo.music.online

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads YouTube's own player, which is needed to ask for a song properly and to make sense of the answer. The work is done by
 * the desktop app's library (assets/decoder.js, built from desktop/android-decoder) on a hidden page that cannot reach the network.
 */
internal class PlayerDecoder(private val context: Context, private val get: (String) -> String) {
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val ids = AtomicInteger()
    private val gate = Mutex()
    @Volatile private var source = ""
    private var page: WebView? = null
    private var stamp = 0
    private var readAt = 0L

    private inner class Phone {
        @JavascriptInterface fun source() = source
        @JavascriptInterface fun done(id: Int, value: String) { waiting.remove(id)?.complete(value) }
        @JavascriptInterface fun failed(id: Int, why: String) { waiting.remove(id)?.completeExceptionally(IOException("The player could not be read: ${why.take(120)}")) }
    }

    /** The player's signature timestamp. Without it every song is answered as if it could not be played. */
    suspend fun timestamp(): Int = gate.withLock {
        val now = SystemClock.elapsedRealtime()
        if (stamp > 0 && now - readAt < FRESH) return stamp
        val name = withContext(Dispatchers.IO) { nameIn(get("https://www.youtube.com/iframe_api")) } ?: throw IOException("YouTube's player was not found")
        source = withContext(Dispatchers.IO) { get("https://www.youtube.com/s/player/$name/player_es6.vflset/en_US/base.js") }
        try {
            stamp = ask("load", name).toIntOrNull()?.takeIf { it > 0 } ?: throw IOException("YouTube's player has changed")
            readAt = now
        } finally { source = "" }
        stamp
    }

    /** Reads the player afresh for the next song: an address it made was refused. */
    fun stale() { readAt = -FRESH }

    /** The plain address inside [cipher]. */
    suspend fun address(cipher: String): String = ask("address", "", cipher)

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ask(what: String, vararg words: String): String {
        val id = ids.incrementAndGet()
        val answer = CompletableDeferred<String>().also { waiting[id] = it }
        try {
            withContext(Dispatchers.Main) {
                val view = page ?: try { WebView(context) } catch (e: Exception) { throw IOException("No web view on this device", e) }.also {
                    it.settings.javaScriptEnabled = true
                    it.settings.blockNetworkLoads = true
                    it.settings.allowFileAccess = false
                    it.settings.allowContentAccess = false
                    it.addJavascriptInterface(Phone(), "Phone")
                    it.evaluateJavascript(context.assets.open("decoder.js").use { file -> file.readBytes().decodeToString() }, null)
                    page = it
                }
                view.evaluateJavascript("$what($id, ${words.joinToString { JsonPrimitive(it).toString() }})", null)
            }
            return withTimeout(20_000) { answer.await() }
        } catch (e: TimeoutCancellationException) {
            throw IOException("The player took too long to read", e)
        } finally { waiting.remove(id) }
    }

    companion object {
        private const val FRESH = 3 * 60 * 60_000L
        internal fun nameIn(page: String) = Regex("""player\\?/([a-zA-Z0-9_-]{8})\\?/""").find(page)?.groupValues?.get(1)
    }
}
