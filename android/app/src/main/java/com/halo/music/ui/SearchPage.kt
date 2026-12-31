package com.halo.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.music.HaloApp
import com.halo.music.account.Found
import com.halo.music.account.Hit
import com.halo.music.account.Narrow
import com.halo.music.library.Artwork
import com.halo.music.library.Catalog
import com.halo.music.library.Song
import com.halo.music.library.plain
import com.halo.music.library.score
import com.halo.music.online.LinkedTrack
import com.halo.music.online.PlaylistLink
import com.halo.music.online.beside
import com.halo.music.online.recording
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What of the phone's own library fits [query], best first. */
private class Local(catalog: Catalog, query: String) {
    private val asked = plain(query)
    private fun <T> best(all: List<T>, most: Int, how: (T) -> Int): List<T> =
        if (asked.isEmpty()) emptyList() else all.map { it to how(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(most).map { it.first }
    val songs = best(catalog.songs, 80) { score(asked, it.title to 5, it.artist to 4, it.album to 2) }
    val artists = best(catalog.artists, 8) { score(asked, it.name to 5) }
    val albums = best(catalog.albums, 12) { score(asked, it.title to 5, it.artist to 3) }
    val empty get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty()
}

private fun Hit.picture(): Song = song ?: HaloApp.get().youtube.online("pic-$browseId", title, title, 0, thumb)

@Composable
fun SearchPage(data: PageData) {
    val app = HaloApp.get()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val catalog = data.catalog
    val q = query.trim()
    val settings = data.user.settings
    val any = settings.online
    var where by rememberSaveable { mutableStateOf(1) }
    val online = any && where == 1
    var narrow by rememberSaveable { mutableStateOf(Narrow.ALL) }
    LaunchedEffect(settings.musicOnly) { if (settings.musicOnly && narrow == Narrow.VIDEOS) narrow = Narrow.ALL }

    var typing by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf(emptyList<String>()) }
    var found by remember { mutableStateOf<Found?>(null) }
    /** What [found] answers, so that an older answer is never taken for a newer one. */
    var answers by remember { mutableStateOf("") }
    var own by remember { mutableStateOf(emptyList<Song>()) }
    var named by remember { mutableStateOf(emptyList<LinkedTrack>()) }
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<String?>(null) }

    val local by androidx.compose.runtime.produceState(Local(catalog, ""), catalog, q) {
        // Off the drawing thread: a large library takes longer than a frame to go through.
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Local(catalog, q) }
    }
    val groups = remember(catalog) {
        catalog.genres.entries.sortedByDescending { it.value.size }.map { (name, list) -> Triple(name, list, Route.GenrePage(name) as Route) }
            .ifEmpty { catalog.artists.sortedByDescending { it.songs.size }.take(20).map { Triple(it.name, it.songs, Route.ArtistPage(it.name)) } }
    }

    LaunchedEffect(q, typing, online) {
        if (!online || !typing || q.isEmpty()) { words = emptyList(); return@LaunchedEffect }
        delay(140)
        words = try { app.google.suggestions(q) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    LaunchedEffect(q, narrow, online, settings.jioSaavn, settings.sources) {
        trouble = null
        if (!online || q.length < 2) { found = null; answers = ""; own = emptyList(); named = emptyList(); busy = false; return@LaunchedEffect }
        // The last answer stays until the next is here, so the page does not blink with every letter.
        busy = true
        val known = app.google.answered(q, narrow)
        if (known == null) delay(300)
        if (narrow == Narrow.ALL || narrow == Narrow.SONGS) launch {
            val (more, others) = app.youtube.beside(q, settings.jioSaavn, app.sources)
            own = more; named = others
        } else { own = emptyList(); named = emptyList() }
        try {
            found = known ?: try { app.google.search(q, narrow) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                android.util.Log.w("Search", "Search page not read: ${e.message}")
                if (narrow != Narrow.ALL && narrow != Narrow.SONGS) throw e
                Found(hits = app.youtube.search(q).map { Hit(Narrow.SONGS, it.title, it.artist, it.thumb, it) })
            }
            answers = "$narrow|$q"
        } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            android.util.Log.w("Search", "Search failed", e)
            found = null
            trouble = "Search is unavailable. Check your connection."
        }
        busy = false
    }

    fun ask(text: String) { query = text; typing = false; words = emptyList(); focus.clearFocus(); app.store.searched(text) }
    fun kept() { focus.clearFocus(); if (q.isNotEmpty()) app.store.searched(q) }
    fun open(hit: Hit) {
        kept()
        when {
            hit.song != null -> app.player.radio(hit.song)
            hit.kind == Narrow.ARTISTS -> data.nav.open(Route.OnlineArtistPage(hit.title, hit.browseId))
            else -> data.nav.open(Route.YouTubeList(hit.browseId!!, hit.title))
        }
    }

    // A television's keyboard has gone by the time the remote reaches the words under the field.
    val remote = LocalRemote.current
    val keys = remote || androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val across = if (remote) 4 else 2
    RootPage("Search", data) {
        item("field") {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().height(46.dp).clip(Round(13.dp)).background(palette.field).padding(horizontal = 12.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Glyph(Icons.Search, 19.dp, palette.dim)
                BasicTextField(
                    query, { query = it; typing = true }, Modifier.weight(1f).then(LocalLead.current?.let { Modifier.focusRequester(it) } ?: Modifier).onFocusChanged { if (!it.isFocused && !remote) typing = false }, textStyle = Type.Body.copy(color = palette.text), singleLine = true,
                    cursorBrush = SolidColor(palette.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { ask(query) }),
                    decorationBox = { field -> if (query.isEmpty()) Label(if (online) "Artists, Songs, Albums, Playlists" else "Artists, Songs, Albums", Type.Body, palette.dim); field() },
                )
                if (busy && q.isNotEmpty()) PlayingBars(true, palette.dim, Modifier.size(17.dp, 13.dp))
                if (query.isNotEmpty()) Box(Modifier.size(28.dp).clickable(null, null) { query = ""; typing = false }.semantics { contentDescription = "Clear" }, Alignment.Center) { Glyph(Icons.Close, 14.dp, palette.dim) }
            }
        }
        if (any) item("where") { GlassChoice(listOf(1 to "All", 0 to "My Music"), where, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), 40.dp) { where = it } }
        if (q.isEmpty()) {
            val before = data.user.searches
            if (before.isNotEmpty()) {
                item("before") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Label("Recent Searches", Type.Title)
                        Label("Clear", Type.Callout, palette.accent, Modifier.clickable(null, null, role = Role.Button) { app.store.forgetSearch() }.padding(8.dp))
                    }
                }
                itemsIndexed(before, key = { _, it -> "before-$it" }) { _, it -> Words(it, { ask(it) }) { app.store.forgetSearch(it) } }
            } else if (online) item("hint") { Label("Find an artist, a song, an album or a playlist.", Type.Body, palette.dim, Modifier.fillMaxWidth().padding(horizontal = 50.dp, vertical = 34.dp), 3, TextAlign.Center) }
            if (groups.isNotEmpty()) item("browse") { SectionTitle("Browse Your Music") }
            itemsIndexed(groups.chunked(across)) { row, pair ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp), Arrangement.spacedBy(10.dp)) {
                    pair.forEachIndexed { i, (name, list, route) -> SearchTile(name, list.first(), Tiles[(row * across + i) % Tiles.size], Modifier.weight(1f)) { data.nav.open(route) } }
                    repeat(across - pair.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            return@RootPage
        }
        if (!online) {
            if (local.empty) item("none") { Nothing(if (remote) "Nothing on this TV matches “$q”." else "Nothing on this phone matches “$q”.") }
            localShelves(local, data) { kept() }
            songRows(local.songs, data)
            return@RootPage
        }
        if (typing && keys && words.isNotEmpty()) itemsIndexed(words.take(5), key = { _, it -> "word-$it" }) { _, it -> Words(it, { ask(it) }, null) }
        item("narrow") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Narrow.entries.filter { it != Narrow.VIDEOS || !settings.musicOnly }.forEach { kind ->
                    val on = kind == narrow
                    Box(Modifier.height(34.dp).press { narrow = kind }.clip(androidx.compose.foundation.shape.CircleShape).background(if (on) palette.text else palette.field).padding(horizontal = 15.dp).semantics { role = Role.Tab; selected = on }, Alignment.Center) {
                        Label(kind.title, Type.Callout, if (on) palette.page else palette.text)
                    }
                }
            }
        }
        // An answer to other words may stay up while these are looked for, but not one of another kind.
        val shown = found?.takeIf { answers.startsWith("$narrow|") }
        when {
            q.length < 2 -> Unit
            shown == null && trouble != null -> item("trouble") { Nothing(trouble!!) }
            shown == null -> item("waiting") { Skeleton(short = true) }
            shown.empty && own.isEmpty() && named.isEmpty() -> { if (!busy) item("none") { Nothing("Nothing was found for “$q”.") } }
            narrow != Narrow.ALL -> {
                val hits = shown.hits.filter { it.kind == narrow }
                hitRows(hits, data, ::open)
                if (narrow == Narrow.SONGS) more(hits.mapNotNull { it.song }, own, named, data) { kept() }
            }
            else -> {
                shown.top?.takeIf { it.kind != Narrow.VIDEOS || !settings.musicOnly }?.let { top -> item("best-${top.browseId ?: top.song?.id}") { TopCard(top, shown, data, { open(it) }) { kept() } } }
                if (local.songs.isNotEmpty()) {
                    item("phone") { SectionTitle("On This Phone", { where = 0 }) }
                    val mine = local.songs.take(3)
                    itemsIndexed(mine, key = { _, s -> "mine-${s.id}" }) { i, song -> SongRow(song, { kept(); play(mine, i) }, { data.nav.sheet = Sheet.SongMenu(song) }, current = data.now.song?.id == song.id, playing = data.now.playing) }
                }
                val already = shown.topSongs.mapTo(HashSet()) { it.id }.also { set -> shown.top?.song?.let { set += it.id } }
                val songs = shown.of(Narrow.SONGS).filter { it.song!!.id !in already }
                if (songs.isNotEmpty()) { item("songs") { SectionTitle("Songs", { narrow = Narrow.SONGS }) }; hitRows(songs.take(8), data, ::open) }
                more(shown.topSongs + songs.mapNotNull { it.song }, own.take(6), if (songs.size + already.size < 4) named else emptyList(), data) { kept() }
                shelf("Artists", shown.of(Narrow.ARTISTS), { narrow = Narrow.ARTISTS }, ::open)
                shelf("Albums and Singles", shown.of(Narrow.ALBUMS), { narrow = Narrow.ALBUMS }, ::open)
                shelf("Playlists", shown.of(Narrow.PLAYLISTS), { narrow = Narrow.PLAYLISTS }, ::open)
                val videos = if (settings.musicOnly) emptyList() else shown.of(Narrow.VIDEOS)
                if (videos.isNotEmpty()) { item("videos") { SectionTitle("Videos", { narrow = Narrow.VIDEOS }) }; hitRows(videos.take(5), data, ::open) }
            }
        }
    }
}

@Composable
private fun Nothing(why: String) = Column(Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Label("No Results", Type.Title)
    Label(why, Type.Body, palette.dim, Modifier.padding(horizontal = 40.dp, vertical = 6.dp), 3, TextAlign.Center)
}

/** Words to look for: offered while typing, or looked for before. */
@Composable
private fun Words(text: String, onClick: () -> Unit, onForget: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth().clickable(null, null, onClick = onClick).padding(start = 22.dp, end = 14.dp).height(44.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(Icons.Search, 16.dp, palette.dim)
        Label(text, modifier = Modifier.weight(1f))
        if (onForget != null) Box(Modifier.size(36.dp).clickable(null, null, onClick = onForget).semantics { contentDescription = "Forget $text" }, Alignment.Center) { Glyph(Icons.Close, 12.dp, palette.dim) }
    }

/** What the search is most likely about. An artist comes with their Shuffle, their Mix and a few songs. */
@Composable
private fun TopCard(top: Hit, found: Found, data: PageData, open: (Hit) -> Unit, onUse: () -> Unit) {
    val artist = top.kind == Narrow.ARTISTS
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(Round(22.dp)).background(palette.card).padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().press { open(top) }.padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Cover(top.picture(), Artwork.CARD, Modifier.size(66.dp).then(if (artist) Modifier.clip(androidx.compose.foundation.shape.CircleShape) else Modifier), if (artist) 0.dp else 11.dp, border = !artist)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Label(top.title, Type.Title, lines = 2)
                Label(if (artist) top.about.ifEmpty { "Artist" } else listOf(if (top.kind == Narrow.SONGS) "Song" else if (top.kind == Narrow.VIDEOS) "Video" else "", top.about).filter { it.isNotEmpty() }.joinToString(" • "), Type.Callout, palette.dim, lines = 2)
            }
            Glyph(if (top.song != null) Icons.Play else Icons.Chevron, if (top.song != null) 20.dp else 15.dp, palette.dim)
        }
        if (artist) found.lists?.let { lists -> ArtistButtons(lists, found.topSongs, Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
        found.topSongs.take(3).forEachIndexed { i, song ->
            SongRow(song, { onUse(); if (artist) play(found.topSongs, i) else HaloApp.get().player.radio(song) }, { data.nav.sheet = Sheet.SongMenu(song) }, current = data.now.song?.id == song.id, playing = data.now.playing, line = false)
        }
    }
}

private fun LazyListScope.hitRows(hits: List<Hit>, data: PageData, open: (Hit) -> Unit) = itemsIndexed(hits, key = { _, it -> "hit-${it.kind}-${it.song?.id ?: it.browseId}" }) { _, hit ->
    if (hit.song != null) SongRow(hit.song, { open(hit) }, { data.nav.sheet = Sheet.SongMenu(hit.song) }, current = data.now.song?.id == hit.song.id, playing = data.now.playing, subtitle = hit.song.artist.ifEmpty { hit.about })
    else Row(Modifier.fillMaxWidth().press { open(hit) }.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val round = hit.kind == Narrow.ARTISTS
        Cover(hit.picture(), Artwork.THUMB, Modifier.size(58.dp).then(if (round) Modifier.clip(androidx.compose.foundation.shape.CircleShape) else Modifier), if (round) 0.dp else 9.dp, border = !round)
        Column(Modifier.weight(1f)) { Label(hit.title); Label(hit.about, Type.Callout, palette.dim) }
        Glyph(Icons.Chevron, 14.dp, palette.dim)
    }
}

private fun LazyListScope.shelf(title: String, hits: List<Hit>, all: () -> Unit, open: (Hit) -> Unit) {
    if (hits.isNotEmpty()) item("shelf-$title") {
        Column {
            SectionTitle(title, all)
            val round = hits.first().kind == Narrow.ARTISTS
            ShelfRow { itemsIndexed(hits, key = { _, it -> it.browseId!! }) { _, hit -> CoverCard(hit.picture(), hit.title, if (round) "" else hit.about, Modifier.width(if (round) 112.dp else 150.dp), round) { open(hit) } } }
        }
    }
}

private fun LazyListScope.localShelves(local: Local, data: PageData, onUse: () -> Unit) {
    if (local.artists.isNotEmpty()) item("artists") {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
            local.artists.forEach { a -> CoverCard(a.songs.first(), a.name, "", Modifier.width(88.dp), round = true) { onUse(); data.nav.open(Route.ArtistPage(a.name)) } }
        }
    }
    if (local.albums.isNotEmpty()) item("albums") { AlbumShelf(local.albums, data) }
    if (local.songs.isNotEmpty()) item("gap") { Spacer(Modifier.height(10.dp)) }
}

/** Songs from the listener's own sources, and names from another catalogue that YouTube Music did not bring up. */
private fun LazyListScope.more(shown: List<Song>, own: List<Song>, named: List<LinkedTrack>, data: PageData, onUse: () -> Unit) {
    val seen = shown.mapTo(HashSet()) { it.recording() }
    val mine = own.filter { seen.add(it.recording()) }
    val others = named.filter { seen.add(it.recording()) }
    if (mine.isNotEmpty()) item("own") { SectionTitle("From Your Sources") }
    itemsIndexed(mine, key = { _, s -> "own-${s.id}" }) { _, song -> SongRow(song, { onUse(); HaloApp.get().player.radio(song) }, { data.nav.sheet = Sheet.SongMenu(song) }, current = data.now.song?.id == song.id, playing = data.now.playing) }
    itemsIndexed(others, key = { i, _ -> "js-$i" }) { _, track -> NamedRow(track, onUse) }
}

/** A song known only by name. It is looked for when it is tapped. */
@Composable
private fun NamedRow(track: LinkedTrack, onUse: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var starting by remember { mutableStateOf(false) }
    val song = remember(track) { HaloApp.get().youtube.online("js-${track.title}-${track.artist}", track.title, track.artist, track.durationMs, track.thumb) }
    Row(Modifier.fillMaxWidth().press {
        if (!starting) scope.launch {
            onUse()
            starting = true
            val said = try { if (HaloApp.get().playNamed(track)) null else "YouTube Music does not have this song" } catch (e: CancellationException) { throw e } catch (e: Exception) { PlaylistLink.said(e) } finally { starting = false }
            if (said != null) android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_SHORT).show()
        }
    }.padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(song, Artwork.THUMB, Modifier.size(48.dp), 7.dp)
        Column(Modifier.weight(1f)) { Label(track.title); Label(track.artist, Type.Callout, palette.dim) }
        if (starting) PlayingBars(true, palette.accent, Modifier.size(20.dp, 16.dp))
    }
}
