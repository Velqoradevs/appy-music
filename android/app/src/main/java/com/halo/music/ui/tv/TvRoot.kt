package com.halo.music.ui.tv

import com.halo.music.ui.Round
import com.halo.music.ui.playList
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.halo.music.HaloApp
import com.halo.music.account.FeedItem
import com.halo.music.account.Shelf
import com.halo.music.glass.GlassMode
import com.halo.music.glass.LocalGlass
import com.halo.music.glass.glass
import com.halo.music.glass.recordFor
import com.halo.music.library.Artwork
import com.halo.music.library.Settings
import com.halo.music.player.Dac
import com.halo.music.online.combined
import kotlinx.coroutines.launch
import com.halo.music.library.Song
import com.halo.music.library.UserData
import com.halo.music.ui.Cover
import com.halo.music.ui.FluidArtwork
import com.halo.music.ui.Glyph
import com.halo.music.ui.Icons
import com.halo.music.ui.Label
import com.halo.music.ui.LyricsPane
import com.halo.music.ui.OnArtwork
import com.halo.music.ui.Type
import com.halo.music.ui.palette
import com.halo.music.ui.picture
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private enum class TvTab(val title: String, val icon: ImageVector) { HOME("Home", Icons.Home), NEW("New", Icons.New), LIBRARY("Library", Icons.Library), SEARCH("Search", Icons.Search), SETTINGS("Settings", Icons.Person) }

/** A list opened over a tab. */
private class Opened(val title: String, val songs: suspend () -> List<Song>)

/**
 * The first thing on a page a remote can stand on. Pages begin behind the glass bar, so to Android nothing
 * on them lies below it: pressing Down there goes to this instead. The first shelf to be made claims it.
 */
private class First { val at = FocusRequester(); private var owner: Any? = null; fun claim(who: Any) = (owner == null || owner == who).also { if (it) owner = who } }
private val LocalFirst = androidx.compose.runtime.staticCompositionLocalOf { First() }

/** The shelf in focus comes to rest a little above the middle, whole, with its title over it and the next one in sight. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object Plain : androidx.compose.foundation.gestures.BringIntoViewSpec

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object Settle : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset + size / 2 - containerSize * 0.46f
}

private val Glide = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
private val Side = 48.dp

/** What the remote is on grows a little and gets a bright rim. Drawn in its own layer, so moving focus lays nothing out again. */
@Composable
private fun Modifier.remote(shape: Shape, grow: Float = 1.07f, rim: Dp = 3.dp, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val on by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (on) grow else 1f, spring(0.72f, 420f), label = "focus")
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (on) Modifier.border(rim, Color.White, shape) else Modifier)
        .clip(shape).clickable(source, null, onClick = onClick)
}

@Composable
fun TvRoot(user: UserData, chosen: Settings, onLeave: () -> Unit) {
    val app = HaloApp.get()
    val catalog by app.library.catalog.collectAsState()
    val now by app.player.now.collectAsState()
    var tab by remember { mutableStateOf(TvTab.HOME) }
    val stack = remember { mutableStateListOf<Opened>() }
    var player by remember { mutableStateOf(false) }
    val bar = remember { FocusRequester() }
    var listed by remember { mutableStateOf(false) }
    var onBar by remember { mutableStateOf(true) }
    val first = remember(tab, stack.lastOrNull()) { First() }
    val backdrop = rememberLayerBackdrop()
    val saved = rememberSaveableStateHolder()
    BackHandler {
        when {
            player -> player = false
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            !onBar -> runCatching { bar.requestFocus() }
            tab != TvTab.HOME -> tab = TvTab.HOME
            else -> onLeave()
        }
    }
    LaunchedEffect(Unit) { delay(120); runCatching { bar.requestFocus() } }
    // A list that closes takes the focused song with it, so the bar has it next.
    LaunchedEffect(stack.size) { if (stack.isNotEmpty()) listed = true else if (listed) { listed = false; delay(60); runCatching { bar.requestFocus() } } }

    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var held by remember { mutableStateOf(false) }
    // A box's pointer or a touch takes the focus away. The first key after it brings it back, to the bar.
    val keys = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    LaunchedEffect(keys) { if (keys) { delay(60); if (!held) runCatching { bar.requestFocus() } } }

    // Left to itself, a press with nothing in its way wraps round and lets go of the focus. Here it stays where it is, and Up from the top goes to the bar.
    val ambient = com.halo.music.ui.Ambient.open && now.song != null
    com.halo.music.ui.AmbientWait(user.settings.ambientAfter > 0 && now.playing && player && !ambient, user.settings.ambientAfter)
    Box(Modifier.fillMaxSize().background(palette.page).onFocusChanged { held = it.hasFocus }.onPreviewKeyEvent { com.halo.music.ui.Ambient.touched(); false }.onKeyEvent { e ->
        val way = when (e.key) {
            Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
            Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
            Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
            Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
            else -> return@onKeyEvent false
        }
        if (e.type == KeyEventType.KeyDown && !focus.moveFocus(way) && way == androidx.compose.ui.focus.FocusDirection.Up && !player && !onBar) runCatching { bar.requestFocus() }
        true
    }) {
        // Under the open player nothing is drawn, and nothing can be reached.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (player) 0f else 1f }.focusProperties { canFocus = !player }) {
            AnimatedContent(tab to stack.lastOrNull(), Modifier.fillMaxSize().recordFor(backdrop, LocalGlass.current.mode != GlassMode.OFF).background(palette.page), transitionSpec = {
                val way = if (targetState.first != initialState.first) (if (targetState.first > initialState.first) 1 else -1) else if (targetState.second != null) 1 else -1
                slideInHorizontally(tween(380, easing = Glide)) { way * it } togetherWith slideOutHorizontally(tween(380, easing = Glide)) { -way * it }
            }, label = "tv") { (shown, opened) ->
                val mine = remember { first }
                androidx.compose.runtime.CompositionLocalProvider(LocalFirst provides mine) { saved.SaveableStateProvider(opened?.title ?: shown.name) {
                    val open: (Opened) -> Unit = { stack += it }
                    if (opened != null) ListPage(opened) else when (shown) {
                        TvTab.HOME -> {
                            LaunchedEffect(user.settings.online) { if (user.settings.online) app.homeFeed.refresh() }
                            val feed by app.homeFeed.state.collectAsState()
                            val recent = remember(catalog, user.history) { user.history.mapNotNull { catalog.byId[it] }.take(20) }
                            Shelves("Home") {
                                if (recent.isNotEmpty()) item("recent") { Songs("Recently Played", recent) }
                                feedShelves(if (user.settings.online) feed.shelves else emptyList(), open)
                                if (catalog.songs.isNotEmpty()) item("here") { Songs("On This TV", catalog.songs.take(40)) }
                                if (feed.shelves.isEmpty() && recent.isEmpty() && catalog.songs.isEmpty()) item("none") { Note(if (feed.busy && user.settings.online) "One moment…" else feed.trouble ?: "Nothing here yet. Turn on YouTube Music in Settings, or connect a USB drive with songs.") }
                            }
                        }
                        TvTab.NEW -> {
                            LaunchedEffect(user.settings.online) { if (user.settings.online) app.newFeed.refresh() }
                            val feed by app.newFeed.state.collectAsState()
                            Shelves("New") { feedShelves(feed.shelves, open); if (feed.shelves.isEmpty()) item("none") { Note(if (feed.busy) "One moment…" else feed.trouble ?: "Nothing here yet.") } }
                        }
                        TvTab.LIBRARY -> Shelves("Library") {
                            val all = catalog.songs + catalog.online
                            val liked = all.filter { it.id in user.favourites }
                            val kept = catalog.online.filter(app.downloads::has)
                            if (liked.isNotEmpty()) item("liked") { Songs("Favourites", liked) }
                            if (kept.isNotEmpty()) item("kept") { Songs("Downloads", kept) }
                            user.playlists.forEach { list -> val songs = list.songs.mapNotNull { catalog.byId[it] }; if (songs.isNotEmpty()) item("list-${list.id}") { Songs(list.name, songs) } }
                            catalog.albums.chunked(20).take(4).forEachIndexed { i, albums -> item("albums-$i") { Row(if (i == 0) "Albums" else "", albums, { it.songs.first() }, { it.title }, { it.artist }) { a -> open(Opened(a.title) { a.songs }) } } }
                            if (all.isEmpty()) item("none") { Note("Songs you favourite, download or put in a playlist are kept here.") }
                        }
                        TvTab.SEARCH -> SearchPage(open)
                        TvTab.SETTINGS -> SettingsPage(chosen)
                    }
                } }
            }
            TopBar(tab, now.song, backdrop, Modifier.align(Alignment.TopCenter).onFocusChanged { onBar = it.hasFocus }, bar, first.at, { stack.clear(); tab = it }) { player = true }
        }
        AnimatedVisibility(player && now.song != null, enter = slideInVertically(spring(1f, 195f)) { it }, exit = slideOutVertically(spring(1f, 260f)) { it }) { now.song?.let { OnArtwork { TvPlayer(it, now.playing, user, ambient) } } }
        AnimatedVisibility(ambient, enter = fadeIn(tween(700)), exit = fadeOut(tween(260))) {
            val here = remember { FocusRequester() }
            LaunchedEffect(Unit) { delay(60); runCatching { here.requestFocus() } }
            // Any key of the remote leaves it, but for the ones that play and pause.
            Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                val music = e.key in setOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaNext, Key.MediaPrevious, Key.VolumeUp, Key.VolumeDown, Key.VolumeMute)
                if (music) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp && com.halo.music.ui.Ambient.open) com.halo.music.ui.Ambient.open = false
                true
            }.focusRequester(here).focusable()) { now.song?.let { OnArtwork { com.halo.music.ui.AmbientPage(it, now.playing, user.settings, wide = true) } } }
        }
    }
}

// ---- The bar -------------------------------------------------------------------

/** The phone's pill of liquid glass, at the top where a remote reaches it first. Its bubble follows the focus. */
@Composable
private fun TopBar(tab: TvTab, song: Song?, backdrop: Backdrop, modifier: Modifier, bar: FocusRequester, below: FocusRequester, onTab: (TvTab) -> Unit, onPlayer: () -> Unit) {
    val glass = LocalGlass.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Row(modifier.onPreviewKeyEvent { e ->
        if (e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown) {
            // The first card may have been scrolled away; then whatever is under the bar has it.
            if (!runCatching { below.requestFocus() }.getOrDefault(false)) focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
            true
        } else false
    }.padding(top = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.glass(backdrop, reach = 0.85f).height(54.dp).focusGroup()) {
            val at by animateFloatAsState(tab.ordinal.toFloat(), spring(0.78f, 380f), label = "bubble")
            Box(Modifier.padding(4.dp).graphicsLayer { translationX = at * 108.dp.toPx() }.size(108.dp, 46.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White.copy(alpha = 0.16f)))
            Row(Modifier.padding(4.dp)) {
                TvTab.entries.forEach { t ->
                    val source = remember { MutableInteractionSource() }
                    val on by source.collectIsFocusedAsState()
                    // Resting on a tab for a moment opens it, as on the living room boxes this sits beside.
                    LaunchedEffect(on) { if (on && t != tab) { delay(160); onTab(t) } }
                    Row(Modifier.size(108.dp, 46.dp).then(if (on) Modifier.border(2.dp, Color.White, Capsule()) else Modifier).clip(androidx.compose.foundation.shape.CircleShape).then(if (t == tab) Modifier.focusRequester(bar) else Modifier)
                        .clickable(source, null) { onTab(t) }.semantics { contentDescription = t.title }, Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        Glyph(t.icon, 18.dp, if (t == tab) glass.accent else glass.contentColor)
                        Label(t.title, Type.Callout, if (t == tab) glass.accent else glass.contentColor)
                    }
                }
            }
        }
        if (song != null) Row(Modifier.remote(Capsule(), 1.04f, 2.dp, onPlayer).glass(backdrop, reach = 0.85f).height(54.dp).width(230.dp).padding(start = 9.dp, end = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Cover(song, Artwork.THUMB, Modifier.size(38.dp), 9.dp)
            Column { Label(song.title, Type.Callout); Label(song.artist, Type.Caption, palette.dim) }
        }
    }
}

// ---- Pages ---------------------------------------------------------------------

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Shelves(title: String, content: LazyListScope.() -> Unit) = androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides Settle) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 92.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item("title") { Label(title, Type.Hero, modifier = Modifier.padding(horizontal = Side)) }
        content()
    }
}

@Composable
private fun Note(text: String) = Label(text, Type.Body, palette.dim, Modifier.padding(horizontal = Side, vertical = 60.dp), lines = 3)

private fun LazyListScope.feedShelves(shelves: List<Shelf>, open: (Opened) -> Unit) = shelves.forEachIndexed { i, shelf ->
    item("feed-$i") {
        Row(shelf.title, shelf.items, FeedItem::picture, { it.title }, { it.subtitle }) { item ->
            val app = HaloApp.get()
            if (item.song != null) app.player.radio(item.song) else item.browseId?.let { id -> open(Opened(item.title) { app.google.songs(id) }) }
        }
    }
}

@Composable
private fun Songs(title: String, songs: List<Song>) = Row(title, songs, { it }, { it.title }, { it.artist }) { HaloApp.get().player.play(songs, songs.indexOf(it)) }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun <T> Row(title: String, things: List<T>, cover: (T) -> Song, name: (T) -> String, about: (T) -> String, onPick: (T) -> Unit) = Column(Arrangement.spacedBy(8.dp)) {
    val first = LocalFirst.current
    val leads = remember(first) { first.claim(title) }
    if (title.isNotEmpty()) Label(title, Type.Title, modifier = Modifier.padding(horizontal = Side))
    // Room around the cards, so the one in focus can grow without being cut.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides Plain) { LazyRow(Modifier.fillMaxWidth().focusRestorer(), contentPadding = PaddingValues(horizontal = Side, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(things) { i, thing ->
            Column(Modifier.width(148.dp)) {
                Box(Modifier.size(148.dp).then(if (leads && i == 0) Modifier.focusRequester(first.at) else Modifier).remote(Round(14.dp)) { onPick(thing) }) { Cover(cover(thing), Artwork.CARD, Modifier.fillMaxSize(), 14.dp) }
                Label(name(thing), Type.Callout, modifier = Modifier.padding(top = 10.dp))
                Label(about(thing), Type.Caption, palette.dim)
            }
        }
    } }
}

@Composable
private fun Column(arrangement: Arrangement.Vertical, content: @Composable () -> Unit) = Column(verticalArrangement = arrangement) { content() }

@Composable
private fun SongLine(song: Song, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(modifier.fillMaxWidth().padding(horizontal = Side - 12.dp).remote(Round(14.dp), 1.015f, 2.dp, onClick).padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Cover(song, Artwork.THUMB, Modifier.size(50.dp), 9.dp)
    Column(Modifier.weight(1f)) { Label(song.title); Label(song.artist, Type.Callout, palette.dim) }
    if (song.durationMs > 0) Label("%d:%02d".format(song.durationMs / 60_000, song.durationMs / 1000 % 60), Type.Callout, palette.dim)
}

@Composable
private fun ListPage(opened: Opened) {
    val songs by produceState<Result<List<Song>>?>(null, opened) { value = try { Result.success(opened.songs()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
    val first = LocalFirst.current.at
    LaunchedEffect(songs) { if (songs?.getOrNull()?.isNotEmpty() == true) { delay(120); runCatching { first.requestFocus() } } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 92.dp, bottom = 48.dp)) {
        item("title") { Label(opened.title, Type.Hero, modifier = Modifier.padding(horizontal = Side, vertical = 10.dp)) }
        val list = songs?.getOrNull()
        if (list == null) item("wait") { Note(songs?.exceptionOrNull()?.let { "That did not open: ${it.message ?: "no connection"}" } ?: "One moment…") }
        else itemsIndexed(list) { i, song -> SongLine(song, if (i == 0) Modifier.focusRequester(first) else Modifier) { HaloApp.get().player.play(list, i) } }
    }
}

@Composable
private fun SearchPage(open: (Opened) -> Unit) {
    val first = LocalFirst.current.at
    val app = HaloApp.get()
    var typed by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf("") }
    val prefs by app.store.data.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var category by remember { mutableStateOf(0) }
    var lists by remember { mutableStateOf(emptyList<Pair<String,String>>()) }
    var other by remember { mutableStateOf(emptyList<com.halo.music.online.LinkedTrack>()) }
    val found by produceState<Result<List<Song>>?>(null, asked, category, prefs.settings.musicOnly, prefs.settings.jioSaavn) {
        lists = emptyList()
        other = emptyList()
        value = null
        if (asked.isNotBlank()) value = try { if (category == 1 || category == 2 && !prefs.settings.musicOnly) {
                val results = app.youtube.categories(asked, category == 2)
                lists = results.second
                Result.success(results.first)
            }
            else {
                val merged = app.youtube.combined(asked, prefs.settings.jioSaavn, app.sources)
                other = merged.second
                Result.success(merged.first)
            } } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }
    // What is typed is looked for once the typing rests, so the remote needs no separate button.
    LaunchedEffect(typed) { delay(700); asked = typed.trim() }
    // Whoever the search is about comes first, with their own lists.
    val about by produceState<com.halo.music.account.Found?>(null, asked) {
        value = null
        if (asked.length > 1) value = try { app.google.search(asked, com.halo.music.account.Narrow.ALL) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 92.dp, bottom = 48.dp)) {
        item("field") {
            var on by remember { mutableStateOf(false) }
            BasicTextField(typed, { typed = it }, Modifier.padding(horizontal = Side, vertical = 14.dp).fillMaxWidth().focusRequester(first).onFocusChanged { on = it.isFocused }, singleLine = true, textStyle = Type.Title.copy(color = palette.text), cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { asked = typed.trim(); defaultKeyboardAction(ImeAction.Done) })) { field ->
                Row(Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(palette.field).then(if (on) Modifier.border(2.dp, Color.White, Capsule()) else Modifier).padding(horizontal = 22.dp).height(58.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Glyph(Icons.Search, 24.dp, palette.dim)
                    Box(Modifier.weight(1f)) { if (typed.isEmpty()) Label("Songs and artists", Type.Title, palette.dim); field() }
                }
            }
        }
        item { Choice("Search results", "Press to switch category", listOf("Songs","Playlists","Videos")[category]) {
            category = (category + 1) % (if (prefs.settings.musicOnly) 2 else 3)
        } }
        about?.takeIf { category == 0 && it.top?.kind == com.halo.music.account.Narrow.ARTISTS }?.let { found ->
            val artist = found.top!!
            item("artist") { Choice(artist.title, artist.about.ifEmpty { "Artist" }, "Shuffle") { scope.playList(found.lists?.shuffle, found.topSongs) {} } }
            item("artist-mix") { Choice("${artist.title} Mix", "Their songs, and others like them", "Play") { scope.playList(found.lists?.mix, found.topSongs) {} } }
            item("artist-songs") { Choice("Songs by ${artist.title}", "Most played first", "Open") { open(Opened(artist.title) { app.google.artist(artist.browseId!!).let { page -> page.allSongs?.let { app.google.songs(it) }.orEmpty().ifEmpty { page.songs } } }) } }
        }
        itemsIndexed(lists) { _, list ->
            Choice(list.first, "YouTube Music", "Play") {
                scope.launch {
                    runCatching { app.youtube.playlist(list.second) }.onSuccess { foundList ->
                        app.player.play(foundList.tracks.mapNotNull { it.song })
                    }
                }
            }
        }
        val list = found?.getOrNull()
        when {
            asked.isBlank() -> item("hint") { Note("Press OK to type, or use the microphone on your remote's keyboard.") }
            found == null -> item("wait") { Note("Looking…") }
            list.isNullOrEmpty() && other.isEmpty() && lists.isEmpty() && about?.empty != false -> item("none") { Note("Nothing was found for \u201c$asked\u201d.") }
            else -> {
                itemsIndexed(list.orEmpty()) { _, song -> SongLine(song) { app.player.radio(song) } }
                itemsIndexed(other) { _, track ->
                    Choice(track.title, track.artist, "Play") { scope.launch { runCatching { app.playNamed(track) } } }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(s: Settings) {
    val app = HaloApp.get()
    val context = androidx.compose.ui.platform.LocalContext.current
    val session by app.google.session.collectAsState()
    val attached by Dac.attached.collectAsState()
    fun set(change: (Settings) -> Settings) = app.store.settings(change)
    @Composable fun Switch(title: String, about: String, on: Boolean, change: (Boolean) -> Unit) = Choice(title, about, if (on) "On" else "Off") { change(!on) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 92.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Label("Settings", Type.Hero, modifier = Modifier.padding(horizontal = Side, vertical = 10.dp)) }
        item { Choice("YouTube Music", "Your playlists and home feed. A keyboard makes signing in easier.", if (session == null) "Sign In" else "Sign Out", Modifier.focusRequester(LocalFirst.current.at)) { if (session == null) context.startActivity(android.content.Intent(context, com.halo.music.account.LoginActivity::class.java)) else app.google.signOut() } }
        item { Switch("Local Music Only", "Plays just the songs on this TV and its USB drives, and contacts nothing.", s.localOnly) { v -> set { it.copy(online = !v) } } }
        item { Switch("Music only", "Exclude videos in Search.", s.musicOnly) { v -> set { it.copy(musicOnly = v) } } }
        item { Switch("Automix", "Mixes one song into the next like a DJ.", s.automix) { v -> set { it.copy(automix = v) } } }
        item { Switch("Even Loudness", "Turns loud songs down to match the rest.", s.normalize) { v -> set { it.copy(normalize = v) } } }
        item { Switch("Liquid Glass", "The bar bends the page behind it. Off is lighter for a slower TV.", s.glassMode != 2) { v -> set { it.withGlass(v) } } }
        item { Switch("Auto Optimise", "Lightens effects by itself while frames are being dropped.", s.autoOptimise) { v -> set { it.copy(autoOptimise = v) } } }
        item { Switch("Moving Background", "The colours behind the player drift.", s.movingBackdrop) { v -> set { it.copy(movingBackdrop = v) } } }
        item { Switch("Lyrics Word Fill", "Each word lights up as it is sung.", s.lyricMotion) { v -> set { it.copy(lyricMotion = v) } } }
        item { Choice("Ambient Mode", "The time, the cover and the words, once the open player has been left alone.", if (s.ambientAfter == 0) "Off" else "${s.ambientAfter} min") { val steps = listOf(0, 1, 2, 5, 10); set { it.copy(ambientAfter = steps[(steps.indexOf(it.ambientAfter) + 1) % steps.size]) } } }
        item { Switch("Ambient Motion", "In Ambient Mode the sound runs around the cover and the cover moves with the beat.", s.ambientMotion) { v -> set { it.copy(ambientMotion = v) } } }
        item { Label("DAC and Output", Type.Title, modifier = Modifier.padding(horizontal = Side)) }
        item { Switch("Prefer USB DAC", "Route audio through USB when connected.", s.preferUsb) { v -> set { it.copy(preferUsb = v) } } }
        val device = attached
        if (device != null && s.dacs.none { it.key == device.key }) {
            item { Choice("Add " + device.name, "Lower amplifier volume before first use.", "Add") { Dac.add(device) } }
        } else if (s.dacs.isEmpty()) item { Note("Connect a USB DAC to save its settings.") }
        s.dacs.forEach { dac ->
            item("name-" + dac.key) {
                var name by remember(dac.key) { mutableStateOf(dac.name) }
                var focused by remember { mutableStateOf(false) }
                BasicTextField(name, { name = it; if (it.isNotBlank()) Dac.update(dac.key) { old -> old.copy(name = it.trim()) } },
                    Modifier.padding(horizontal = Side).fillMaxWidth().onFocusChanged { focused = it.isFocused }
                        .border(2.dp, if (focused) Color.White else palette.field, Capsule()).padding(16.dp),
                    singleLine = true, textStyle = Type.Title.copy(color = palette.text), cursorBrush = SolidColor(palette.accent))
            }
            item("driver-" + dac.key) {
                Choice("Driver", if (device?.key == dac.key) "Connected" else "Disconnected", Dac.way(dac.way).title) {
                    val ways = listOf(0, 1, 3).filter { Dac.way(it).offered }
                    Dac.update(dac.key) { it.copy(way = ways[(ways.indexOf(it.way) + 1) % ways.size]) }
                }
            }
            if (dac.way != 0) item { Switch("Convert unsupported rates", "Use the best available sample rate.", dac.convert) { v -> Dac.update(dac.key) { it.copy(convert = v) } } }
            if (dac.way == 1) item { Switch("Allow fixed level", "Can play at full volume. Lower the amplifier first.", dac.fixed) { v -> Dac.update(dac.key) { it.copy(fixed = v) } } }
            item("remove-" + dac.key) { Choice("Remove " + dac.name, "Forget saved output settings.", "Remove") { Dac.remove(dac.key) } }
        }
        item { Label("Appy Music ${com.halo.music.BuildConfig.VERSION_NAME}", Type.Caption, palette.dim, Modifier.padding(horizontal = Side, vertical = 14.dp)) }
    }
}

@Composable
private fun Choice(title: String, about: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(modifier.padding(horizontal = Side).fillMaxWidth().remote(Round(18.dp), 1.015f, 2.dp, onClick).background(palette.card).padding(horizontal = 20.dp, vertical = 13.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Label(title); Label(about, Type.Callout, palette.dim) }
    Label(value, Type.Body, palette.accent)
}

// ---- The player ----------------------------------------------------------------

@Composable
private fun TvPlayer(song: Song, playing: Boolean, user: UserData, covered: Boolean) {
    val player = HaloApp.get().player
    val mix by player.mix.collectAsState()
    val loading by player.loading.collectAsState()
    val backdrop = rememberLayerBackdrop()
    val first = remember { FocusRequester() }
    var at by remember { mutableFloatStateOf(0f) }
    var place by remember { mutableStateOf("" to "") }
    var held by remember { mutableStateOf(false) }
    // Asked for until it is there: on a slow box the player may not be laid out yet, and without it the remote does nothing.
    LaunchedEffect(covered) { if (!covered) for (i in 1..25) { delay(80); if (held) break; runCatching { first.requestFocus() } } }
    LaunchedEffect(song.id) { while (true) { val p = player.positionMs; val d = player.durationMs.coerceAtLeast(1); at = (p / d.toFloat()).coerceIn(0f, 1f); place = clock(p) to "-" + clock(d - p); delay(250) } }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().recordFor(backdrop, LocalGlass.current.mode != GlassMode.OFF)) { FluidArtwork(song, playing && user.settings.movingBackdrop, Modifier.fillMaxSize()) }
        Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 40.dp), Arrangement.spacedBy(56.dp), Alignment.CenterVertically) {
            Column(Modifier.width(330.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                val scale by animateFloatAsState(if (playing) 1f else 0.88f, spring(0.86f, 190f), label = "cover")
                Box(Modifier.size(270.dp).graphicsLayer { scaleX = scale; scaleY = scale; shadowElevation = 24.dp.toPx(); shape = Round(18.dp); clip = true }) { AnimatedContent(song, transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(420)) }, label = "art") { Cover(it, Artwork.FULL, Modifier.fillMaxSize(), 0.dp, border = false) } }
                Column(Modifier.fillMaxWidth()) {
                    Label(song.title, Type.Title)
                    Label(if (mix != null) "Mixing" else if (loading) "Loading…" else song.artist, Type.Body, palette.dim)
                }
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(6.dp).drawBehind {
                        val r = CornerRadius(size.height / 2)
                        drawRoundRect(Color.White.copy(alpha = 0.25f), cornerRadius = r)
                        drawRoundRect(Color.White.copy(alpha = 0.95f), size = Size(size.width * at, size.height), cornerRadius = r)
                    })
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) { Label(place.first, Type.Caption, palette.dim); Label(place.second, Type.Caption, palette.dim) }
                }
                Row(Modifier.onFocusChanged { held = it.hasFocus }.focusGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val loved = song.id in user.favourites
                    Knob(if (loved) Icons.StarFill else Icons.Star, "Favourite", 42.dp, backdrop) { HaloApp.get().store.toggleFavourite(song.id) }
                    Knob(Icons.Backward, "Previous", 48.dp, backdrop) { player.previous() }
                    Knob(if (playing) Icons.Pause else Icons.Play, if (playing) "Pause" else "Play", 62.dp, backdrop, Modifier.focusRequester(first)) { player.toggle() }
                    Knob(Icons.Forward, "Next", 48.dp, backdrop) { player.next() }
                    Knob(Icons.Automix, "Mix into the next song now", 42.dp, backdrop) { player.mixNow() }
                    Knob(Icons.Ambient, "Ambient Mode", 42.dp, backdrop) { com.halo.music.ui.Ambient.open = true }
                }
            }
            // For reading, not for the remote: the lines would catch every press on the way past.
            Box(Modifier.weight(1f).fillMaxHeight().focusProperties { canFocus = false }) { LyricsPane(song, user.settings) }
        }
    }
}

@Composable
private fun Knob(icon: ImageVector, label: String, size: Dp, backdrop: Backdrop, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.remote(Capsule(), 1.12f, 2.dp, onClick).glass(backdrop, reach = 0.5f).size(size).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, size * 0.44f) }

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
