package com.halo.music.ui

import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.halo.music.HaloApp
import com.halo.music.library.Artwork
import com.halo.music.library.Song
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import java.util.Date

/** Whether Ambient Mode is up, and when the screen was last touched. */
object Ambient {
    var open by mutableStateOf(false)
    var touchedAt by mutableLongStateOf(SystemClock.elapsedRealtime())
    fun touched() { touchedAt = SystemClock.elapsedRealtime() }
}

/** Shows Ambient Mode when it is asked for, or by itself once the open player has been left alone long enough. */
@Composable
fun AmbientHost(data: PageData) {
    val after = data.user.settings.ambientAfter
    val waiting = after > 0 && data.now.playing && data.nav.playerOpen && !Ambient.open
    val view = LocalView.current
    // The phone's own timeout is usually shorter than the wait, and would win.
    DisposableEffect(waiting) { if (waiting) view.keepScreenOn = true; onDispose { if (waiting) view.keepScreenOn = false } }
    LaunchedEffect(waiting, after) {
        if (!waiting) return@LaunchedEffect
        Ambient.touched()
        while (true) {
            val left = Ambient.touchedAt + after * 60_000L - SystemClock.elapsedRealtime()
            if (left <= 0) break
            delay(left)
        }
        Ambient.open = true
    }
    val song = data.now.song
    AnimatedVisibility(Ambient.open && song != null, enter = fadeIn(tween(700)), exit = fadeOut(tween(260))) { if (song != null) OnArtwork { AmbientPage(song, data) } }
}

/**
 * A quiet screen for a phone on its stand: the time, the cover, and the line being sung, over the cover's
 * own colours. It dims the screen, keeps it on, and creeps a little so nothing burns in. A tap leaves it.
 */
@Composable
private fun AmbientPage(song: Song, data: PageData) {
    BackHandler { Ambient.open = false }
    val window = (LocalContext.current as? android.app.Activity)?.window
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        window?.attributes = window?.attributes?.apply { screenBrightness = 0.3f }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val drift = rememberInfiniteTransition(label = "ambient").animateFloat(-1f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(null, null) { Ambient.open = false }, Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }) { FluidArtwork(song, false, Modifier.fillMaxSize()) }
        Column(Modifier.fillMaxWidth().padding(34.dp).graphicsLayer { translationX = drift.value * 12.dp.toPx(); translationY = -drift.value * 18.dp.toPx() }, Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
            Clock()
            Cover(song, Artwork.FULL, Modifier.size(250.dp), 18.dp, border = false)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label(song.title, Type.Title, Color.White.copy(alpha = 0.9f))
                Label(song.artist, Type.Body, Color.White.copy(alpha = 0.55f))
            }
            Line(song, data)
        }
    }
}

@Composable
private fun Clock() {
    val context = LocalContext.current
    val now by produceState(Date()) { while (true) { value = Date(); delay(60_000 - System.currentTimeMillis() % 60_000) } }
    // The phone's own 12 or 24 hours, without AM and PM, as a clock on a wall has it.
    val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    Label(java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(now), Type.Hero.copy(fontSize = 82.sp, lineHeight = 88.sp), Color.White.copy(alpha = 0.92f))
}

@Composable
private fun Line(song: Song, data: PageData) {
    val player = HaloApp.get().player
    val lyrics by produceState<SongLyrics?>(null, song.id) { value = null; value = LyricsFinder.find(song, data.user.settings) }
    // Looked at four times a second: a line lasts for several.
    val line by produceState("", lyrics) {
        val timed = lyrics?.takeIf { it.timed } ?: run { value = ""; return@produceState }
        while (true) { val at = player.positionMs + data.user.settings.lyricsOffsetMs; value = timed.lines.lastOrNull { it.timeMs <= at }?.text.orEmpty(); delay(250) }
    }
    AnimatedContent(line, Modifier.fillMaxWidth().height(96.dp), transitionSpec = {
        (fadeIn(tween(420)) + slideInVertically(tween(420)) { it / 3 }) togetherWith (fadeOut(tween(240)) + slideOutVertically(tween(420)) { -it / 3 })
    }, contentAlignment = Alignment.TopCenter, label = "line") { Label(it, Type.Title, Color.White.copy(alpha = 0.85f), Modifier.fillMaxWidth(), lines = 3, align = TextAlign.Center) }
}
