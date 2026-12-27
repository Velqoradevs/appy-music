package com.halo.music

import android.Manifest
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.halo.music.player.PlaybackService
import com.halo.music.ui.HaloTheme
import com.halo.music.ui.tv.TvRoot

/** Appy Music on Android TV and Google TV: the same app and the same look, laid out for a remote across the room. */
class TvActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { HaloApp.get().library.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = HaloApp.get()
        app.library.refresh()
        // The television's fastest rate at the resolution it is showing.
        runCatching { window.attributes = window.attributes.apply { preferredDisplayModeId = screenModes(this@TvActivity).let { if (HaloApp.get().store.data.value.settings.lock60) it.sixty() else it.maxByOrNull { m -> m.refreshRate } }?.modeId ?: 0 } }
        setContent {
            val chosen by app.store.data.collectAsState()
            val level by app.performance.level.collectAsState()
            val user = remember(chosen, level) { chosen.copy(settings = (if (chosen.settings.autoOptimise) chosen.settings.eased(level) else chosen.settings).copy(theme = 2)) }
            HaloTheme(user.settings, null) { TvRoot(user, chosen.settings, ::finish) }
        }
        if (savedInstanceState == null) ask.launch(arrayOf(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE))
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        HaloApp.touchedAt = android.os.SystemClock.uptimeMillis()
        return super.dispatchKeyEvent(event)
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
