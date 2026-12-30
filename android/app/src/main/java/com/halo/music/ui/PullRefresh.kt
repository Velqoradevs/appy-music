package com.halo.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.halo.music.glass.glass
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A finger's way from [at] moved by [by], giving less the further it has gone. */
internal fun rubber(at: Float, by: Float, most: Float): Float = (at + by * (1f - (at / most).coerceIn(0f, 1f)) * 0.62f).coerceIn(0f, most)

/** Pulling a page down past its top asks for it afresh. */
@Stable
internal class Pull(private val scope: CoroutineScope, private val trip: Float, private val onTrip: () -> Unit) : NestedScrollConnection {
    private val at = Animatable(0f)
    /** While a finger is on it, ahead of [at]. */
    private var held by mutableFloatStateOf(0f)
    private var pulling by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    var ask: suspend () -> Unit = {}
    private var past = false

    val distance get() = if (pulling) held else at.value
    /** 1 once letting go will refresh. */
    val share get() = (distance / trip).coerceIn(0f, 1.6f)

    private fun to(value: Float) {
        held = value
        if (value >= trip && !past) onTrip()
        past = value >= trip
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || !pulling || available.y >= 0) return Offset.Zero
        val used = maxOf(available.y, -held)
        to(held + used)
        if (held <= 0f) pulling = false
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0 || busy) return Offset.Zero
        if (!pulling) { held = at.value; pulling = true; past = false }
        to(rubber(held, available.y, trip * 2.4f))
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pulling) return Velocity.Zero
        val go = held >= trip
        at.snapTo(held)
        pulling = false
        // On the page's own scope: the finger's next touch would end this one.
        scope.launch { if (go) run() else at.animateTo(0f, spring(0.8f, 320f)) }
        return available
    }

    private suspend fun run() {
        if (busy) return
        busy = true
        try {
            coroutineScope {
                launch { at.animateTo(trip * 0.86f, spring(0.7f, 420f)) }
                // Long enough to be seen to have happened, even when the answer is instant.
                val least = async { delay(650) }
                try { ask() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                least.await()
            }
        } finally { busy = false }
        at.animateTo(0f, spring(0.86f, 300f))
    }
}

@Composable
internal fun rememberPull(onRefresh: (suspend () -> Unit)?): Pull? {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val trip = with(LocalDensity.current) { 76.dp.toPx() }
    val pull = remember(trip) { Pull(scope, trip) { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) } }
    val ask by rememberUpdatedState(onRefresh)
    LaunchedEffect(pull) { pull.ask = { ask?.invoke() } }
    return pull.takeIf { onRefresh != null }
}

internal fun Modifier.pulled(pull: Pull?): Modifier = if (pull == null) this else nestedScroll(pull)
/** The page itself, moved down by the pull. */
internal fun Modifier.followPull(pull: Pull?): Modifier = if (pull == null) this else graphicsLayer { translationY = pull.distance }

/** A drop of glass that comes down with the page: a ring closes in it as it is pulled, and turns while the page is fetched. */
@Composable
internal fun BoxScope.PullDrop(pull: Pull?, backdrop: Backdrop, top: Dp) {
    if (pull == null) return
    val turning = if (pull.busy) frameSeconds() else null
    val shown by remember(pull) { androidx.compose.runtime.derivedStateOf { pull.distance > 1f || pull.busy } }
    if (!shown) return
    val ink = palette.accent
    val track = palette.line
    Box(Modifier.align(Alignment.TopCenter).offset(y = top).graphicsLayer {
        val p = pull.share.coerceAtMost(1f)
        translationY = pull.distance * 0.5f - 30.dp.toPx()
        val s = 0.4f + 0.6f * ease(p) + 0.12f * (pull.share - 1f).coerceAtLeast(0f)
        scaleX = s; scaleY = s
        alpha = (p * 1.8f).coerceAtMost(1f)
    }.size(42.dp).glass(backdrop, reach = 0.5f).semantics { contentDescription = if (pull.busy) "Refreshing" else "Pull to refresh" }.drawBehind {
        val inset = 12.dp.toPx()
        val room = Size(size.width - 2 * inset, size.height - 2 * inset)
        val line = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), room, style = line)
        val t = turning?.value
        if (t == null) drawArc(ink, -90f + 120f * pull.share, 330f * pull.share.coerceAtMost(1f), false, Offset(inset, inset), room, style = line)
        else drawArc(ink, t * 400f - 90f, 110f + 70f * kotlin.math.sin(t * 5f), false, Offset(inset, inset), room, style = line)
    })
}
