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
import androidx.compose.foundation.layout.Row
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
import kotlin.math.sin
import kotlin.math.exp
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.PI
import com.music.bitchord.playback.smart.TrackAnalysis
import com.halo.music.automix.SoundShape
import com.halo.music.automix.BeatPhase
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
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
    AmbientWait(after > 0 && data.now.playing && data.nav.playerOpen && !Ambient.open, after)
    val song = data.now.song
    AnimatedVisibility(Ambient.open && song != null, enter = fadeIn(tween(700)), exit = fadeOut(tween(260))) { if (song != null) OnArtwork { AmbientPage(song, data.now.playing, data.user.settings) } }
}

/** Brings Ambient Mode up once nothing has been touched for [after] minutes while [waiting]. */
@Composable
fun AmbientWait(waiting: Boolean, after: Int) {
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
}

/**
 * A quiet screen for a phone on its stand: the time, the cover with the sound moving around it, and the words
 * being sung, over the cover's own colours. It dims the screen, keeps it on, and creeps a little so nothing burns in. A tap leaves it.
 * [wide] is for a TV: the cover beside the time and the words, and the set's own brightness.
 */
@Composable
internal fun AmbientPage(song: Song, playing: Boolean, settings: com.halo.music.library.Settings, wide: Boolean = false) {
    BackHandler { Ambient.open = false }
    val window = (LocalContext.current as? android.app.Activity)?.window
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        window?.attributes = window?.attributes?.apply { screenBrightness = if (wide) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else 0.3f }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val moving = settings.ambientMotion && !settings.reduceMotion
    val app = HaloApp.get()
    val clock = remember { mutableLongStateOf(app.player.positionMs) }
    val pulse = remember { mutableFloatStateOf(0f) }
    val shape by produceState<SoundShape?>(null, song.id, moving) { value = null; if (moving) app.analyzer.shapeOf(song, app.player.positionMs / 1000.0) { value = it } }
    LaunchedEffect(song.id, playing, moving, settings.lyricsOffsetMs) {
        var at = app.player.positionMs.toDouble()
        var last = 0L
        clock.longValue = at.toLong()
        while (playing) {
            if (!moving) { delay(250); clock.longValue = app.player.positionMs; continue }
            // Thirty steps a second: enough for something this dim, and half the work of the player's own page.
            val frame = calmFrame(30)
            val step = if (last == 0L) 0.0 else ((frame - last) / 1e6).coerceIn(0.0, 100.0)
            last = frame
            // The player's position arrives in small steps, so the screen's own time carries it between them.
            val real = app.player.positionMs.toDouble()
            at = if (abs(real - at - step) > 220) real else at + step + (real - at - step) * 0.1
            clock.longValue = at.toLong()
            val hit = beat(app.analyzer.analysisFor(song), shape, at / 1000)
            pulse.floatValue += (hit - pulse.floatValue) * (1f - exp(-step.toFloat() / 1000f * if (hit > pulse.floatValue) 26f else 11f))
        }
        // Paused, it breathes out and nothing more is drawn.
        animate(pulse.floatValue, 0f, animationSpec = tween(500)) { v, _ -> pulse.floatValue = v }
    }
    val drift = rememberInfiniteTransition(label = "ambient").animateFloat(-1f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    // The cover's four quarters, each lighting the part of the ring beside it, and gliding over when the song changes.
    val quarters by produceState(List(4) { Color.White }, song.id) { value = app.artwork.meshOf(song).map(::lit) }
    val tints = List(4) { i -> androidx.compose.animation.animateColorAsState(quarters[i], tween(1_200), label = "tint") }
    // The ring takes room of its own, which a short screen has to find in the cover.
    val side = if (wide) 270.dp else if (moving && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 740) 196.dp else 250.dp
    val awake = animateFloatAsState(if (moving && playing && shape != null) 1f else 0f, tween(900), label = "awake")
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(null, null) { Ambient.open = false }, Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f + 0.12f * pulse.floatValue }) { FluidArtwork(song, moving && playing && settings.movingBackdrop, Modifier.fillMaxSize()) }
        val creep = Modifier.graphicsLayer { translationX = drift.value * 12.dp.toPx(); translationY = -drift.value * 18.dp.toPx() }
        val cover = @Composable {
            Box(Modifier.padding(vertical = if (moving) 24.dp else 0.dp).size(side).soundAround(tints, { shape }, clock, pulse, awake), Alignment.Center) {
                Cover(song, Artwork.FULL, Modifier.fillMaxSize().graphicsLayer { val s = 1f + 0.035f * pulse.floatValue; scaleX = s; scaleY = s }, 18.dp, border = false)
            }
        }
        val name = @Composable {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label(song.title, Type.Title, Color.White.copy(alpha = 0.9f))
                Label(song.artist, Type.Body, Color.White.copy(alpha = 0.55f))
            }
        }
        if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 84.dp).then(creep), Arrangement.spacedBy(72.dp), Alignment.CenterVertically) {
            cover()
            Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) { Clock(); name(); Words(song, settings, clock, moving && settings.lyricMotion) }
        } else Column(Modifier.fillMaxWidth().padding(34.dp).then(creep), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
            Clock(); cover(); name(); Words(song, settings, clock, moving && settings.lyricMotion)
        }
    }
}

/** A cover's colour as a light on black: as bright as it goes, and its own hue. Greys stay grey. */
internal fun lit(color: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    hsv[2] = 0.97f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** The beat Automix found, or where nothing was found the kick in the sound itself. 0 to 1. */
private fun beat(analysis: TrackAnalysis, shape: SoundShape?, at: Double): Float {
    if (analysis.isUsable) BeatPhase.at(analysis, at)?.let { (since, beat) -> return exp(-since * 3.4 / beat.coerceIn(0.35, 1.0)).toFloat() * (0.45f + 0.55f * (shape?.level(at) ?: 1f)) }
    return shape?.kick(at) ?: 0f
}

/**
 * The song's own loudness as a ring of bars that follows the cover's edge. What is heard now stands at the top and runs
 * down both sides, so each bar is a moment a little further back. Every bar has the colour of the cover beside it, and a glow in the same colours swells behind on the beat.
 */
private fun Modifier.soundAround(tints: List<State<Color>>, shape: () -> SoundShape?, clock: State<Long>, pulse: State<Float>, awake: State<Float>) = drawWithCache {
    val gap = 13.dp.toPx()
    val spots = List(BARS) { edgeSpot((it + 0.5f) / BARS, size.width, size.height, 18.dp.toPx(), gap) }
    val tall = 19.dp.toPx()
    val thick = 3.dp.toPx()
    val middle = Offset(size.width / 2, size.height / 2)
    val far = size.maxDimension * 0.86f
    onDrawBehind {
        val on = awake.value
        if (on <= 0.01f) return@onDrawBehind
        val beat = pulse.value
        // Each quarter glows out of its own corner.
        for (i in 0..3) {
            val from = Offset(middle.x + size.width * (if (i % 2 == 0) -0.22f else 0.22f), middle.y + size.height * (if (i < 2) -0.22f else 0.22f))
            drawCircle(Brush.radialGradient(listOf(tints[i].value, Color.Transparent), from, far * 0.8f), far * 0.8f, from, alpha = on * (0.10f + 0.24f * beat))
        }
        val sound = shape() ?: return@onDrawBehind
        val at = clock.value / 1000.0
        spots.forEachIndexed { i, spot ->
            val down = 1f - abs((i + 0.5f) / BARS * 2 - 1f)
            val level = sound.level(at - down * TRAIL)
            val long = (0.08f + level * level * (1f - 0.35f * down) * (0.82f + 0.18f * beat)) * tall * on
            val across = (spot.x / size.width).coerceIn(0f, 1f)
            val tint = lerp(lerp(tints[0].value, tints[1].value, across), lerp(tints[2].value, tints[3].value, across), (spot.y / size.height).coerceIn(0f, 1f))
            drawLine(tint, Offset(spot.x, spot.y), Offset(spot.x + spot.outX * long, spot.y + spot.outY * long), thick, StrokeCap.Round, alpha = on * (0.42f + 0.55f * level))
        }
    }
}

private const val BARS = 92
/** Seconds of sound between the top of the ring and its foot. */
private const val TRAIL = 1.5

internal class EdgeSpot(val x: Float, val y: Float, val outX: Float, val outY: Float)

/** The point [part] of the way around a rounded rectangle, clockwise from the middle of its top edge, [gap] outside it, and the way out from there. */
internal fun edgeSpot(part: Float, width: Float, height: Float, corner: Float, gap: Float): EdgeSpot {
    val r = corner + gap
    val w = width - 2 * corner
    val h = height - 2 * corner
    val arc = (PI / 2 * r).toFloat()
    var s = part * (2 * w + 2 * h + 4 * arc)
    fun turn(cx: Float, cy: Float, from: Double): EdgeSpot {
        val a = from + s / r
        val x = cos(a).toFloat()
        val y = sin(a).toFloat()
        return EdgeSpot(cx + x * r, cy + y * r, x, y)
    }
    if (s <= w / 2) return EdgeSpot(width / 2 + s, -gap, 0f, -1f)
    s -= w / 2
    if (s <= arc) return turn(width - corner, corner, -PI / 2)
    s -= arc
    if (s <= h) return EdgeSpot(width + gap, corner + s, 1f, 0f)
    s -= h
    if (s <= arc) return turn(width - corner, height - corner, 0.0)
    s -= arc
    if (s <= w) return EdgeSpot(width - corner - s, height + gap, 0f, 1f)
    s -= w
    if (s <= arc) return turn(corner, height - corner, PI / 2)
    s -= arc
    if (s <= h) return EdgeSpot(-gap, height - corner - s, -1f, 0f)
    s -= h
    if (s <= arc) return turn(corner, corner, PI)
    s -= arc
    return EdgeSpot(corner + s, -gap, 0f, -1f)
}

@Composable
private fun Clock() {
    val context = LocalContext.current
    val now by produceState(Date()) { while (true) { value = Date(); delay(60_000 - System.currentTimeMillis() % 60_000) } }
    // The phone's own 12 or 24 hours, without AM and PM, as a clock on a wall has it.
    val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    Label(java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(now), Type.Hero.copy(fontSize = 82.sp, lineHeight = 88.sp), Color.White.copy(alpha = 0.92f))
}

/** The line being sung, lit word by word where the words are timed, over the one that comes next. */
@Composable
private fun Words(song: Song, settings: com.halo.music.library.Settings, clock: State<Long>, moving: Boolean) {
    val lyrics by produceState<SongLyrics?>(null, song.id) { value = null; value = LyricsFinder.find(song, settings) }
    val lines = lyrics?.takeIf { it.timed }?.lines.orEmpty()
    val offset = settings.lyricsOffsetMs
    val sung = remember(clock, offset) { derivedStateOf { clock.value + offset } }
    val now by remember(lines, sung) { derivedStateOf { lines.indexOfLast { it.timeMs <= sung.value + 120 } } }
    val style = remember { Type.Title.copy(color = Color.White, textAlign = TextAlign.Center) }
    AnimatedContent(now to lines, Modifier.fillMaxWidth().height(124.dp), transitionSpec = {
        (fadeIn(tween(460)) + slideInVertically(tween(520)) { it / 3 }) togetherWith (fadeOut(tween(260)) + slideOutVertically(tween(520)) { -it / 3 })
    }, contentAlignment = Alignment.TopCenter, label = "line") { (index, all) ->
        val line = all.getOrNull(index)
        val next = all.drop(index + 1).firstOrNull { it.text.isNotBlank() }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            if (line != null && line.text.isNotBlank()) {
                if (moving && line.isWordSynced) LyricText(line, sung, style, singing = index == now, glow = !settings.autoOptimise || settings.glassMode == 0) { 0.9f }
                else Label(line.text, Type.Title, Color.White.copy(alpha = 0.88f), Modifier.fillMaxWidth(), lines = 3, align = TextAlign.Center)
            }
            if (next != null) Label(next.text, Type.Body, Color.White.copy(alpha = 0.34f), Modifier.fillMaxWidth(), lines = 2, align = TextAlign.Center)
        }
    }
}
