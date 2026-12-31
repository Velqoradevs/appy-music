package com.halo.music.ui.tv

import com.halo.music.ui.Round
import com.halo.music.account.Feed
import com.halo.music.account.isArtist
import com.halo.music.library.Album
import com.halo.music.player.Repeat
import com.halo.music.ui.Backdrop as PlayerBackdrop
import com.halo.music.ui.CanvasVideo
import com.halo.music.ui.LocalRemote
import com.halo.music.ui.MixAmbient
import com.halo.music.ui.Nav
import com.halo.music.ui.PageData
import com.halo.music.ui.Part
import com.halo.music.ui.RadioPage
import com.halo.music.ui.RemoteArea
import com.halo.music.ui.Route
import com.halo.music.ui.RoutePage
import com.halo.music.ui.SearchPage
import com.halo.music.ui.Sheet
import com.halo.music.ui.Sheets
import com.halo.music.ui.SongKind
import com.halo.music.ui.count
import com.halo.music.ui.freshen
import com.halo.music.ui.mixes
import com.halo.music.ui.openItem
import com.halo.music.ui.pinView
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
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

private enum class TvTab(val title: String, val icon: ImageVector) { HOME("Home", Icons.Home), NEW("New", Icons.New), RADIO("Radio", Icons.Radio), LIBRARY("Library", Icons.Library), SEARCH("Search", Icons.Search), SETTINGS("Settings", Icons.Person) }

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
private fun Modifier.remote(shape: Shape, grow: Float = 1.07f, rim: Dp = 3.dp, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val on by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (on) grow else 1f, spring(0.72f, 420f), label = "focus")
    return graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (on) Modifier.border(rim, palette.text, shape) else Modifier)
        .clip(shape).combinedClickable(source, null, onLongClick = onLong, onClick = onClick)
}

/** Everything a page of the television needs, and the menu a held OK opens for a song. */
private val LocalPage = androidx.compose.runtime.staticCompositionLocalOf<PageData> { error("no page") }
private fun PageData.menu(song: Song) { nav.sheet = Sheet.SongMenu(song) }

/**
 * The app on a television. The tabs, the bar and the player are laid out for a remote; every page opened from
 * them, and every menu, is the phone's own, so whatever the phone can do is here as well.
 */
@Composable
fun TvRoot(nav: Nav, user: UserData, chosen: Settings, onLeave: () -> Unit) {
    val app = HaloApp.get()
    val catalog by app.library.catalog.collectAsState()
    val now by app.player.now.collectAsState()
    val data = PageData(catalog, user, now, nav, chosen)
    var tab by remember { mutableStateOf(TvTab.entries[chosen.startTab.coerceIn(0, TvTab.SEARCH.ordinal)]) }
    val bar = remember { FocusRequester() }
    var onBar by remember { mutableStateOf(true) }
    val first = remember(tab) { First() }
    val backdrop = rememberLayerBackdrop()
    val everything = rememberLayerBackdrop()
    val saved = rememberSaveableStateHolder()
    val deep = nav.stack.size > 1
    val player = nav.playerOpen && now.song != null
    val ambient = com.halo.music.ui.Ambient.open && now.song != null
    val sheet = nav.sheet != null
    val top = !deep && !player && !ambient && !sheet
    BackHandler {
        when {
            nav.sheet != null -> nav.sheet = null
            player -> nav.playerOpen = false
            nav.back() -> Unit
            !onBar -> runCatching { bar.requestFocus() }
            tab != TvTab.HOME -> tab = TvTab.HOME
            else -> onLeave()
        }
    }
    LaunchedEffect(Unit) { delay(120); if (top) runCatching { bar.requestFocus() } }

    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var held by remember { mutableStateOf(false) }
    val base = remember { FocusRequester() }
    // Whatever lay over the tabs has gone and taken the focus with it: back to where the remote was, or else to the bar.
    var was by remember { mutableStateOf(true) }
    LaunchedEffect(top) {
        if (top && !was) { delay(60); runCatching { base.requestFocus() }; delay(120); if (!held) runCatching { bar.requestFocus() } }
        was = top
    }
    // A box's pointer or a touch takes the focus away. The first key after it brings it back, to the bar.
    val keys = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
    LaunchedEffect(keys) { if (keys) { delay(60); if (!held && top) runCatching { bar.requestFocus() } } }

    com.halo.music.ui.AmbientWait(user.settings.ambientAfter > 0 && now.playing && player && !ambient && !sheet, user.settings.ambientAfter)
    CompositionLocalProvider(LocalRemote provides true, LocalPage provides data) {
    // Left to itself, a press with nothing in its way wraps round and lets go of the focus. Here it stays where it is, and Up from the top goes to the bar.
    Box(Modifier.fillMaxSize().background(palette.page).onFocusChanged { held = it.hasFocus }.onPreviewKeyEvent { com.halo.music.ui.Ambient.touched(); false }.onKeyEvent { e ->
        val way = when (e.key) {
            Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
            Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
            Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
            Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
            else -> return@onKeyEvent false
        }
        if (e.type == KeyEventType.KeyDown && !focus.moveFocus(way) && way == androidx.compose.ui.focus.FocusDirection.Up && top && !onBar) runCatching { bar.requestFocus() }
        true
    }) {
        Box(Modifier.fillMaxSize().then(if (sheet && LocalGlass.current.mode != GlassMode.OFF) Modifier.layerBackdrop(everything) else Modifier)) {
        // Under a page or the open player nothing is drawn, and nothing can be reached.
        val shut by rememberUpdatedState(!top)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (player || deep) 0f else 1f }.focusRequester(base).focusProperties { onEnter = { if (shut) cancelFocusChange() } }.focusRestorer().focusGroup()) {
            AnimatedContent(tab, Modifier.fillMaxSize().recordFor(backdrop, LocalGlass.current.mode != GlassMode.OFF).background(palette.page), transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                slideInHorizontally(tween(380, easing = Glide)) { way * it } togetherWith slideOutHorizontally(tween(380, easing = Glide)) { -way * it }
            }, label = "tv") { shown ->
                val mine = remember { first }
                CompositionLocalProvider(LocalFirst provides mine) { saved.SaveableStateProvider(shown.name) {
                    when (shown) {
                        TvTab.HOME -> HomeTab(data)
                        TvTab.NEW -> NewTab(data)
                        TvTab.LIBRARY -> LibraryTab(data)
                        TvTab.SETTINGS -> SettingsTab(data)
                        // These two are the phone's pages whole, with a ring for the remote.
                        TvTab.RADIO -> RemoteArea(top, false, Modifier.fillMaxSize().focusRequester(mine.at), onTop = { runCatching { bar.requestFocus() } }) { RadioPage(data) }
                        TvTab.SEARCH -> RemoteArea(top, false, Modifier.fillMaxSize(), onTop = { runCatching { bar.requestFocus() } }) { CompositionLocalProvider(com.halo.music.ui.LocalLead provides mine.at) { SearchPage(data) } }
                    }
                } }
            }
            TopBar(tab, now.song, backdrop, Modifier.align(Alignment.TopCenter).onFocusChanged { onBar = it.hasFocus }, bar, first.at, { tab = it }) { nav.playerOpen = true }
        }
        // The pages opened from a tab.
        val pages = rememberSaveableStateHolder()
        if (deep) RemoteArea(!player && !ambient && !sheet, true, Modifier.fillMaxSize().graphicsLayer { alpha = if (player) 0f else 1f }.background(palette.page)) {
            AnimatedContent(nav.route, Modifier.fillMaxSize(), transitionSpec = {
                val way = if (nav.forward) 1 else -1
                slideInHorizontally(tween(380, easing = Glide)) { way * it } togetherWith slideOutHorizontally(tween(380, easing = Glide)) { -way * it }
            }, label = "page") { route -> if (route !is Route.Root) pages.SaveableStateProvider("${nav.stack.indexOf(route)}/$route") { RoutePage(route, data) } }
        }
        AnimatedVisibility(player, enter = slideInVertically(spring(1f, 195f)) { it }, exit = slideOutVertically(spring(1f, 260f)) { it }) { now.song?.let { OnArtwork { TvPlayer(it, data, !player || ambient || sheet) } } }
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
        // Menus, over all of it.
        RemoteArea(sheet, true, Modifier.fillMaxSize()) { Sheets(data, everything) }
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
            Box(Modifier.padding(4.dp).graphicsLayer { translationX = at * 102.dp.toPx() }.size(102.dp, 46.dp).clip(androidx.compose.foundation.shape.CircleShape).background(palette.text.copy(alpha = 0.16f)))
            Row(Modifier.padding(4.dp)) {
                TvTab.entries.forEach { t ->
                    val source = remember { MutableInteractionSource() }
                    val on by source.collectIsFocusedAsState()
                    // Resting on a tab for a moment opens it, as on the living room boxes this sits beside.
                    LaunchedEffect(on) { if (on && t != tab) { delay(160); onTab(t) } }
                    Row(Modifier.size(102.dp, 46.dp).then(if (on) Modifier.border(2.dp, palette.text, Capsule()) else Modifier).clip(androidx.compose.foundation.shape.CircleShape).then(if (t == tab) Modifier.focusRequester(bar) else Modifier)
                        .clickable(source, null) { onTab(t) }.semantics { contentDescription = t.title }, Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        Glyph(t.icon, 18.dp, if (t == tab) glass.accent else glass.contentColor)
                        Label(t.title, Type.Callout, if (t == tab) glass.accent else glass.contentColor)
                    }
                }
            }
        }
        if (song != null) Row(Modifier.remote(Capsule(), 1.04f, 2.dp, { HaloApp.get().player.toggle() }, onPlayer).glass(backdrop, reach = 0.85f).height(54.dp).width(210.dp).padding(start = 9.dp, end = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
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

private fun LazyListScope.feedShelves(shelves: List<Shelf>, data: PageData) = shelves.forEachIndexed { i, shelf ->
    item("feed-$i") {
        Row(shelf.title, shelf.items, FeedItem::picture, { it.title }, { it.subtitle }, { it.song?.let(data::menu) }, { isArtist(it.browseId) }) { openItem(it, data) }
    }
}

@Composable
private fun Songs(title: String, songs: List<Song>) { val data = LocalPage.current; Row(title, songs, { it }, { it.title }, { it.artist }, data::menu) { HaloApp.get().player.play(songs, songs.indexOf(it)) } }

@Composable
private fun Albums(title: String, albums: List<Album>) { val data = LocalPage.current; Row(title, albums, { it.songs.first() }, { it.title }, { it.artist }) { data.nav.open(Route.AlbumPage(it.id)) } }

/** What pulling a page down does on a phone. */
@Composable
private fun Refresh(feed: Feed?) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Choice("Refresh", "Looks for new songs and fetches this page again.", if (busy) "One moment…" else "") { if (!busy) scope.launch { busy = true; try { freshen(feed) } finally { busy = false } } }
}

@Composable
private fun HomeTab(data: PageData) {
    val app = HaloApp.get()
    val catalog = data.catalog
    val user = data.user
    val online = user.settings.online
    val session by app.google.session.collectAsState()
    LaunchedEffect(online, session) { if (online) app.homeFeed.refresh() }
    val feed by app.homeFeed.state.collectAsState()
    val update by app.updates.state.collectAsState()
    val recent = remember(catalog, user.history, online) { user.history.mapNotNull { catalog.byId[it] }.filter { online || it.remoteId == null }.take(20) }
    val made = remember(catalog, user.favourites, user.history.firstOrNull(), online) { mixes(catalog, user, online) }
    val artists = remember(catalog, user.plays) { catalog.artists.sortedByDescending { a -> a.songs.sumOf { (user.plays[it.id] ?: 0) * 10 } + a.songs.size }.take(20) }
    Shelves("Home") {
        (update as? com.halo.music.online.Updates.State.Found)?.let { found -> item("update") { Choice("Appy Music ${found.update.version} is out", "Your playlists and settings stay as they are.", "See What Is New") { data.nav.open(Route.SettingsPart(Part.UPDATES)) } } }
        if (made.isNotEmpty()) item("made") { Row("Made for You", made, { it.covers.first() }, { it.title }, { it.reason }) { it.open() } }
        if (recent.isNotEmpty()) item("recent") { Songs("Recently Played", recent) }
        feedShelves(if (online) feed.shelves else emptyList(), data)
        if (catalog.songs.isNotEmpty()) item("here") { Songs("On This TV", catalog.songs.take(40)) }
        if (artists.isNotEmpty()) item("artists") { Row("Artists on This TV", artists, { it.songs.first() }, { it.name }, { "" }, round = { true }) { data.nav.open(Route.ArtistPage(it.name)) } }
        artists.filter { it.albums.size > 1 }.take(2).forEach { a -> item("more-${a.name}") { Albums("More from ${a.name}", a.albums) } }
        if (feed.shelves.isEmpty() && recent.isEmpty() && catalog.songs.isEmpty()) item("none") { Note(if (feed.busy && online) "One moment…" else feed.trouble ?: "Nothing here yet. Turn on YouTube Music in Settings, or connect a USB drive with songs.") }
        item("refresh") { Refresh(app.homeFeed.takeIf { online }) }
    }
}

@Composable
private fun NewTab(data: PageData) {
    val app = HaloApp.get()
    val online = data.user.settings.online
    val session by app.google.session.collectAsState()
    LaunchedEffect(online, session) { if (online) app.newFeed.refresh() }
    val feed by app.newFeed.state.collectAsState()
    val latest = remember(data.catalog) { data.catalog.songs.sortedByDescending { it.addedAt }.take(24) }
    val albums = remember(data.catalog) { data.catalog.albums.sortedByDescending { it.addedAt }.take(24) }
    Shelves("New") {
        if (online) feedShelves(feed.shelves, data)
        if (latest.isNotEmpty()) item("latest") { Songs("New on This TV", latest) }
        if (albums.isNotEmpty()) item("albums") { Albums("New Albums on This TV", albums) }
        if (latest.isEmpty() && (feed.shelves.isEmpty() || !online)) item("none") { Note(if (feed.busy && online) "One moment…" else feed.trouble.takeIf { online } ?: "Nothing here yet.") }
        item("refresh") { Refresh(app.newFeed.takeIf { online }) }
    }
}

private class Place(val title: String, val icon: ImageVector, val route: Route)

@Composable
private fun LibraryTab(data: PageData) {
    val app = HaloApp.get()
    val catalog = data.catalog
    val user = data.user
    val online = user.settings.online
    val session by app.google.session.collectAsState()
    val downloaded by app.downloads.kept.collectAsState()
    val all = remember(catalog) { catalog.songs + catalog.online }
    val places = remember(online, session, catalog.genres.isEmpty()) { buildList {
        add(Place("Playlists", Icons.Playlist, Route.Playlists))
        add(Place("Import From a Link", Icons.Plus, Route.LinkPage()))
        add(Place("Artists", Icons.Person, Route.Artists))
        add(Place("Albums", Icons.Album, Route.Albums))
        add(Place("Songs", Icons.Note, Route.SongsPage(SongKind.ALL)))
        if (online) add(Place("From YT Music", Icons.Play, Route.SongsPage(SongKind.ONLINE)))
        if (online && session != null) add(Place("YT Music Playlists", Icons.Playlist, Route.YouTubePlaylists))
        add(Place("Downloads", Icons.Download, Route.SongsPage(SongKind.DOWNLOADS)))
        add(Place("Favourites", Icons.StarFill, Route.SongsPage(SongKind.FAVOURITES)))
        if (catalog.genres.isNotEmpty()) add(Place("Genres", Icons.Genre, Route.Genres))
        add(Place("Replay", Icons.Repeat, Route.ReplayPage))
    } }
    val pins = remember(catalog, user) { user.pins.mapNotNull { pinView(it, catalog, user) } }
    Shelves("Library") {
        item("places") { Tiles(places) { data.nav.open(it.route) } }
        if (pins.isNotEmpty()) item("pins") { Row("Pinned", pins, { it.cover }, { it.title }, { "" }, round = { it.round }) { data.nav.open(it.route) } }
        val liked = all.filter { it.id in user.favourites }
        val kept = catalog.online.filter { it.id in downloaded }
        val lists = user.playlists.filter { it.songs.any(catalog.byId::containsKey) }
        if (lists.isNotEmpty()) item("lists") { Row("Playlists", lists, { it.songs.firstNotNullOfOrNull(catalog.byId::get) }, { it.name }, { count(it.songs.size, "song") }) { data.nav.open(Route.PlaylistPage(it.id)) } }
        if (liked.isNotEmpty()) item("liked") { Songs("Favourites", liked) }
        if (kept.isNotEmpty()) item("kept") { Songs("Downloads", kept) }
        catalog.albums.sortedByDescending { it.addedAt }.chunked(20).take(4).forEachIndexed { i, albums -> item("albums-$i") { Albums(if (i == 0) "Albums" else "", albums) } }
        if (all.isEmpty()) item("none") { Note("Songs you favourite, download or put in a playlist are kept here.") }
        item("refresh") { Refresh(null) }
    }
}

/** The Library's places, as a row of tiles. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Tiles(places: List<Place>, onPick: (Place) -> Unit) {
    val first = LocalFirst.current
    val leads = remember(first) { first.claim("places") }
    CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides Plain) { LazyRow(Modifier.fillMaxWidth().focusRestorer(), contentPadding = PaddingValues(horizontal = Side, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(places) { i, place ->
            Column((if (leads && i == 0) Modifier.focusRequester(first.at) else Modifier).remote(Round(18.dp), 1.05f) { onPick(place) }.background(palette.card).size(152.dp, 92.dp).padding(14.dp), Arrangement.SpaceBetween) {
                Glyph(place.icon, 26.dp, palette.accent)
                Label(place.title, Type.Callout)
            }
        }
    } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun <T> Row(title: String, things: List<T>, cover: (T) -> Song?, name: (T) -> String, about: (T) -> String, onLong: (T) -> Unit = {}, round: (T) -> Boolean = { false }, onPick: (T) -> Unit) = Column(Arrangement.spacedBy(8.dp)) {
    val first = LocalFirst.current
    val leads = remember(first) { first.claim(title) }
    if (title.isNotEmpty()) Label(title, Type.Title, modifier = Modifier.padding(horizontal = Side))
    // Room around the cards, so the one in focus can grow without being cut.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides Plain) { LazyRow(Modifier.fillMaxWidth().focusRestorer(), contentPadding = PaddingValues(horizontal = Side, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(things) { i, thing ->
            val circle = round(thing)
            Column(Modifier.width(148.dp)) {
                Box(Modifier.size(148.dp).then(if (leads && i == 0) Modifier.focusRequester(first.at) else Modifier).remote(if (circle) androidx.compose.foundation.shape.CircleShape else Round(14.dp), onLong = { onLong(thing) }) { onPick(thing) }) { Cover(cover(thing), Artwork.CARD, Modifier.fillMaxSize(), if (circle) 0.dp else 14.dp, border = !circle) }
                Label(name(thing), Type.Callout, modifier = Modifier.padding(top = 10.dp))
                Label(about(thing), Type.Caption, palette.dim)
            }
        }
    } }
}

@Composable
private fun Column(arrangement: Arrangement.Vertical, content: @Composable () -> Unit) = Column(verticalArrangement = arrangement) { content() }

@Composable
private fun SettingsTab(data: PageData) {
    val app = HaloApp.get()
    val s = data.chosen
    val nav = data.nav
    val context = androidx.compose.ui.platform.LocalContext.current
    val session by app.google.session.collectAsState()
    val dac by Dac.attached.collectAsState()
    val asleep by app.player.sleepAt.collectAsState()
    fun set(change: (Settings) -> Settings) = app.store.settings(change)
    @Composable fun Switch(title: String, about: String, on: Boolean, change: (Boolean) -> Unit) = Choice(title, about, if (on) "On" else "Off") { change(!on) }
    @Composable fun Open(title: String, about: String, route: Route, value: String = "") = Choice(title, about, value) { nav.open(route) }
    @Composable fun Head(title: String) = Label(title, Type.Title, modifier = Modifier.padding(start = Side, end = Side, top = 16.dp, bottom = 4.dp))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 92.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Label("Settings", Type.Hero, modifier = Modifier.padding(horizontal = Side, vertical = 10.dp)) }
        item { Choice("YouTube Music", "Your playlists and home feed. A keyboard makes signing in easier.", if (session == null) "Sign In" else "Sign Out", Modifier.focusRequester(LocalFirst.current.at)) { if (session == null) context.startActivity(android.content.Intent(context, com.halo.music.account.LoginActivity::class.java)) else app.google.signOut() } }
        item { Switch("Local Music Only", "Plays just the songs on this TV and its USB drives, and contacts nothing.", s.localOnly) { v -> set { it.copy(online = !v) } } }
        item { Switch("Automix", "Mixes one song into the next like a DJ.", s.automix) { v -> set { it.copy(automix = v) } } }
        item { Switch("Liquid Glass", "The bar bends the page behind it. Off is lighter for a slower TV.", s.glassMode != 2) { v -> set { it.withGlass(v) } } }
        item { Head("Your App") }
        item { Open("Accounts", "YouTube Music, Spotify, Last.fm and ListenBrainz.", Route.AccountsPage) }
        item { Open("Music Sources", "Lossless add-ons, and music servers of your own.", Route.SourcesPage) }
        item { Open("Replay", "What you have listened to most.", Route.ReplayPage) }
        item { Head("Listening") }
        item { Open("Playback", "Mix length, videos, and what plays when the queue ends.", Route.SettingsPart(Part.PLAYBACK)) }
        item { Open("Sound and Equaliser", "Quality, equaliser, speed, pitch and karaoke.", Route.SoundPage) }
        item { Open("DAC and Output", "USB DACs, each with its own settings.", Route.SettingsPart(Part.DAC), if (Dac.use(s, dac).way == 0) "Off" else "On") }
        item { Open("Lyrics", "Size, timing and where they come from.", Route.SettingsPart(Part.LYRICS)) }
        item { Choice("Sleep Timer", "Music fades out when the time is up.", if (asleep == null) "Off" else "On") { nav.sheet = Sheet.SleepTimer } }
        item { Head("Look and Feel") }
        item { Open("Appearance", "Glass, colours and layout.", Route.SettingsPart(Part.LOOK)) }
        item { Open("Now Playing", "Background, cover and Ambient Mode.", Route.SettingsPart(Part.PLAYER)) }
        item { Open("Performance", "Frame rate, and a switch for each heavy effect.", Route.SettingsPart(Part.PERFORMANCE)) }
        item { Head("Music and Data") }
        item { Open("Music", "What is looked for, and what is left out.", Route.SettingsPart(Part.MUSIC)) }
        item { Open("Data and Storage", "Downloads, streamed songs and the room they take.", Route.SettingsPart(Part.STORAGE)) }
        item { Open("Backup and Proxy", "Playlists, favourites, history and settings in one file.", Route.ConnectionPage) }
        item { Open("Updates and About", "Looks for a newer version.", Route.SettingsPart(Part.UPDATES), com.halo.music.BuildConfig.VERSION_NAME) }
    }
}

@Composable
private fun Choice(title: String, about: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(modifier.padding(horizontal = Side).fillMaxWidth().remote(Round(18.dp), 1.015f, 2.dp, onClick = onClick).background(palette.card).padding(horizontal = 20.dp, vertical = 13.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Label(title); Label(about, Type.Callout, palette.dim) }
    Label(value, Type.Body, palette.accent)
}

// ---- The player ----------------------------------------------------------------

@Composable
private fun TvPlayer(song: Song, data: PageData, covered: Boolean) {
    val player = HaloApp.get().player
    val store = HaloApp.get().store
    val playing = data.now.playing
    val s = data.user.settings
    val mix by player.mix.collectAsState()
    val loading by player.loading.collectAsState()
    val backdrop = rememberLayerBackdrop()
    val first = remember { FocusRequester() }
    val shut by rememberUpdatedState(covered)
    var at by remember { mutableFloatStateOf(0f) }
    var place by remember { mutableStateOf("" to "") }
    var held by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(s.keepAwake) { view.keepScreenOn = s.keepAwake; onDispose { view.keepScreenOn = false } }
    // Asked for until it is there: on a slow box the player may not be laid out yet, and without it the remote does nothing.
    // It is watched after that too, since a song that leaves the queue takes the focus with it.
    LaunchedEffect(covered) { while (!covered) { delay(80); if (!held) runCatching { first.requestFocus() } } }
    LaunchedEffect(song.id) { while (true) { val p = player.positionMs; val d = player.durationMs.coerceAtLeast(1); at = (p / d.toFloat()).coerceIn(0f, 1f); place = clock(p) to "-" + clock(d - p); delay(250) } }
    val canvas by produceState<String?>(null, song.id, s.musicOnly, s.online, s.onlineCanvas, data.user.canvases[song.id]) {
        value = if (s.musicOnly) null else data.user.canvases[song.id] ?: if (s.online && s.onlineCanvas) runCatching { com.halo.music.online.OnlineCanvas.find(song) }.getOrNull() else null
    }
    var live by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().onFocusChanged { held = it.hasFocus }.focusProperties { onEnter = { if (shut) cancelFocusChange() } }.focusGroup()) {
        Box(Modifier.fillMaxSize().recordFor(backdrop, LocalGlass.current.mode != GlassMode.OFF)) {
            PlayerBackdrop(song, data, true)
            mix?.let { m -> if (s.mixAmbient && s.backdrop != 3 && m.to.id != song.id) MixAmbient(m, Modifier.fillMaxSize()) }
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 30.dp), Arrangement.spacedBy(56.dp), Alignment.CenterVertically) {
            Column(Modifier.width(330.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                val scale by animateFloatAsState(if (playing) 1f else 0.88f, spring(0.86f, 190f), label = "cover")
                val record = s.coverShape == 1
                val art: Shape = if (record) androidx.compose.foundation.shape.CircleShape else Round(s.coverCorner.coerceAtMost(40f).dp)
                val turn by produceState(0f, record && playing && !s.reduceMotion) { if (record && playing && !s.reduceMotion) while (true) { com.halo.music.ui.calmFrame(30); value = (value + 0.7f) % 360f } }
                Box(Modifier.size(222.dp).graphicsLayer { scaleX = scale; scaleY = scale; rotationZ = if (record) turn else 0f; shadowElevation = 24.dp.toPx(); shape = art; clip = true }) {
                    AnimatedContent(song, transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(420)) }, label = "art") { Cover(it, Artwork.FULL, Modifier.fillMaxSize(), 0.dp, border = false) }
                    canvas?.let { CanvasVideo(it, playing, Modifier.fillMaxSize()) { on -> live = on } }
                }
                Column(Modifier.fillMaxWidth()) {
                    Label(song.title, Type.Title)
                    Label(mix?.let { "Mixing into ${it.to.title}" } ?: if (loading) "Loading…" else song.artist, Type.Body, palette.dim)
                    if (s.stats) { val stats by produceState("", song) { while (true) { value = player.stats(); delay(1_000) } }; Label(stats, Type.Caption, palette.dim) }
                }
                Seek(at, place) { by -> player.scrubTo((player.positionMs + by).coerceIn(0, (player.durationMs - 1_000).coerceAtLeast(0))) }
                Row(Modifier.focusGroup(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Knob(Icons.Shuffle, if (data.now.shuffle) "Shuffle on" else "Shuffle off", 42.dp, backdrop, on = data.now.shuffle) { player.toggleShuffle() }
                    Knob(Icons.Backward, "Previous", 48.dp, backdrop) { player.previous() }
                    Knob(if (playing) Icons.Pause else Icons.Play, if (playing) "Pause" else "Play", 60.dp, backdrop, Modifier.focusRequester(first)) { player.toggle() }
                    Knob(Icons.Forward, "Next", 48.dp, backdrop) { player.next() }
                    Knob(if (data.now.repeat == Repeat.ONE) Icons.RepeatOne else Icons.Repeat, when (data.now.repeat) { Repeat.OFF -> "Repeat off"; Repeat.ONE -> "Repeat this song"; else -> "Repeat all" }, 42.dp, backdrop, on = data.now.repeat != Repeat.OFF) { player.cycleRepeat() }
                }
                Row(Modifier.focusGroup(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val loved = song.id in data.user.favourites
                    Knob(if (loved) Icons.StarFill else Icons.Star, if (loved) "Remove from Favourites" else "Favourite", 42.dp, backdrop) { store.toggleFavourite(song.id) }
                    Knob(Icons.Automix, "Mix into the next song now", 42.dp, backdrop) { player.mixNow() }
                    Knob(if (queue) Icons.Lyrics else Icons.Queue, if (queue) "Lyrics" else "Queue", 42.dp, backdrop) { queue = !queue }
                    Knob(Icons.Ambient, "Ambient Mode", 42.dp, backdrop) { com.halo.music.ui.Ambient.open = true }
                    Knob(Icons.More, "More", 42.dp, backdrop) { data.nav.sheet = Sheet.SongMenu(song, player = true) }
                }
            }
            if (queue) TvQueue(data, backdrop, Modifier.weight(1f).fillMaxHeight())
            // For reading, not for the remote: the lines would catch every press on the way past.
            else Box(Modifier.weight(1f).fillMaxHeight().focusProperties { canFocus = false }) { LyricsPane(song, s) }
        }
    }
}

/** The timeline. Left and Right go ten seconds back and on, and further the longer they are held. */
@Composable
private fun Seek(at: Float, place: Pair<String, String>, onMove: (Long) -> Unit) {
    var on by remember { mutableStateOf(false) }
    var run by remember { mutableStateOf(0) }
    val high by animateDpAsState(if (on) 11.dp else 6.dp, spring(0.63f, 511f), label = "seek")
    Column(Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }.semantics { contentDescription = "Position" }.onKeyEvent { e ->
        val way = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onKeyEvent false }
        if (e.type == KeyEventType.KeyDown) { onMove(way * if (run++ > 8) 30_000L else 10_000L) } else run = 0
        true
    }.focusable()) {
        Box(Modifier.fillMaxWidth().height(12.dp), Alignment.Center) { Box(Modifier.fillMaxWidth().height(high).drawBehind {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(alpha = 0.25f), cornerRadius = r)
            drawRoundRect(Color.White.copy(alpha = 0.95f), size = Size(size.width * at, size.height), cornerRadius = r)
        }) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
            Label(place.first, Type.Caption, palette.dim)
            if (on) Label("Left or Right to move", Type.Caption, palette.text)
            Label(place.second, Type.Caption, palette.dim)
        }
    }
}

/** What plays next. OK goes to a song, and held it opens the song's menu, which can also move it. */
@Composable
private fun TvQueue(data: PageData, backdrop: Backdrop, modifier: Modifier) {
    val player = HaloApp.get().player
    val store = HaloApp.get().store
    val s = data.user.settings
    val next = remember(data.now.queue, data.now.index) { data.now.queue.drop(data.now.index + 1) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Label("Playing Next", Type.Title, modifier = Modifier.weight(1f))
            Knob(Icons.Infinity, if (s.autoplay) "Autoplay on" else "Autoplay off", 42.dp, backdrop, on = s.autoplay) { store.settings { it.copy(autoplay = !it.autoplay) } }
            Knob(Icons.Automix, if (s.automix) "Automix on" else "Automix off", 42.dp, backdrop, on = s.automix) { store.settings { it.copy(automix = !it.automix) } }
        }
        if (next.isEmpty()) Label("Nothing after this song.", Type.Body, palette.dim, Modifier.padding(vertical = 10.dp))
        else Label("Hold OK on a song to move or remove it.", Type.Caption, palette.dim, Modifier.padding(bottom = 6.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp)) {
            itemsIndexed(next, key = { _, q -> q.uid }) { _, item ->
                Row(Modifier.fillMaxWidth().remote(Round(14.dp), 1.01f, 2.dp, { data.nav.sheet = Sheet.SongMenu(item.song, queueUid = item.uid) }) { player.jumpTo(item.uid) }.padding(horizontal = 10.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Cover(item.song, Artwork.THUMB, Modifier.size(46.dp), 8.dp)
                    Column(Modifier.weight(1f)) { Label(item.song.title); Label(item.song.artist, Type.Callout, palette.dim) }
                    if (item.song.durationMs > 0) Label(clock(item.song.durationMs), Type.Callout, palette.dim)
                }
            }
        }
    }
}

@Composable
private fun Knob(icon: ImageVector, label: String, size: Dp, backdrop: Backdrop, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) =
    Box(modifier.remote(Capsule(), 1.12f, 2.dp, onClick = onClick).glass(backdrop, reach = 0.5f).then(if (on) Modifier.background(Color.White.copy(alpha = 0.88f)) else Modifier).size(size).semantics { contentDescription = label }, Alignment.Center) { Glyph(icon, size * 0.44f, if (on) Color(0xFF26262A) else palette.text) }

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
