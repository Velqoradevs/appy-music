package com.halo.music.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Whether what is on a page changes in size, light, place and sharpness as it is scrolled. */
val LocalScrollMotion = staticCompositionLocalOf { true }

/** 0 to 1 and back, without a corner at either end. */
internal fun ease(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** How far something lying from [start] to [end] has gone past [edge], over at most [reach]: 0 untouched, 1 gone. */
internal fun gone(start: Float, end: Float, edge: Float, reach: Float): Float {
    val span = minOf(end - start, reach)
    return if (span <= 0f) 0f else ((edge + span - end) / span).coerceIn(0f, 1f)
}

/** How much of something that begins at [start] has yet to come in over [edge]: 1 none of it is here, 0 it is. */
internal fun coming(start: Float, end: Float, edge: Float, reach: Float): Float {
    val span = minOf(end - start, reach)
    return if (span <= 0f) 0f else ((start + span - edge) / span).coerceIn(0f, 1f)
}

internal fun GraphicsLayerScope.soften(radius: Float) {
    // Under half a pixel it cannot be seen, and a blur of nothing still costs a pass.
    renderEffect = if (radius > 0.5f && Build.VERSION.SDK_INT >= 31) BlurEffect(radius, radius, TileMode.Decal) else null
}

/** Item [index] of [list] draws back and goes soft as it leaves at the start, and comes forward as it arrives at the end. All of it is read while drawing. */
@Composable
internal fun Modifier.scrollLinked(list: LazyListState, index: () -> Int, across: Boolean, from: Dp = 0.dp): Modifier {
    if (LocalCalm.current || !LocalScrollMotion.current) return this
    val soft = LocalBlurEdges.current
    return graphicsLayer {
        val info = list.layoutInfo
        val shown = info.visibleItemsInfo
        val item = shown.firstOrNull()?.let { shown.getOrNull(index() - it.index) } ?: return@graphicsLayer
        val start = (item.offset - info.viewportStartOffset).toFloat()
        val end = start + item.size
        val room = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val out = ease(gone(start, end, from.toPx(), (if (across) 150.dp else 120.dp).toPx()))
        val into = ease(coming(start, end, room - (if (across) 0.dp else 56.dp).toPx(), 130.dp.toPx()))
        if (out <= 0f && into <= 0f) return@graphicsLayer
        // Something tall is most of the page, and may only draw back a little.
        val much = (190.dp.toPx() / item.size).coerceAtMost(1f)
        val s = 1f - (0.12f * out + 0.07f * into) * much
        scaleX = s; scaleY = s
        alpha = 1f - 0.75f * out - 0.5f * into
        // Each thing in it fades by itself. As one picture it would first have to be drawn aside, on every frame.
        compositingStrategy = CompositingStrategy.ModulateAlpha
        if (across) { transformOrigin = TransformOrigin(if (out > 0f) 1f else 0f, 0.5f) }
        else { transformOrigin = TransformOrigin(0.5f, if (out > 0f) 1f else 0f); translationY = 22.dp.toPx() * into }
        // Only a row goes soft by itself. Something as tall as a shelf of covers does so in the strip under the title (TopBlur): blurring it whole is the dearest thing a page can do.
        if (soft && !across && item.size < 96.dp.toPx()) soften(7.dp.toPx() * out)
    }
}

/** Passes everything on to the real list, with each item tied to where it is on the screen. */
internal class MovingScope(val plain: LazyListScope, val list: LazyListState, val across: Boolean, val from: Dp, private var next: Int = 0) : LazyListScope {
    /** Room for [count] items that are added to [plain] directly. Gives the first one's place. */
    fun skip(count: Int): Int = next.also { next += count }

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val at = skip(1)
        plain.item(key, contentType) { Moved(this@MovingScope, at) { content() } }
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
        val at = skip(count)
        plain.items(count, key, contentType) { i -> Moved(this@MovingScope, at + i) { itemContent(i) } }
    }

    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.(Int) -> Unit) { skip(1); plain.stickyHeader(key, contentType, content) }
}

@Composable
private fun Moved(page: MovingScope, at: Int, content: @Composable () -> Unit) = Box(Modifier.scrollLinked(page.list, { at }, page.across, page.from)) { content() }

/** A row of cards that shrink and fade away at the one side and grow in at the other. */
@Composable
internal fun ShelfRow(state: LazyListState = rememberLazyListState(), gap: Dp = 12.dp, content: LazyListScope.() -> Unit) =
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(gap)) { MovingScope(this, state, across = true, from = 0.dp).content() }

/** How far the first item of a page has been scrolled away, over [reach]. */
@Composable
internal fun rememberScrolledAway(list: LazyListState, reach: Dp, after: Dp = 0.dp): () -> Float {
    val density = LocalDensity.current
    return remember(list, reach, after, density) { {
        if (list.firstVisibleItemIndex > 0) 1f else with(density) { ((list.firstVisibleItemScrollOffset - after.toPx()) / reach.toPx()).coerceIn(0f, 1f) }
    } }
}

/** A page's big title: it gives way to the small one as the page goes up. */
@Composable
internal fun HeroTitle(text: String, away: () -> Float, modifier: Modifier) {
    val moves = !LocalCalm.current && LocalScrollMotion.current
    val soft = LocalBlurEdges.current
    Label(text, Type.Hero, modifier = modifier.then(if (!moves) Modifier else Modifier.graphicsLayer {
        val p = ease(away())
        transformOrigin = TransformOrigin(0f, 1f)
        scaleX = 1f - 0.34f * p; scaleY = scaleX
        alpha = 1f - p
        // Holds back a little while the rest goes up, and so seems to lie further away.
        translationY = 20.dp.toPx() * p
        translationX = 12.dp.toPx() * p
        if (soft) soften(10.dp.toPx() * p)
    }))
}

/** The small title in the bar, coming into focus as the big one leaves. */
@Composable
internal fun BarTitle(text: String, shown: () -> Float, modifier: Modifier) {
    val moves = !LocalCalm.current && LocalScrollMotion.current
    val soft = LocalBlurEdges.current
    Box(modifier.graphicsLayer {
        val p = ease(shown())
        alpha = if (moves) p else if (p > 0.5f) 1f else 0f
        if (!moves) return@graphicsLayer
        translationY = 14.dp.toPx() * (1 - p)
        scaleX = 0.9f + 0.1f * p; scaleY = scaleX
        if (soft && p > 0f) soften(8.dp.toPx() * (1 - p))
    }, Alignment.Center) { Label(text, Type.Headline) }
}

/** A cover at the head of a page: pulled, it grows; scrolled away, it sinks back, dims and goes out of focus. */
@Composable
internal fun Modifier.headCover(away: () -> Float): Modifier {
    if (LocalCalm.current || !LocalScrollMotion.current) return this
    val soft = LocalBlurEdges.current
    return graphicsLayer {
        val p = away()
        val s = 1f - 0.3f * p
        transformOrigin = TransformOrigin(0.5f, 1f)
        scaleX = s; scaleY = s
        alpha = 1f - 0.8f * ease(p)
        translationY = size.height * 0.22f * p
        if (soft) soften(14.dp.toPx() * ease((p - 0.25f) / 0.75f))
    }
}
