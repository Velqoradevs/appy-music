package com.halo.music.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row as BaseRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.music.HaloApp
import com.halo.music.glass.GlassButton
import com.halo.music.glass.GlassMode
import com.halo.music.glass.LocalGlass
import com.halo.music.glass.recordFor
import com.halo.music.glass.blurEdge
import com.halo.music.library.Album
import com.halo.music.library.Artist
import com.halo.music.library.Artwork
import com.halo.music.library.Catalog
import com.halo.music.library.GlassLook
import com.halo.music.library.Playlist
import com.halo.music.library.Song
import com.halo.music.library.SongOrder
import com.halo.music.library.UserData
import com.halo.music.library.rememberCoverColors
import com.halo.music.player.NowPlaying
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch
import com.halo.music.online.combined
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Room under every page for the mini player and the tab bar. */
val DockSpace = 176.dp

/** [chosen] is what the listener set; [user]'s settings are that, less what Auto Optimise is leaving out. */
class PageData(val catalog: Catalog, val user: UserData, val now: NowPlaying, val nav: Nav, val chosen: com.halo.music.library.Settings)

@Composable
private fun topInset() = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/** A root page: the big title scrolls with the list, and one glass button floats over it. */
@Composable
internal fun RootPage(title: String, data: PageData, corner: ImageVector = Icons.More, onRefresh: (suspend () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val backdrop = rememberLayerBackdrop()
    val page = palette.page
    val list = rememberLazyListState()
    val away = rememberScrolledAway(list, 58.dp)
    val scrolled by remember { derivedStateOf { away() > 0f } }
    val pull = rememberPull(onRefresh)
    val top = topInset()
    val remote = LocalRemote.current
    Box(Modifier.fillMaxSize().pulled(pull)) {
        LazyColumn(
            Modifier.fillMaxSize().recordFor(backdrop, LocalGlass.current.mode != GlassMode.OFF).background(page).followPull(pull), list,
            contentPadding = if (remote) PaddingValues(start = RemoteSide, end = RemoteSide, top = 84.dp, bottom = 90.dp) else PaddingValues(top = topInset() + 14.dp, bottom = DockSpace),
        ) {
            item(key = "title") { HeroTitle(title, away, Modifier.padding(start = 20.dp, top = 8.dp, bottom = 10.dp, end = 126.dp)) }
            MovingScope(this, list, across = false, from = top + 44.dp, next = 1).content()
            if (remote && onRefresh != null) item("refresh") { RefreshRow(onRefresh) }
        }
        // On a television the bar is at the top instead, and has the menu's places in it.
        if (remote) return@Box
        if (scrolled) TopBlur(backdrop, page, 64.dp) { away() }
        if (scrolled) BarTitle(title, { away() * 1.7f - 0.7f }, Modifier.align(Alignment.TopCenter).padding(top = top + 16.dp, start = 126.dp, end = 126.dp).height(42.dp))
        PullDrop(pull, backdrop, top + 14.dp)
        Row(Modifier.align(Alignment.TopEnd).padding(top = top + 16.dp, end = 20.dp), Arrangement.spacedBy(10.dp)) {
            RoundGlass(Icons.Menu, "Menu", backdrop) { data.nav.drawerOpen = true }
            RoundGlass(corner, "Settings", backdrop) { data.nav.open(Route.SettingsPage) }
        }
    }
}

/** What scrolls under the top of a page goes soft there. */
@Composable
private fun TopBlur(backdrop: Backdrop, page: Color, below: androidx.compose.ui.unit.Dp, shown: () -> Float = { 1f }) {
    if (LocalBlurEdges.current) Box(Modifier.graphicsLayer { alpha = shown().coerceIn(0f, 1f) }.fillMaxWidth().height(topInset() + below).blurEdge(backdrop, page, atTop = true))
    else Box(Modifier.graphicsLayer { alpha = shown().coerceIn(0f, 1f) }.fillMaxWidth().height(topInset() + below).background(Brush.verticalGradient(0f to page, 0.7f to page.copy(alpha = 0.92f), 1f to page.copy(alpha = 0f))))
}

@Composable
fun RoundGlass(icon: ImageVector, label: String, backdrop: Backdrop, modifier: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit) {
    val p = palette
    GlassButton(label, backdrop, onClick, modifier.size(42.dp), tint = if (active) p.text.copy(alpha = 0.86f) else null) {
        SwapGlyph(icon, 20.dp, if (active) p.page else p.text)
    }
}

/** A pushed page: back on the left, whatever it needs on the right. */
@Composable
internal fun InnerPage(
    title: String, data: PageData, background: Color = palette.page,
    actions: @Composable RowScope.(Backdrop) -> Unit = {},
    showTitle: Boolean = true,
    list: LazyListState = rememberLazyListState(),
    onRefresh: (suspend () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    // With a title of its own in the page, the one in the bar waits until that has gone under it.
    val away = rememberScrolledAway(list, 90.dp, 250.dp)
    val scrolled by remember(away) { derivedStateOf { away() > 0f } }
    val pull = rememberPull(onRefresh)
    val top = topInset()
    val remote = LocalRemote.current
    // The keyboard pushes the page up, so the field being typed in is never under it.
    Box(Modifier.fillMaxSize().imePadding().pulled(pull)) {
        LazyColumn(
            Modifier.fillMaxSize().recordFor(backdrop, LocalGlass.current.mode != GlassMode.OFF).background(background).followPull(pull), list,
            contentPadding = if (remote) PaddingValues(start = RemoteSide, end = RemoteSide, top = if (showTitle) 84.dp else 0.dp, bottom = 90.dp) else PaddingValues(top = if (showTitle) topInset() + 68.dp else 0.dp, bottom = DockSpace),
        ) {
            MovingScope(this, list, across = false, from = top + 46.dp).content()
            if (remote && onRefresh != null) item("refresh") { RefreshRow(onRefresh) }
        }
        if (showTitle || scrolled) TopBlur(backdrop, background, 84.dp) { if (showTitle) 1f else away() }
        PullDrop(pull, backdrop, top + 14.dp)
        Row(
            Modifier.fillMaxWidth().padding(top = topInset() + if (remote) 20.dp else 10.dp, start = if (remote) RemoteSide else 16.dp, end = if (remote) RemoteSide else 16.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically,
        ) {
            // A remote has a Back key of its own.
            if (remote) Spacer(Modifier.size(42.dp)) else RoundGlass(Icons.Back, "Back", backdrop) { data.nav.back() }
            if (showTitle) Label(title, if (remote) Type.Title else Type.Headline, modifier = Modifier.weight(1f).padding(horizontal = 12.dp), align = TextAlign.Center)
            else if (scrolled) BarTitle(title, away, Modifier.weight(1f).padding(horizontal = 12.dp))
            else if (remote) Spacer(Modifier.weight(1f))
            Row(Modifier.widthIn(min = 42.dp), Arrangement.spacedBy(10.dp, Alignment.End)) { actions(backdrop) }
        }
    }
}

/** What pulling the page down does on a phone. */
@Composable
private fun RefreshRow(refresh: suspend () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(vertical = 26.dp), Alignment.Center) {
        Pill(if (busy) "One moment…" else "Refresh", Icons.Repeat, color = palette.text) { if (!busy) scope.launch { busy = true; try { refresh() } finally { busy = false } } }
    }
}

@Composable
private fun Row(
    modifier: Modifier, arrangement: Arrangement.Horizontal = Arrangement.Start,
    alignment: Alignment.Vertical = Alignment.CenterVertically, content: @Composable RowScope.() -> Unit,
) = BaseRow(modifier, arrangement, alignment, content)

internal fun LazyListScope.songRows(songs: List<Song>, data: PageData, playlist: Long? = null, numbered: Boolean = false, subtitle: (Song) -> String? = { it.artist }) {
    itemsIndexed(songs, key = { i, s -> "song-$i-${s.id}" }) { index, song ->
        SongRow(
            song,
            onClick = { play(songs, index) },
            onMore = { data.nav.sheet = Sheet.SongMenu(song, playlist = playlist) },
            current = data.now.song?.id == song.id, playing = data.now.playing,
            number = if (numbered) song.track % 1000 else null, subtitle = subtitle(song),
        )
    }
}

/** The songs of a list of the listener's own, each with a handle to put it elsewhere. */
private fun LazyListScope.sortRows(order: Reorder<Song>, paper: Color, data: PageData, playlist: Long) {
    val moving = this as? MovingScope
    val first = moving?.skip(order.items.size) ?: 0
    // Straight into the real list: a lifted row has to lie over its neighbours, which it could not from inside a wrapper.
    (moving?.plain ?: this).itemsIndexed(order.items, key = { _, s -> sortKey(s) }) { index, song ->
        SortRow(order, sortKey(song), paper) {
            SongRow(song, { play(order.items, index) }, { data.nav.sheet = Sheet.SongMenu(song, playlist = playlist) },
                if (moving != null && !order.lifted(sortKey(song))) Modifier.scrollLinked(moving.list, { first + index }, false, moving.from) else Modifier,
                current = data.now.song?.id == song.id, playing = data.now.playing) { SortHandle(order, sortKey(song), song.title) }
        }
    }
}

private fun sortKey(song: Song): Any = "sort-${song.id}"

/** An item with movement of its own, left out of what the page does to the rest. */
internal fun LazyListScope.still(key: String, content: @Composable () -> Unit) { val moving = this as? MovingScope; moving?.skip(1); (moving?.plain ?: this).item(key) { content() } }

/** What pulling a page down does: YouTube Music's part of it is fetched again, or else the phone is looked through. */
internal suspend fun freshen(feed: com.halo.music.account.Feed?) {
    if (feed == null) return HaloApp.get().library.rescan()
    feed.again()?.let { android.widget.Toast.makeText(HaloApp.get(), it, android.widget.Toast.LENGTH_SHORT).show() }
}

@Composable
internal fun AlbumShelf(albums: List<Album>, data: PageData) {
    ShelfRow {
        itemsIndexed(albums, key = { _, it -> it.id }) { index, album ->
            CoverCard(album.songs.first(), album.title, album.artist, Modifier.appear(index).width(158.dp)) { data.nav.open(Route.AlbumPage(album.id)) }
        }
    }
}

// ---- Home ------------------------------------------------------------------

@Composable
internal fun EmptyLibrary(loaded: Boolean, data: PageData) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!loaded) { PlayingBars(true, palette.dim, Modifier.size(34.dp, 26.dp)); return }
        Glyph(Icons.Note, 52.dp, palette.dim)
        Spacer(Modifier.height(18.dp))
        Label(said("No music on this phone yet"), Type.Title, align = TextAlign.Center, lines = 2)
        Spacer(Modifier.height(8.dp))
        val home = androidx.compose.ui.platform.LocalContext.current as? com.halo.music.MainActivity
        if (home?.allowed == false) {
            Label("Let Appy Music see your audio files to play them here.", Type.Body, palette.dim, lines = 4, align = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Pill("Allow", null) { home.requestAccess() }
        } else {
            Label("Copy songs into the Music or Download folder. They show up here on their own.", Type.Body, palette.dim, lines = 4, align = TextAlign.Center)
            if (!data.chosen.online) {
                Spacer(Modifier.height(22.dp))
                Pill("Turn On YouTube Music", null) { HaloApp.get().store.settings { it.copy(online = true) } }
            }
            Spacer(Modifier.height(22.dp))
            Pill("Scan Again", null) { HaloApp.get().library.refresh() }
        }
    }
}

@Composable
fun Pill(text: String, icon: ImageVector?, modifier: Modifier = Modifier, color: Color = palette.accent, background: Color = palette.field, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).press(onClick = onClick).clip(androidx.compose.foundation.shape.CircleShape).background(background).sheen().padding(horizontal = 24.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Glyph(icon, 18.dp, color)
        Label(text, Type.Headline, color)
    }
}

// ---- New -------------------------------------------------------------------

@Composable
fun NewPage(data: PageData) {
    val albums = remember(data.catalog) { data.catalog.albums.sortedByDescending { it.addedAt } }
    val latest = remember(data.catalog) { data.catalog.songs.sortedByDescending { it.addedAt }.take(24) }
    val online = data.user.settings.online
    val feed by HaloApp.get().newFeed.state.collectAsState()
    val session by HaloApp.get().google.session.collectAsState()
    androidx.compose.runtime.LaunchedEffect(online, session) { if (online) HaloApp.get().newFeed.refresh() }
    RootPage("New", data, onRefresh = { freshen(HaloApp.get().newFeed.takeIf { online }) }) {
        if (online) {
            val first = feed.shelves.firstOrNull { it.items.first().song == null }
            if (first == null && feed.busy) { item("waiting") { Skeleton() }; return@RootPage }
            if (first != null) item("released") {
                val fresh = first.items.take(10)
                HorizontalPager(rememberPagerState { fresh.size }, contentPadding = PaddingValues(start = 20.dp, end = 44.dp), pageSpacing = 12.dp) { page ->
                    val it = fresh[page]
                    Column(Modifier.press { openItem(it, data) }) {
                        Label("NEW RELEASE", Type.Overline, palette.dim)
                        Label(it.title, Type.Title)
                        Label(it.subtitle, Type.Title, palette.dim)
                        Spacer(Modifier.height(8.dp))
                        Cover(it.picture(), Artwork.FULL, Modifier.fillMaxWidth().aspectRatio(1.1f), 12.dp)
                    }
                }
            }
            feedShelves(feed.shelves.map { if (it === first) com.halo.music.account.Shelf("More New Music", it.items.drop(10)) else it }.filter { it.items.isNotEmpty() }, feed, data) { HaloApp.get().newFeed.refresh(now = true) }
            if (data.catalog.songs.isEmpty()) return@RootPage
            item("phone") { SectionTitle("New on This Phone", { data.nav.open(Route.SongsPage(SongKind.ADDED)) }) }
        } else if (data.catalog.songs.isEmpty()) { item { EmptyLibrary(data.catalog.loaded, data) }; return@RootPage }
        item("hero") {
            val hero = albums.take(8)
            val pager = rememberPagerState { hero.size }
            HorizontalPager(pager, contentPadding = PaddingValues(start = 20.dp, end = 44.dp), pageSpacing = 12.dp) { page ->
                val album = hero[page]
                Column(Modifier.press { data.nav.open(Route.AlbumPage(album.id)) }) {
                    Label(if (album.songs.size > 3) "ADDED ALBUM" else "ADDED SONG", Type.Overline, palette.dim)
                    Label(album.title, Type.Title)
                    Label(album.artist, Type.Title, palette.dim)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().aspectRatio(1.32f)) {
                        Cover(album.songs.first(), Artwork.FULL, Modifier.fillMaxSize(), 12.dp)
                        Box(Modifier.fillMaxSize().clip(Round(12.dp)).background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
                        Label("${count(album.songs.size, "song")}, ${album.songs.sumOf { it.durationMs }.asClock()}", Type.Callout, Color.White, Modifier.align(Alignment.BottomStart).padding(14.dp))
                    }
                }
            }
        }
        item("latest") {
            Column {
                SectionTitle("Latest Songs", { data.nav.open(Route.SongsPage(SongKind.ADDED)) })
                val columns = latest.chunked(4)
                val pager = rememberPagerState { columns.size }
                HorizontalPager(pager, contentPadding = PaddingValues(end = 40.dp), pageSize = PageSize.Fill, verticalAlignment = Alignment.Top) { page ->
                    Column {
                        columns[page].forEachIndexed { row, song ->
                            SongRow(song, { play(latest, page * 4 + row) }, { data.nav.sheet = Sheet.SongMenu(song) },
                                current = data.now.song?.id == song.id, playing = data.now.playing, line = row < columns[page].lastIndex)
                        }
                    }
                }
            }
        }
        item("albums") {
            Column {
                SectionTitle("Newest Albums", { data.nav.open(Route.Albums) })
                AlbumShelf(albums.take(14), data)
            }
        }
    }
}

// ---- Radio -----------------------------------------------------------------

private class Station(val title: String, val about: String, val songs: List<Song>, val start: () -> Unit = { play(songs, shuffle = true) })

/** Endless shuffles built from what is on the phone; Automix runs them together. */
@Composable
fun RadioPage(data: PageData) {
    val analyzer = HaloApp.get().analyzer
    val measured by analyzer.version.collectAsState()
    val catalog = data.catalog
    val online = data.user.settings.online
    val feed by HaloApp.get().homeFeed.state.collectAsState()
    androidx.compose.runtime.LaunchedEffect(online) { if (online) HaloApp.get().homeFeed.refresh() }
    val stations = remember(catalog, measured / 8, online, feed, data.user.history.firstOrNull()) {
        buildList {
            // One tap starts a song, and YouTube Music keeps going with others like it.
            if (online) {
                val played = data.user.history.mapNotNull { catalog.byId[it] }.distinctBy { it.artist }.take(8).map { "Because you played it" to it }
                val fresh = feed.shelves.flatMap { shelf -> shelf.items.mapNotNull { it.song }.map { shelf.title to it } }.distinctBy { it.second.artist }.take(14)
                (played + fresh).distinctBy { it.second.artist.substringBefore(',').trim().lowercase() }.forEach { (why, song) -> add(Station("${song.artist.substringBefore(',')} Station", why, listOf(song)) { HaloApp.get().player.radio(song) }) }
            }
            if (catalog.songs.isNotEmpty()) add(Station("Your Station", "Everything you have, mixed", catalog.songs))
            // Tempo is only known for measured songs, so these grow as Automix works through the library.
            val tempo = catalog.songs.mapNotNull { s -> analyzer.analysisFor(s).takeIf { it.isUsable }?.let { s to it.bpm } }
            listOf(Triple("Slow Burn", "Under 95 BPM", 40.0..95.0), Triple("Steady Groove", "95 to 118 BPM", 95.0..118.0), Triple("Full Speed", "Over 118 BPM", 118.0..220.0))
                .forEach { (title, about, range) ->
                    val songs = tempo.filter { it.second in range }.map { it.first }
                    if (songs.size >= 3) add(Station(title, about, songs))
                }
            catalog.genres.entries.sortedByDescending { it.value.size }.take(6).forEach { (g, s) -> if (s.size >= 3) add(Station("$g Radio", count(s.size, "song"), s)) }
            catalog.songs.filter { it.year > 1900 }.groupBy { it.year / 10 * 10 }.toSortedMap(reverseOrder()).forEach { (d, s) -> if (s.size >= 3) add(Station("${d}s Radio", count(s.size, "song"), s)) }
            catalog.artists.sortedByDescending { it.songs.size }.take(8).forEach { if (it.songs.size >= 3) add(Station("${it.name} Radio", "And more like it", it.songs)) }
        }
    }
    RootPage("Radio", data, onRefresh = { freshen(HaloApp.get().homeFeed.takeIf { online }) }) {
        if (stations.isEmpty()) { item { if (online && feed.busy) Skeleton(short = true) else EmptyLibrary(catalog.loaded, data) }; return@RootPage }
        stations.firstOrNull()?.let { first ->
            item("yours") {
                val colors by rememberCoverColors(data.now.song ?: first.songs.first())
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().press { first.start() }
                        .clip(Round(18.dp)).background(Brush.linearGradient(listOf(colors.vivid, colors.base))).padding(20.dp),
                ) {
                    Glyph(Icons.Radio, 34.dp, Color.White)
                    Spacer(Modifier.height(54.dp))
                    Label(first.title, Type.Hero, Color.White)
                    Label(first.about, Type.Body, Color.White.copy(alpha = 0.75f))
                }
            }
        }
        item("heading") { SectionTitle("Stations") }
        itemsIndexed(stations.drop(1), key = { i, it -> "$i ${it.title}" }) { _, station ->
            Row(Modifier.fillMaxWidth().press { station.start() }.padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp)) {
                Cover(station.songs.first(), Artwork.THUMB, Modifier.size(64.dp), 10.dp)
                Column(Modifier.weight(1f)) {
                    Label(station.title, Type.Headline)
                    Label(station.about, Type.Callout, palette.dim)
                }
                Box(Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(palette.field), Alignment.Center) { Glyph(Icons.Play, 14.dp, palette.accent) }
            }
        }
    }
}

// ---- Library -----------------------------------------------------------------

@Composable
private fun Category(icon: ImageVector, title: String, onClick: () -> Unit) {
    val line = palette.line
    Row(Modifier.fillMaxWidth().clickable(null, null, onClick = onClick).padding(horizontal = 20.dp), Arrangement.spacedBy(16.dp)) {
        Glyph(icon, 24.dp, palette.accent)
        Column(Modifier.weight(1f)) {
            Row(Modifier.height(52.dp).fillMaxWidth(), Arrangement.SpaceBetween) {
                Label(title, Type.Title.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal))
                Glyph(Icons.Chevron, 14.dp, palette.dim)
            }
            Box(Modifier.fillMaxWidth().height(0.7.dp).background(line))
        }
    }
}

internal class PinView(val title: String, val cover: Song?, val round: Boolean, val route: Route)

internal fun pinView(pin: String, catalog: Catalog, user: UserData): PinView? {
    val id = pin.substringAfter(':')
    return when (pin.substringBefore(':')) {
        "album" -> catalog.albumById[id.toLong()]?.let { PinView(it.title, it.songs.first(), false, Route.AlbumPage(it.id)) }
        "artist" -> catalog.artistByName[id]?.let { PinView(it.name, it.songs.first(), true, Route.ArtistPage(it.name)) }
        "playlist" -> user.playlists.find { it.id == id.toLong() }?.let { PinView(it.name, it.songs.firstNotNullOfOrNull(catalog.byId::get), false, Route.PlaylistPage(it.id)) }
        else -> null
    }
}

@Composable
fun LibraryPage(data: PageData) {
    val nav = data.nav
    val recent = remember(data.catalog) { data.catalog.albums.sortedByDescending { it.addedAt }.take(40) }
    val pins = remember(data.catalog, data.user) { data.user.pins.mapNotNull { pinView(it, data.catalog, data.user) } }
    RootPage("Library", data, onRefresh = { freshen(null) }) {
        if (pins.isNotEmpty()) item("pins") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
                pins.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                        row.forEach { pin -> CoverCard(pin.cover, pin.title, "", Modifier.weight(1f), pin.round) { nav.open(pin.route) } }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        item("categories") {
            Column {
                Category(Icons.Playlist, "Playlists") { nav.open(Route.Playlists) }
                Category(Icons.Person, "Artists") { nav.open(Route.Artists) }
                Category(Icons.Album, "Albums") { nav.open(Route.Albums) }
                Category(Icons.Note, "Songs") { nav.open(Route.SongsPage(SongKind.ALL)) }
                if (data.user.settings.online) Category(Icons.Play, "From YT Music") { nav.open(Route.SongsPage(SongKind.ONLINE)) }
                if (data.user.settings.online && HaloApp.get().google.session.collectAsState().value != null) Category(Icons.Playlist, "YT Music Playlists") { nav.open(Route.YouTubePlaylists) }
                Category(Icons.Plus, "Downloads") { nav.open(Route.SongsPage(SongKind.DOWNLOADS)) }
                Category(Icons.StarFill, "Favourites") { nav.open(Route.SongsPage(SongKind.FAVOURITES)) }
                if (data.catalog.genres.isNotEmpty()) Category(Icons.Genre, "Genres") { nav.open(Route.Genres) }
            }
        }
        if (recent.isEmpty()) item { EmptyLibrary(data.catalog.loaded, data) }
        else {
            item("added") { SectionTitle("Recently Added") }
            albumGrid(recent, data)
        }
    }
}

private fun LazyListScope.albumGrid(albums: List<Album>, data: PageData, wide: Boolean = false) {
    // A television has room for two more in a row.
    val across = data.user.settings.gridColumns + if (wide) 2 else 0
    itemsIndexed(albums.chunked(across), key = { _, row -> "grid-${row.first().id}" }) { index, row ->
        Row(Modifier.appear(index).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(if (across > 2) 12.dp else 16.dp), Alignment.Top) {
            row.forEach { album -> CoverCard(album.songs.first(), album.title, album.artist, Modifier.weight(1f)) { data.nav.open(Route.AlbumPage(album.id)) } }
            repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun AlbumsPage(data: PageData) { val wide = LocalRemote.current; InnerPage("Albums", data) { albumGrid(data.catalog.albums, data, wide) } }

@Composable
fun ArtistsPage(data: PageData) = InnerPage("Artists", data) {
    items(data.catalog.artists, key = { it.name }) { artist ->
        Row(Modifier.fillMaxWidth().clickable(null, null) { data.nav.open(Route.ArtistPage(artist.name)) }.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp)) {
            Cover(artist.songs.first(), Artwork.THUMB, Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape), 0.dp, false)
            Column(Modifier.weight(1f)) {
                Label(artist.name)
                Label(count(artist.songs.size, "song"), Type.Callout, palette.dim)
            }
            Glyph(Icons.Chevron, 14.dp, palette.dim)
        }
    }
}

@Composable
fun GenresPage(data: PageData) = InnerPage("Genres", data) {
    item { Column { data.catalog.genres.forEach { (name, _) -> Category(Icons.Genre, name) { data.nav.open(Route.GenrePage(name)) } } } }
}

@Composable
fun PlaylistsPage(data: PageData) = InnerPage("Playlists", data, actions = { RoundGlass(Icons.Plus, "New playlist", it) { data.nav.sheet = Sheet.NamePlaylist(emptyList()) } }) {
    item("new") {
        Row(Modifier.fillMaxWidth().press { data.nav.sheet = Sheet.NamePlaylist(emptyList()) }.padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(72.dp).clip(Round(10.dp)).background(palette.field), Alignment.Center) { Glyph(Icons.Plus, 26.dp, palette.accent) }
            Label("New Playlist", Type.Body, palette.accent)
        }
    }
    item("link") {
        Row(Modifier.fillMaxWidth().press { data.nav.open(Route.LinkPage()) }.padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(72.dp).clip(Round(10.dp)).background(palette.field), Alignment.Center) { Glyph(Icons.Playlist, 26.dp, palette.accent) }
            Column(Modifier.weight(1f)) {
                Label("Import From a Link", Type.Body, palette.accent)
                Label("Spotify, Apple, Amazon, YouTube and more", Type.Callout, palette.dim)
            }
        }
    }
    items(data.user.playlists, key = { it.id }) { list ->
        PlaylistRow(list, data.catalog) { data.nav.open(Route.PlaylistPage(list.id)) }
    }
}

@Composable
fun PlaylistRow(list: Playlist, catalog: Catalog, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onClick = onClick).padding(horizontal = 20.dp, vertical = 7.dp), Arrangement.spacedBy(14.dp)) {
        Cover(list.songs.firstNotNullOfOrNull(catalog.byId::get), Artwork.THUMB, Modifier.size(72.dp), 10.dp)
        Column(Modifier.weight(1f)) {
            Label(list.name)
            Label(count(list.songs.size, "song"), Type.Callout, palette.dim)
        }
        Glyph(Icons.Chevron, 14.dp, palette.dim)
    }
}

@Composable
private fun PlayShuffle(songs: List<Song>, color: Color = palette.accent, background: Color = palette.field, download: Boolean = false) = Column {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp)) {
        Pill("Play", Icons.Play, Modifier.weight(1f), color, background) { play(songs) }
        Pill("Shuffle", Icons.Shuffle, Modifier.weight(1f), color, background) { play(songs, shuffle = true) }
    }
    if (download) DownloadPill(songs, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), color, background)
}

@Composable
fun SongsPage(kind: SongKind, data: PageData) {
    val catalog = data.catalog
    val user = data.user
    val downloads = HaloApp.get().downloads
    val kept by downloads.kept.collectAsState()
    val order = SongOrder.fromKey(user.settings.songsSort)
    val descending = user.settings.songsDescending
    val songs = remember(kind, catalog, user.favourites, user.history, kept, order, descending) {
        when (kind) {
            SongKind.ALL -> order.sorted(catalog.songs, descending)
            SongKind.ONLINE -> catalog.online
            SongKind.DOWNLOADS -> catalog.online.filter { it.id in kept }
            SongKind.FAVOURITES -> (catalog.songs + catalog.online).filter { it.id in user.favourites }
            SongKind.RECENT -> user.history.mapNotNull(catalog.byId::get)
            SongKind.ADDED -> catalog.songs.sortedByDescending { it.addedAt }
            SongKind.HEAVY -> user.plays.entries.sortedByDescending { it.value }.mapNotNull { catalog.byId[it.key] }
        }
    }
    InnerPage(kind.title, data) {
        if (kind == SongKind.DOWNLOADS) item("coming") { ComingDown() }
        if (songs.isEmpty()) item {
            Label(said(if (kind == SongKind.FAVOURITES) "Tap the star on a song to keep it here." else if (kind == SongKind.DOWNLOADS) "Tap Download on a playlist or album, or in any song's menu. It then plays with no internet." else "Nothing here yet."), Type.Body, palette.dim,
                Modifier.fillMaxWidth().padding(40.dp), 3, TextAlign.Center)
        } else {
            if (kind == SongKind.ALL) item("songs-sort") {
                val store = HaloApp.get().store
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Label("Sort by", Type.Callout, palette.dim)
                        Label(if (descending) "Descending" else "Ascending", Type.Callout, palette.accent,
                            Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                store.settings { it.copy(songsDescending = !it.songsDescending) }
                            }.padding(vertical = 12.dp))
                    }
                    GlassChoice(SongOrder.entries.map { it.ordinal to it.label }, order.ordinal) { index ->
                        val selected = SongOrder.entries[index]
                        store.settings { it.copy(songsSort = selected.key) }
                    }
                }
            }
            item("play") { PlayShuffle(songs, download = kind == SongKind.FAVOURITES || kind == SongKind.ONLINE) }
            songRows(songs, data)
        }
    }
}

/** What is still on its way, and how much room the downloads take. */
@Composable
private fun ComingDown() {
    val app = HaloApp.get()
    val state by app.downloads.state.collectAsState()
    val kept by app.downloads.kept.collectAsState()
    val bytes by androidx.compose.runtime.produceState(0L, kept) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.youtube.keptBytes() } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        if (state.busy) Row(Modifier.fillMaxWidth().clip(Round(18.dp)).background(palette.card).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Label(state.trouble ?: "Downloading ${state.done + state.failed + 1} of ${state.total}", Type.Callout)
                state.now?.let { Label(it.title, Type.Caption, palette.dim) }
                val share by androidx.compose.animation.core.animateFloatAsState((state.done + state.failed).toFloat() / state.total.coerceAtLeast(1), label = "share")
                val rail = palette.field
                val fill = palette.accent
                Box(Modifier.fillMaxWidth().height(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(rail).drawBehind { drawRect(fill, size = androidx.compose.ui.geometry.Size(size.width * share, size.height)) })
            }
            Pill("Stop", null, color = palette.text) { app.downloads.stop() }
        } else state.trouble?.let { Label(it, Type.Callout, palette.dim, Modifier.padding(vertical = 4.dp), lines = 2) }
        if (kept.isNotEmpty()) Label("${count(kept.size, "song")}, ${bytes / 1_048_576} MB. Plays with no internet.", Type.Caption, palette.dim, Modifier.padding(top = 8.dp))
    }
}

@Composable
fun GenrePage(name: String, data: PageData) {
    val songs = data.catalog.genres[name].orEmpty()
    InnerPage(name, data) {
        item("play") { PlayShuffle(songs) }
        songRows(songs, data)
    }
}

// ---- Album, playlist and artist ------------------------------------------------

/** Album and playlist share a page: cover, names, two buttons, songs, on the cover's own colour. */
@Composable
private fun RecordPage(
    title: String, subtitle: String, detail: String, songs: List<Song>, data: PageData, pin: String,
    numbered: Boolean, playlist: Long? = null, onSubtitle: (() -> Unit)? = null, footer: LazyListScope.() -> Unit = {},
) = OnArtwork {
    val lead = songs.firstOrNull()
    val color = rememberPageColor(lead)
    val store = HaloApp.get().store
    val list = rememberLazyListState()
    val away = rememberScrolledAway(list, 300.dp)
    val order = rememberReorder(songs, list, ::sortKey) { sorted, _ -> if (playlist != null) store.sortPlaylist(playlist, sorted.map { it.id }) }
    InnerPage(title, data, color, showTitle = false, list = list, actions = {
        RoundGlass(Icons.Pin, if (pin in data.user.pins) "Unpin" else "Pin", it, active = pin in data.user.pins) { store.togglePin(pin) }
        if (playlist != null) RoundGlass(Icons.Trash, "Delete playlist", it) { data.nav.back(); store.deletePlaylist(playlist) }
    }) {
        still("header") {
            Column(Modifier.fillMaxWidth().padding(top = topInset() + if (LocalRemote.current) 34.dp else 66.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(lead, Artwork.FULL, Modifier.headCover(away).fillMaxWidth(if (LocalRemote.current) 0.28f else 0.66f).aspectRatio(1f), 12.dp)
                Spacer(Modifier.height(18.dp))
                Label(title, Type.Title, modifier = Modifier.padding(horizontal = 28.dp), lines = 2, align = TextAlign.Center)
                Label(subtitle, Type.Title.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), palette.text.copy(alpha = 0.85f),
                    Modifier.padding(horizontal = 28.dp).then(if (onSubtitle != null) Modifier.clickable(null, null, onClick = onSubtitle) else Modifier), align = TextAlign.Center)
                Label(detail, Type.Caption, palette.dim, Modifier.padding(top = 4.dp, bottom = 8.dp))
                if (songs.isNotEmpty()) PlayShuffle(songs, Color.White, Color.White.copy(alpha = 0.14f), download = true)
            }
        }
        if (playlist != null && songs.size > 1) sortRows(order, color, data, playlist)
        else songRows(songs, data, playlist, numbered) { if (numbered && it.artist == subtitle) null else it.artist }
        item("total") {
            Label("${count(songs.size, "song")}, ${count((songs.sumOf { it.durationMs } / 60_000).toInt(), "minute")}", Type.Callout, palette.dim, Modifier.padding(20.dp))
        }
        footer()
    }
}

@Composable
fun AlbumPage(id: Long, data: PageData) {
    val album = data.catalog.albumById[id] ?: return Gone(data)
    val artist = data.catalog.artistByName[album.songs.first().artist]
    val others = artist?.albums.orEmpty().filter { it.id != id }
    RecordPage(
        album.title, album.artist,
        listOf(album.songs.first().genre, album.year.takeIf { it > 0 }?.toString().orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "),
        album.songs, data, "album:$id", numbered = album.songs.all { it.track > 0 },
        onSubtitle = artist?.let { { data.nav.open(Route.ArtistPage(it.name)) } },
    ) {
        if (others.isNotEmpty()) item("others") {
            Column {
                SectionTitle("More by ${artist!!.name}")
                AlbumShelf(others, data)
            }
        }
    }
}

@Composable
fun PlaylistPage(id: Long, data: PageData) {
    val list = data.user.playlists.find { it.id == id } ?: return Gone(data)
    val songs = remember(list, data.catalog) { list.songs.distinct().mapNotNull(data.catalog.byId::get) }
    RecordPage(list.name, "Your playlist", if (songs.isEmpty()) "Add songs from any song's menu" else "", songs, data, "playlist:$id", false, playlist = id)
}

/** The file behind an open page can be deleted while it is open. */
@Composable
private fun Gone(data: PageData) = InnerPage("", data) {
    item { Label(said("This is no longer on your phone."), Type.Body, palette.dim, Modifier.fillMaxWidth().padding(60.dp), 2, TextAlign.Center) }
}

@Composable
fun ArtistPage(name: String, data: PageData) {
    val artist: Artist = data.catalog.artistByName[name] ?: return Gone(data)
    val store = HaloApp.get().store
    val pin = "artist:$name"
    val wide = LocalRemote.current
    val top = remember(artist, data.user.plays) { artist.songs.sortedByDescending { data.user.plays[it.id] ?: 0 } }
    OnArtwork {
        val color = rememberPageColor(artist.songs.first())
        val list = rememberLazyListState()
        val away = rememberScrolledAway(list, 340.dp)
        InnerPage(name, data, color, showTitle = false, list = list, actions = {
            RoundGlass(Icons.Pin, if (pin in data.user.pins) "Unpin" else "Pin", it, active = pin in data.user.pins) { store.togglePin(pin) }
        }) {
            still("hero") {
                Box(Modifier.fillMaxWidth()) {
                    Cover(artist.songs.first(), Artwork.FULL, Modifier.headCover(away).fillMaxWidth().aspectRatio(heroShape()), 0.dp, false)
                    Box(Modifier.fillMaxWidth().aspectRatio(heroShape()).background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to color)))
                    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Label(name, Type.Hero.copy(fontSize = androidx.compose.ui.unit.TextUnit(42f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(46f, androidx.compose.ui.unit.TextUnitType.Sp)),
                            modifier = Modifier.padding(horizontal = 24.dp), lines = 2, align = TextAlign.Center)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier, Arrangement.spacedBy(22.dp)) {
                            SideButton(Icons.Shuffle) { play(artist.songs, shuffle = true) }
                            Box(Modifier.size(66.dp).press { play(top) }.clip(androidx.compose.foundation.shape.CircleShape).background(Color.White), Alignment.Center) { Glyph(Icons.Play, 28.dp, color) }
                            SideButton(Icons.Radio) { play((artist.songs + data.catalog.genres[artist.songs.first().genre].orEmpty()).distinct(), shuffle = true) }
                        }
                    }
                }
            }
            if (data.user.settings.online) item("online") { Box(Modifier.padding(horizontal = 4.dp)) { Entry("More on YouTube Music", "Every song, album and single of theirs") { data.nav.open(Route.OnlineArtistPage(name)) } } }
            item("top") { SectionTitle("Top Songs") }
            songRows(top.take(if (artist.albums.size > 1) 5 else top.size), data) { it.album }
            if (artist.albums.isNotEmpty()) {
                item("albumsTitle") { SectionTitle("Albums") }
                albumGrid(artist.albums, data, wide)
            }
        }
    }
}

/** A portrait stands tall on a phone and lies wide on a television. */
@Composable
internal fun heroShape() = if (LocalRemote.current) 2.3f else 0.96f

@Composable
private fun SideButton(icon: ImageVector, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).press(onClick = onClick).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White.copy(alpha = 0.16f)).sheen(), Alignment.Center) { Glyph(icon, 19.dp, Color.White) }

// ---- Search ------------------------------------------------------------------

internal val Tiles = listOf(0xFFE3B505, 0xFFF2558C, 0xFF5E8BFF, 0xFFE0861A, 0xFF0DBB78, 0xFFF4602F, 0xFFE6317E, 0xFF9067E0, 0xFF18A5B8, 0xFFBEBB1F).map { Color(it) }

@Composable
internal fun SearchTile(name: String, song: Song, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.aspectRatio(1.72f).press(onClick = onClick).clip(Round(10.dp)).background(color)) {
        // The cover leans out of the corner, washed in the tile's colour.
        Box(Modifier.align(Alignment.CenterEnd).padding(start = 40.dp).aspectRatio(1f).graphicsLayer { translationX = size.width * 0.16f; rotationZ = 14f }) {
            Cover(song, Artwork.CARD, Modifier.fillMaxSize(), 8.dp, false)
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.1f to color, 0.75f to color.copy(alpha = 0.3f))))
        Label(name, Type.Headline, Color.White, Modifier.align(Alignment.BottomStart).padding(11.dp), 2)
    }
}

// ---- Settings ------------------------------------------------------------------

@Composable
internal fun Entry(title: String, about: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(null, null, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Label(title); Label(about, Type.Caption, palette.dim) }
        Glyph(Icons.Chevron, 14.dp, palette.dim)
    }
}

@Composable
internal fun Group(title: String, content: @Composable () -> Unit) {
    Label(title, Type.Overline, palette.dim, Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().clip(Round(20.dp)).background(palette.card).padding(vertical = 5.dp)) { content() }
}

@Composable
internal fun Line(title: String, about: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(3.dp)) {
    Label(title)
    Label(said(about), Type.Caption, palette.dim, lines = 14)
}

@Composable
internal fun Action(title: String, onClick: () -> Unit) =
    Label(title, Type.Body, palette.accent, Modifier.fillMaxWidth().clickable(null, null, onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp))

@Composable
internal fun Toggle(title: String, about: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(null, null, role = androidx.compose.ui.semantics.Role.Switch) { onChange(!on) }.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Label(title)
            Label(said(about), Type.Caption, palette.dim, lines = 4)
        }
        GlassSwitch(on, onChange)
    }
}

@Composable
internal fun Choice(title: String, options: List<Pair<Int, String>>, value: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(9.dp)) {
        Label(title)
        GlassChoice(options, value, onChange = onChange)
    }
}
