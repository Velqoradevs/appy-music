package com.halo.music

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.halo.music.player.PlaybackService
import com.halo.music.library.Settings
import com.halo.music.library.rememberCoverColors
import com.halo.music.player.Dac
import com.halo.music.ui.HaloTheme
import com.halo.music.ui.Nav
import com.halo.music.ui.tv.TvRoot
import kotlin.math.roundToInt
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Appy Music on Android TV and Google TV: the same app and the same look, laid out for a remote across the room. */
class TvActivity : ComponentActivity() {
    private val nav by lazy { Nav() }
    private var controller: ListenableFuture<MediaController>? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { HaloApp.get().library.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = HaloApp.get()
        app.library.refresh()
        openFrom(intent)
        setContent {
            val chosen by app.store.data.collectAsState()
            val level by app.performance.level.collectAsState()
            val heat by app.heat.level.collectAsState()
            val warm = heat >= 2 && chosen.settings.stayCool
            val user = remember(chosen, level, warm) {
                val eased = if (chosen.settings.autoOptimise) chosen.settings.eased(level) else chosen.settings
                // Televisions do not say whether they are dark or light, so left to itself the app is dark.
                chosen.copy(settings = (if (warm) eased.cooled() else eased).let { if (it.theme == 0) it.copy(theme = 2) else it })
            }
            LaunchedEffect(chosen.settings.autoOptimise) { app.performance.run { if (chosen.settings.autoOptimise) watch(this@TvActivity) else rest() } }
            LaunchedEffect(chosen.settings.lock60, chosen.settings.highRefresh, chosen.settings.refreshRate) { askForRate(chosen.settings) }
            val now by app.player.now.collectAsState()
            val cover by rememberCoverColors(now.song)
            val stain by animateColorAsState(cover.vivid, tween(700))
            HaloTheme(user.settings, stain.takeIf { user.settings.glass.stain > 0f && now.song != null }, stain.takeIf { user.settings.coverAccent && now.song != null }) { TvRoot(nav, user, chosen.settings, ::finish) }
        }
        if (savedInstanceState == null) ask.launch(arrayOf(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE))
    }

    /** The rate that was chosen, or the television's fastest, at the resolution it is showing. */
    private fun askForRate(settings: Settings) = runCatching {
        val modes = screenModes(this)
        val mode = if (settings.lock60) modes.sixty() else if (!settings.highRefresh) null else modes.firstOrNull { it.refreshRate.roundToInt() == settings.refreshRate } ?: modes.maxByOrNull { it.refreshRate }
        window.attributes = window.attributes.apply { preferredDisplayModeId = mode?.modeId ?: 0 }
    }

    private fun openFrom(intent: Intent?) {
        intent?.data?.takeIf { it.scheme == "appymusic" && it.host == "spotify" }?.let { answer ->
            intent.data = null
            lifecycleScope.launch {
                val said = try { HaloApp.get().spotify.finish(answer); "Spotify connected" } catch (e: Exception) { e.message ?: "Spotify sign-in failed" }
                android.widget.Toast.makeText(this@TvActivity, said, android.widget.Toast.LENGTH_LONG).show()
            }
        }
        if (intent?.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT)?.take(2_000)?.let { text ->
            intent.action = Intent.ACTION_MAIN
            intent.removeExtra(Intent.EXTRA_TEXT)
            nav.open(com.halo.music.ui.Route.LinkPage(text))
        }
        if (intent?.getBooleanExtra(MainActivity.OPEN_PLAYER, false) == true) nav.playerOpen = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** While the app drives a DAC, the volume keys set the DAC's: the television's own no longer reaches it. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        HaloApp.touchedAt = android.os.SystemClock.uptimeMillis()
        val by = when (event.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> 1; KeyEvent.KEYCODE_VOLUME_DOWN -> -1; else -> 0 }
        if (by == 0 || Dac.level.value == null) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) Dac.step(by)
        return true
    }

    /** The remote's own play and skip keys work on every page. */
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        val player = HaloApp.get().player
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> player.toggle()
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> player.next()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> player.previous()
            else -> return super.onKeyDown(code, event)
        }
        return true
    }

    override fun onStart() {
        super.onStart()
        if (HaloApp.get().store.data.value.settings.autoOptimise) HaloApp.get().performance.watch(this)
        HaloApp.get().store.data.value.settings.let { if (it.online && it.updateCheck) HaloApp.get().updates.glance() }
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    }

    override fun onStop() {
        controller?.let(MediaController::releaseFuture)
        controller = null
        HaloApp.get().performance.rest()
        HaloApp.get().player.savePlace()
        super.onStop()
    }
}
