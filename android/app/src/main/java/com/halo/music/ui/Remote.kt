package com.halo.music.ui

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Whether the app is on a television and worked with a remote. The pages are the phone's own; this is what they lay themselves out by. */
val LocalRemote = staticCompositionLocalOf { false }

/** Where a remote coming down from the bar should land on the page, when that is not simply its first control. */
internal val LocalLead = staticCompositionLocalOf<FocusRequester?> { null }

/** Room at the sides of a phone's page on a wide screen. */
internal val RemoteSide = 100.dp

private val Handset = Regex("\\b([Tt]his|[Tt]he|[Yy]our|[Aa]) ([Pp])hone\\b")

/** The app's own words, said for a television. Never used on the name of a song, an album or an artist. */
@Composable
internal fun said(text: String): String {
    if (!LocalRemote.current) return text
    return remember(text) { text.replace(Handset, "$1 TV").replace(Regex("\\bTap\\b"), "Press").replace(Regex("\\btap\\b"), "press") }
}

/** What the remote is on comes to rest a little above the middle, clear of the bars at the top. */
@OptIn(ExperimentalFoundationApi::class)
private object Middle : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset + size / 2 - containerSize * 0.46f
}

/**
 * A part of the screen a remote can walk through. A ring is drawn round whatever is in focus, since the phone's
 * controls show nothing of it themselves. Closed, it cannot be entered; with [grab] it takes the focus when it
 * opens and again whenever what had it goes away, so the remote is never left without a place.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RemoteArea(open: Boolean, grab: Boolean, modifier: Modifier = Modifier, ring: Boolean = true, onTop: () -> Unit = {}, content: @Composable () -> Unit) {
    val here = remember { FocusRequester() }
    var host by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var target by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var at by remember { mutableStateOf<Rect?>(null) }
    var held by remember { mutableStateOf(false) }
    val may by rememberUpdatedState(open)
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(open, grab) { if (open && grab) while (true) { delay(90); if (!held) runCatching { here.requestFocus() } } }
    // Pages slide and lists scroll under it, which nobody reports; measuring costs next to nothing, and nothing is drawn unless it moved.
    if (ring) LaunchedEffect(open, held) {
        if (!open || !held) { at = null; return@LaunchedEffect }
        while (true) {
            withFrameNanos { }
            val own = host?.takeIf { it.isAttached }
            val it = target?.takeIf { t -> t.isAttached }
            at = if (own == null || it == null) null else own.localBoundingBoxOf(it, clipBounds = true)
                .takeIf { r -> r.width > 1f && r.height > 1f && (r.width < own.size.width * 0.92f || r.height < own.size.height * 0.8f) }
            delay(24)
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides Middle) {
        Box(
            modifier.onGloballyPositioned { host = it }.onFocusedBoundsChanged { target = it }.onFocusChanged { held = it.hasFocus }
                // A field being typed in keeps Up and Down for its cursor, and the remote would be stuck in it: they are taken first.
                .onPreviewKeyEvent { e ->
                    val way = when (e.key) { Key.DirectionUp -> FocusDirection.Up; Key.DirectionDown -> FocusDirection.Down; else -> return@onPreviewKeyEvent false }
                    if (e.type == KeyEventType.KeyDown && !focus.moveFocus(way) && way == FocusDirection.Up) onTop()
                    true
                }.focusRequester(here).focusProperties { onEnter = { if (!may) cancelFocusChange() } }.focusRestorer().focusGroup()
                .drawWithContent {
                    drawContent()
                    val r = at ?: return@drawWithContent
                    val out = 2.dp.toPx()
                    val from = Offset(r.left - out, r.top - out)
                    val size = Size(r.width + 2 * out, r.height + 2 * out)
                    val corner = CornerRadius(minOf(size.height / 2, 15.dp.toPx()))
                    // Dark outside, white inside: it shows on any page colour.
                    drawRoundRect(Color.Black.copy(alpha = 0.45f), from, size, corner, Stroke(5.dp.toPx()))
                    drawRoundRect(Color.White, from, size, corner, Stroke(2.5.dp.toPx()))
                },
        ) { content() }
    }
}

/** For a control that is dragged on a phone: Left and Right move it, and OK does [ok]. [by] says whether there was room to move. */
@Composable
internal fun Modifier.remoteKeys(ok: (() -> Unit)? = null, by: (Int) -> Boolean): Modifier {
    if (!LocalRemote.current) return this
    return onKeyEvent { e ->
        val way = when (e.key) {
            Key.DirectionLeft -> -1
            Key.DirectionRight -> 1
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> 0
            else -> return@onKeyEvent false
        }
        when {
            way != 0 -> if (e.type == KeyEventType.KeyDown) by(way) else true
            ok == null -> false
            else -> { if (e.type == KeyEventType.KeyUp) ok(); true }
        }
    }.focusable()
}

/** Many televisions have no file picker and no browser. */
internal fun <T> ActivityResultLauncher<T>.open(context: Context, input: T) = try { launch(input) } catch (_: ActivityNotFoundException) {
    Toast.makeText(context, "There is no file picker on this device", Toast.LENGTH_LONG).show()
}

internal fun Context.browse(page: Intent) = try { startActivity(page) } catch (_: ActivityNotFoundException) {
    Toast.makeText(this, "There is no web browser here. Open ${page.dataString?.substringBefore('?')} on a phone or computer.", Toast.LENGTH_LONG).show()
}

/** A backup where no file picker is needed: the Download folder of the television. */
internal object TvBackup {
    private const val NAME = "appy-music-backup.json"
    private val place = MediaStore.Downloads.EXTERNAL_CONTENT_URI

    private fun find(context: Context) = context.contentResolver.query(place, arrayOf(MediaStore.Downloads._ID), "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf(NAME), "${MediaStore.Downloads.DATE_ADDED} DESC")
        ?.use { if (it.moveToFirst()) android.content.ContentUris.withAppendedId(place, it.getLong(0)) else null }

    fun save(context: Context, text: String) {
        val to = find(context) ?: context.contentResolver.insert(place, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, NAME); put(MediaStore.Downloads.MIME_TYPE, "application/json")
        }) ?: throw java.io.IOException("The Download folder cannot be written to")
        context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.encodeToByteArray()) }
    }

    fun read(context: Context): String {
        val from = find(context) ?: throw java.io.IOException("There is no backup in the Download folder yet")
        return context.contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() }
    }
}
