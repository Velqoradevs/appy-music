package com.halo.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.halo.music.glass.GlassButton
import com.halo.music.glass.LiquidBottomTab
import com.halo.music.glass.LiquidBottomTabs
import com.halo.music.glass.LocalGlass
import com.halo.music.glass.glass
import com.halo.music.library.Song
import com.kyant.backdrop.Backdrop
import kotlin.math.roundToInt

/** Eases a stretch of the fold, from [from] to [to] of it, in and out. */
private fun part(f: Float, from: Float, to: Float): Float { val t = ((f - from) / (to - from)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

/** The tabs close first, and the song comes down into the room they leave. */
private fun closing(f: Float) = part(f, 0f, 0.68f)
private fun falling(f: Float) = part(f, 0.26f, 1f)

/**
 * The song over the tabs, and Search beside them. As a page is read the tabs close into one round button
 * and the song settles between it and Search. One number moves all of it, and only measuring reads it, so
 * nothing is composed on the way, and a change of mind halfway simply turns round.
 */
@Composable
internal fun FoldingDock(data: PageData, backdrop: Backdrop, icons: List<Pair<androidx.compose.ui.graphics.vector.ImageVector, String>>, mini: @Composable (Song) -> Unit) {
    val nav = data.nav
    val glass = LocalGlass.current
    val calm = LocalCalm.current
    val labels = data.user.settings.tabLabels
    val song = data.now.song
    var held by remember { mutableStateOf(song) }
    SideEffect { if (song != null) held = song }
    val target = if (nav.folded && song != null) 1f else 0f
    val fold = remember { Animatable(target) }
    LaunchedEffect(target, calm) { if (calm) fold.snapTo(target) else fold.animateTo(target, spring(0.92f, 230f, 0.0008f)) }
    val there = animateFloatAsState(if (song != null) 1f else 0f, spring(1f, 380f), label = "song")

    val main = icons.dropLast(1)
    val searching = nav.tab == Tab.SEARCH
    var last by remember { mutableIntStateOf(nav.tab.ordinal.coerceAtMost(main.lastIndex)) }
    LaunchedEffect(nav.tab) { if (nav.tab != Tab.SEARCH) last = nav.tab.ordinal }
    val chosen = if (searching) last else nav.tab.ordinal
    // How wide the open bar is. Written by the dock's measuring just before the closing bar inside it reads it.
    val room = remember { IntArray(1) }

    Layout({
        Box {
            LiquidBottomTabs(
                selectedTabIndex = remember { { if (nav.tab == Tab.SEARCH) last else nav.tab.ordinal } },
                onTabSelected = { if (nav.tab != Tab.SEARCH || it != last) nav.select(Tab.entries[it]) },
                onTabReselected = { if (nav.tab == Tab.SEARCH) nav.select(Tab.entries[it]) else nav.toRoot() },
                backdrop = backdrop, tabsCount = main.size, glass = glass, modifier = Modifier.fillMaxWidth(), chosen = !searching, lensed = data.user.settings.tabLens,
            ) {
                main.forEachIndexed { index, (icon, name) ->
                    val on = index == nav.tab.ordinal
                    val color = if (on) glass.accent else glass.contentColor
                    LiquidBottomTab({ if (on) nav.toRoot() else nav.select(Tab.entries[index]) }) {
                        HopGlyph(icon, on, 25.dp, color)
                        if (labels) Label(name, Type.Tab, color)
                    }
                }
            }
        }
        ClosingBar(main, chosen, !searching, labels, backdrop, { closing(fold.value) }, room) { nav.folded = false }
        Box { held?.let { mini(it) } }
        GlassButton("Search", backdrop, { if (searching) nav.toRoot() else nav.select(Tab.SEARCH) }) { HopGlyph(Icons.Search, searching, 25.dp, if (searching) glass.accent else glass.contentColor) }
    }, Modifier.fillMaxWidth()) { parts, limits ->
        val f = fold.value
        val close = closing(f)
        val fall = falling(f)
        val here = there.value
        val width = limits.maxWidth
        val tall = 62.dp.roundToPx()
        val low = 54.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        val side = lerp(tall, low, close)
        room[0] = width - tall - gap
        val tabs = parts[0].measure(Constraints.fixed(room[0], tall))
        val bar = parts[1].measure(Constraints.fixed(lerp(room[0], low, close), side))
        val strip = parts[2].measure(Constraints.fixed(lerp(width, width - 2 * (low + gap), fall), low))
        val search = parts[3].measure(Constraints.fixed(side, side))
        val height = lerp(tall + (low + gap) * here, low.toFloat(), fall).roundToInt()
        layout(width, height) {
            // At rest the real bar is there, lens and all; the closing one looks just like it and takes its place to move.
            if (f < 0.001f) tabs.place(0, height - tall) else bar.place(0, height - side)
            search.place(width - side, height - side)
            if (here > 0.001f) strip.placeWithLayer(lerp(0, low + gap, fall), height - lerp(tall + gap + low, low, fall) + ((1 - here) * (low + gap)).roundToInt()) { alpha = here }
        }
    }
}

/** The tab bar on its way to being one button: the open tab slides to its middle and the others go. */
@Composable
private fun ClosingBar(tabs: List<Pair<androidx.compose.ui.graphics.vector.ImageVector, String>>, chosen: Int, lit: Boolean, labels: Boolean, backdrop: Backdrop, closed: () -> Float, room: IntArray, onClick: () -> Unit) {
    val glass = LocalGlass.current
    val bubble = if (glass.isLight) Color.Black.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.1f)
    Layout({
        tabs.forEachIndexed { i, (icon, name) ->
            val color = if (i == chosen && lit) glass.accent else glass.contentColor
            Column(Modifier, Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Glyph(icon, 25.dp, color)
                if (labels) Label(name, Type.Tab, color, Modifier.graphicsLayer { alpha = (1f - closed() * 2.4f).coerceIn(0f, 1f) })
            }
        }
    }, Modifier.glass(backdrop, reach = 1f).clickable(null, null, role = Role.Button, onClick = onClick).semantics { contentDescription = tabs[chosen].second }.drawBehind {
        val p = closed()
        if (!lit || p >= 1f) return@drawBehind
        val inset = 4.dp.toPx()
        val tab = (room[0] - 2 * inset) / tabs.size
        val at = lerp(inset + chosen * tab, 0f, p)
        val high = lerp(54.dp.toPx(), size.height, p)
        drawRoundRect(bubble, Offset(at, (size.height - high) / 2), Size(lerp(tab, size.width, p), high), CornerRadius(high / 2), alpha = 1f - p)
    }) { parts, limits ->
        val p = closed()
        val width = limits.maxWidth
        val height = limits.maxHeight
        val inset = 4.dp.toPx()
        val tab = (room[0] - 2 * inset) / tabs.size
        val glyph = 25.dp.roundToPx()
        val placed = parts.map { it.measure(Constraints()) }
        layout(width, height) {
            placed.forEachIndexed { i, one ->
                val middle = lerp(inset + (i + 0.5f) * tab, width / 2f, p)
                // Without its name under it the glyph belongs in the middle.
                val y = (height - one.height) / 2f + p * (one.height - glyph) / 2f
                one.placeWithLayer((middle - one.width / 2f).roundToInt(), y.roundToInt()) { alpha = if (i == chosen) 1f else (1f - p * 2.4f).coerceIn(0f, 1f) }
            }
        }
    }
}
