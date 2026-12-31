package com.halo.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** [all] with the ones in [shown] put into that order. What is not shown keeps its place. */
internal fun <T> resorted(all: List<T>, shown: List<T>): List<T> {
    val set = shown.toHashSet()
    // Changed underneath while it was being dragged: it stays as it is.
    if (all.count { it in set } != shown.size) return all
    val next = shown.iterator()
    return all.map { if (it in set) next.next() else it }
}

/**
 * Rows picked up by a handle and put down elsewhere. The one in hand follows the finger, the others spring out of
 * its way, and the list runs along when it is held near an end. The new order is only told once it is let go.
 */
@Stable
internal class Reorder<T>(val list: LazyListState, private val scope: CoroutineScope, private val key: (T) -> Any, private val tick: () -> Unit) {
    var items by mutableStateOf(emptyList<T>())
    var onDone: (List<T>, T) -> Unit = { _, _ -> }
    var held by mutableStateOf<Any?>(null)
        private set
    /** The row that has just been let go, on its last way home. */
    private var landing by mutableStateOf<Any?>(null)
    private val home = Animatable(0f)
    /** Where the row in hand has its top, on the screen. */
    private var top by mutableFloatStateOf(0f)
    private var run: Job? = null

    private fun info(of: Any?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == of }
    fun lifted(of: Any) = held == of || landing == of
    fun shift(of: Any): Float = when (of) { held -> info(of)?.let { top - it.offset } ?: 0f; landing -> home.value; else -> 0f }

    fun grab(of: Any) {
        val row = info(of) ?: return
        landing = null
        top = row.offset.toFloat()
        held = of
        tick()
        run?.cancel()
        run = scope.launch {
            var last = withFrameNanos { it }
            while (held == of) withFrameNanos { it }.let { now ->
                val size = info(of)?.size ?: return@let
                val room = list.layoutInfo.let { it.viewportEndOffset - it.afterContentPadding }
                val edge = size * 1.1f
                val push = when { top < edge -> top - edge; top + size > room - edge -> top + size - room + edge; else -> 0f }.coerceIn(-edge, edge) / edge
                val step = ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                if (push != 0f) { list.scrollBy(push * 1_300f * step * list.layoutInfo.viewportSize.height / 2_000f); swap() }
            }
        }
    }

    fun drag(by: Float) { if (held != null) { top += by; swap() } }

    private fun swap() {
        val mine = info(held) ?: return
        val middle = top + mine.size / 2f
        val from = items.indexOfFirst { key(it) == mine.key }
        val other = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != mine.key && middle >= it.offset && middle < it.offset + it.size } ?: return
        val to = items.indexOfFirst { key(it) == other.key }
        if (from < 0 || to < 0) return
        // The list holds on to its first row by name, and would follow it if that one is moved.
        if (mine.index == list.firstVisibleItemIndex || other.index == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        items = items.toMutableList().apply { add(to, removeAt(from)) }
        tick()
    }

    fun drop() {
        val mine = held ?: return
        val left = shift(mine)
        run?.cancel()
        landing = mine
        held = null
        items.firstOrNull { key(it) == mine }?.let { onDone(items, it) }
        scope.launch { home.snapTo(left); home.animateTo(0f, spring(0.72f, 420f)); if (landing == mine) landing = null }
    }
}

@Composable
internal fun <T> rememberReorder(source: List<T>, list: LazyListState, key: (T) -> Any, onDone: (List<T>, T) -> Unit): Reorder<T> {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val order = remember(list) { Reorder(list, scope, key) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }.also { it.items = source } }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(order) { order.onDone = { items, moved -> done(items, moved) } }
    // What changes elsewhere shows here too, but never under the finger.
    LaunchedEffect(source, order.held == null) { if (order.held == null) order.items = source }
    return order
}

/** A row of [order]: lifted off the page while it is in hand. */
@Composable
internal fun LazyItemScope.SortRow(order: Reorder<*>, key: Any, paper: Color, content: @Composable () -> Unit) {
    val up = order.held == key
    val lift = animateFloatAsState(if (up) 1f else 0f, spring(0.62f, 480f), label = "lift")
    val shape = remember { Round(16.dp) }
    Box((if (order.lifted(key)) Modifier.zIndex(1f) else Modifier.animateItem(placementSpec = spring(0.78f, 420f))).graphicsLayer {
        translationY = order.shift(key)
        val s = 1f - 0.045f * lift.value
        scaleX = s; scaleY = s
        shadowElevation = 18.dp.toPx() * lift.value.coerceIn(0f, 1f)
        this.shape = shape
        clip = lift.value > 0.01f
    }.then(if (order.lifted(key)) Modifier.background(paper) else Modifier)) { content() }
}

/** The three lines a row is picked up by. */
@Composable
internal fun SortHandle(order: Reorder<*>, key: Any, name: String) {
    // A remote cannot drag: there the song's menu has Move Up and Move Down.
    if (LocalRemote.current) return
    Box(Modifier.size(42.dp).semantics { contentDescription = "Reorder $name" }.pointerInput(order, key) {
        detectDragGestures(onDragStart = { order.grab(key) }, onDragEnd = { order.drop() }, onDragCancel = { order.drop() }) { change, by -> change.consume(); order.drag(by.y) }
    }, Alignment.Center) {
        Column(Modifier, Arrangement.spacedBy(4.dp)) { repeat(3) { Box(Modifier.size(18.dp, 2.dp).clip(androidx.compose.foundation.shape.CircleShape).background(palette.dim)) } }
    }
}
