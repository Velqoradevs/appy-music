package com.halo.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.music.HaloApp
import com.halo.music.glass.GlassMode
import com.halo.music.glass.LocalGlass
import com.halo.music.glass.glass
import com.halo.music.glass.recordFor
import com.halo.music.library.Artwork
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How much of the screen the app is pushed aside by. */
private const val ASIDE = 0.7f

/** Whether a drawer let go of at [at], moving at [speed] drawers a second, goes on to open. */
internal fun opens(at: Float, speed: Float) = if (kotlin.math.abs(speed) > 1.2f) speed > 0 else at > 0.42f

/** The menu under the app. The whole app is one sheet that slides off it on a spring, or under the finger. */
@Stable
internal class PushDrawer(private val nav: Nav, private val scope: CoroutineScope, private val calm: Boolean) {
    private val move = Animatable(0f)
    val at: Animatable<Float, AnimationVector1D> get() = move
    val shows by derivedStateOf { nav.drawerOpen || move.value > 0.001f }
    /** Speed handed on from the finger, so the spring carries on from it. */
    private var flick = 0f

    suspend fun settle() {
        val to = if (nav.drawerOpen) 1f else 0f
        if (calm) move.snapTo(to) else move.animateTo(to, spring(0.76f, 240f, 0.0005f), flick)
        flick = 0f
    }

    fun drag(by: Float) { scope.launch { move.snapTo((move.value + by).coerceIn(0f, 1.06f)) } }

    fun drop(speed: Float) {
        val open = opens(move.value, speed)
        flick = speed
        if (open == nav.drawerOpen) scope.launch { settle() } else nav.drawerOpen = open
    }
}

@Composable
internal fun rememberPushDrawer(nav: Nav): PushDrawer {
    val scope = rememberCoroutineScope()
    val calm = LocalCalm.current
    val drawer = remember(nav, calm) { PushDrawer(nav, scope, calm) }
    LaunchedEffect(drawer, nav.drawerOpen) { drawer.settle() }
    return drawer
}

/** Follows a finger moving across, where nothing under it wanted that. */
@Composable
internal fun Modifier.drawerSwipe(drawer: PushDrawer, width: Float, enabled: Boolean): Modifier {
    val way = width * ASIDE
    return draggable(rememberDraggableState { drawer.drag(it / way) }, Orientation.Horizontal, enabled, onDragStopped = { drawer.drop(it / way) })
}

/** The app as a sheet: aside, a little smaller, turned a touch away, with round corners and a shadow under it. */
internal fun Modifier.pushedBy(drawer: PushDrawer): Modifier = graphicsLayer {
    val p = drawer.at.value.coerceAtLeast(0f)
    if (p <= 0.0005f) return@graphicsLayer
    transformOrigin = TransformOrigin(0f, 0.5f)
    translationX = size.width * ASIDE * p
    val s = 1f - 0.17f * p
    scaleX = s; scaleY = s
    rotationY = -7f * p
    cameraDistance = 22f * density
    shape = Round((44 * (p * 5f).coerceAtMost(1f)).dp)
    clip = true
    shadowElevation = 30.dp.toPx() * p.coerceAtMost(1f)
}

/** Over the app while it is aside: it dims, its edge catches the light, and a tap or a swipe brings it back. */
@Composable
internal fun PushedCover(drawer: PushDrawer, onClose: () -> Unit) {
    if (!drawer.shows) return
    val shape = remember { RoundedRectangle(44.dp) }
    Box(
        Modifier.fillMaxSize().clickable(null, null, onClickLabel = "Close menu", onClick = onClose).semantics { contentDescription = "Close menu" }
            .drawBehind { drawRect(Color.Black.copy(alpha = 0.26f * drawer.at.value.coerceIn(0f, 1f))) }
            .graphicsLayer { alpha = (drawer.at.value * 3f).coerceIn(0f, 1f) }
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.18f))), shape),
    )
}

@Composable
internal fun DrawerMenu(drawer: PushDrawer, data: PageData) = OnArtwork {
    val app = HaloApp.get()
    val session by app.google.session.collectAsState()
    val nav = data.nav
    val behind = rememberLayerBackdrop()
    val glassy = LocalGlass.current.mode != GlassMode.OFF
    fun go(route: Route): () -> Unit = { nav.drawerOpen = false; nav.open(route) }
    val online = data.user.settings.online
    val places = listOfNotNull(
        Triple(Icons.Playlist, "Playlists", go(Route.Playlists)),
        Triple(Icons.Note, "Songs", go(Route.SongsPage(SongKind.ALL))),
        Triple(Icons.Album, "Albums", go(Route.Albums)),
        Triple(Icons.Person, "Artists", go(Route.Artists)),
        Triple(Icons.StarFill, "Favourites", go(Route.SongsPage(SongKind.FAVOURITES))),
        Triple(Icons.Download, "Downloads", go(Route.SongsPage(SongKind.DOWNLOADS))),
    )
    val tools = listOfNotNull(
        Triple(Icons.Plus, "Import From a Link", go(Route.LinkPage())).takeIf { online },
        Triple(Icons.Genre, "Sound", go(Route.SoundPage)),
        Triple(Icons.Moon, "Sleep Timer") { nav.drawerOpen = false; nav.sheet = Sheet.SleepTimer },
        Triple(Icons.Ambient, "Ambient Mode") { nav.drawerOpen = false; Ambient.open = true }.takeIf { data.now.song != null },
    )
    Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
        // The song's own colours under the glass.
        Box(Modifier.fillMaxSize().recordFor(behind, glassy).graphicsLayer { val s = 1.12f - 0.12f * drawer.at.value.coerceIn(0f, 1f); scaleX = s; scaleY = s }) {
            data.now.song?.let { FluidArtwork(it, false, Modifier.fillMaxSize()) }
                ?: Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFFA2D48).copy(alpha = 0.5f), Color(0xFF17171C), Color(0xFF101014)))))
        }
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(ASIDE - 0.02f).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 14.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            DrawerPane(drawer, 0, behind) {
                Row(Modifier.fillMaxWidth().press(onClick = go(Route.AccountsPage)).padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    if (data.now.song != null) Cover(data.now.song, Artwork.THUMB, Modifier.size(44.dp), 12.dp) else Glyph(Icons.Person, 30.dp)
                    Column(Modifier.weight(1f)) {
                        Label("Appy Music", Type.Headline)
                        Label(if (session != null) "Signed in to YT Music" else "Accounts", Type.Caption, palette.dim)
                    }
                }
            }
            DrawerPane(drawer, 1, behind) { places.forEach { (icon, name, open) -> DrawerRow(icon, name, open) } }
            DrawerPane(drawer, 2, behind) { tools.forEach { (icon, name, open) -> DrawerRow(icon, name, open) } }
            DrawerPane(drawer, 3, behind) { DrawerRow(Icons.More, "Settings", go(Route.SettingsPage)) }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** One pane of glass of the menu. Each comes in a little behind the one above it. */
@Composable
private fun DrawerPane(drawer: PushDrawer, index: Int, behind: Backdrop, content: @Composable () -> Unit) {
    val corner = with(androidx.compose.ui.platform.LocalDensity.current) { 26.dp.toPx() }
    Box(Modifier.graphicsLayer {
        val p = ease((drawer.at.value * 1.5f - 0.12f * index).coerceIn(0f, 1f))
        alpha = p
        translationX = -(46 + 18 * index).dp.toPx() * (1 - p)
        transformOrigin = TransformOrigin(0f, 0.5f)
        val s = 0.9f + 0.1f * p
        scaleX = s; scaleY = s
    }) {
        Column(Modifier.fillMaxWidth().glass(behind, shape = RoundedRectangle(26.dp), reach = 0.8f, tint = Color.White.copy(alpha = 0.09f), corner = corner).padding(vertical = 5.dp)) { content() }
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, name: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().press(onClick = onClick).semantics { role = Role.Button }.clip(Round(14.dp)).padding(horizontal = 16.dp).height(46.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, 21.dp)
        Label(name, modifier = Modifier.weight(1f))
    }
