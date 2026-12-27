package com.halo.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.halo.music.library.Artwork
import com.halo.music.library.Song
import kotlin.math.roundToInt

/** Whether any of the player shows, and whether it is open and at rest. While it is closed it is kept made, but asleep. */
val LocalPlayerUp = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(true) }
val LocalPlayerStill = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(true) }

/**
 * The cover's way from the player to somewhere smaller: the bar at the foot of the screen, or the head of
 * the lyrics. Both ends know where their own cover is; on the way one copy travels between them and
 * neither draws its own. All of it is read while drawing, so nothing is composed or measured again.
 */
@Stable
class CoverFlight(private val landed: Dp = 8.dp, private val way: () -> Float) {
    /** The small cover. */
    var home by mutableStateOf(Rect.Zero)
    /** The big one, in the player's own page, which is the window once the player is open. */
    var big by mutableStateOf(Rect.Zero)
    var corner by mutableStateOf(16.dp)
        private set
    private var round by mutableStateOf(false)
    /** The big cover runs edge to edge and melts away at its foot. */
    var melts by mutableStateOf(false)
        private set
    var scale by mutableFloatStateOf(1f)
    var ready by mutableStateOf(false)
    /** Set while the lyrics or the queue are open: then it leaves from their small cover instead. */
    var head by mutableStateOf<Rect?>(null)
    var page: LayoutCoordinates? = null

    val at get() = way()
    val end get() = landed
    val from get() = head ?: big
    val flying get() = ready && !(round && head == null) && from.width > 1f && home.width > 1f && at > 0.002f && at < 0.998f

    fun placed(cover: LayoutCoordinates) {
        val page = page?.takeIf { it.isAttached } ?: return
        if (cover.isAttached) big = page.localBoundingBoxOf(cover, clipBounds = false)
    }
    fun shape(corner: Dp, round: Boolean, melts: Boolean) { this.corner = corner; this.round = round; this.melts = melts }
}

val LocalFlight = staticCompositionLocalOf<CoverFlight?> { null }

private val Foot = List(9) { i -> val t = i / 8f; t to t * t * t * (t * (t * 6 - 15) + 10) }

/** Lets the lower part of a cover melt into what is behind it. [share] is how much it does. */
internal fun Modifier.melting(share: () -> Float) = graphicsLayer { compositingStrategy = if (share() > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
    drawContent()
    val s = share()
    if (s > 0f) drawRect(Brush.verticalGradient(*Array(Foot.size) { Foot[it].first to Color.Black.copy(alpha = 1f - s * Foot[it].second) }, startY = size.height * 0.56f, endY = size.height), blendMode = BlendMode.DstIn)
}

/** A tall cover narrowed to a square, more and more of it, with rounded corners. */
private class Narrowing(private val by: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cut = (size.height - size.width).coerceAtLeast(0f) / 2 * by
        return Outline.Rounded(RoundRect(0f, cut, size.width, size.height - cut, CornerRadius(radius)))
    }
}

@Composable
fun FlyingCover(song: Song, flight: CoverFlight) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.layout { it, _ ->
            val from = flight.from
            val one = it.measure(Constraints.fixed(from.width.roundToInt().coerceAtLeast(0), from.height.roundToInt().coerceAtLeast(0)))
            layout(one.width, one.height) { if (flight.flying) one.place(0, 0) }
        }.graphicsLayer {
            if (!flight.flying) { alpha = 0f; return@graphicsLayer }
            val t = flight.at
            val whole = flight.head == null
            // From the size the big cover is really shown at: it draws back while the music is paused.
            val start = if (whole) flight.scale else 1f
            val s = start + (flight.home.width / size.width - start) * t
            val from = flight.from.center
            val to = flight.home.center
            transformOrigin = TransformOrigin(0.5f, 0.5f)
            scaleX = s; scaleY = s
            translationX = from.x + (to.x - from.x) * t - size.width / 2
            translationY = from.y + (to.y - from.y) * t - size.height / 2
            val corner = (if (!whole) 9.dp else if (flight.melts) 0.dp else flight.corner).toPx()
            shape = Narrowing(t, corner + (flight.end.toPx() / s - corner) * t)
            clip = true
        }) { Cover(song, Artwork.FULL, Modifier.fillMaxSize().melting { if (flight.melts && flight.head == null) (1f - flight.at * 2.5f).coerceIn(0f, 1f) else 0f }, 0.dp, border = false) }
    }
}
