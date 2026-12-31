package com.halo.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import com.halo.music.HaloApp
import com.halo.music.account.ArtistLists
import com.halo.music.account.ArtistRef
import com.halo.music.account.Feed
import com.halo.music.library.Artwork
import com.halo.music.library.Song
import com.halo.music.online.PlaylistLink
import com.halo.music.online.Sources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val Between = Regex(""",\s+|\s+&\s+|\s+(?:feat\.|ft\.|x)\s+""", RegexOption.IGNORE_CASE)
/** The names in a line such as "Pritam, Arijit Singh & Amitabh Bhattacharya". */
internal fun names(artist: String) = artist.split(Between).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun video(song: Song) = song.remoteId?.takeUnless(Sources::isSource)?.takeIf { it.length == 11 }

/** Whether there is an artist's page to go to from [song]: one of this phone's own, or YouTube Music's. */
internal fun hasArtist(song: Song, data: PageData) = song.artist in data.catalog.artistByName ||
    data.user.settings.online && song.artist.isNotBlank() && song.artist != "YouTube Music" && !song.artist.startsWith("<unknown")

internal fun openArtist(song: Song, data: PageData) {
    val here = song.artist in data.catalog.artistByName
    when {
        here && (song.remoteId == null || !data.user.settings.online) -> data.nav.open(Route.ArtistPage(song.artist))
        !hasArtist(song, data) -> Unit
        // Several people made it, so the listener says whose page is meant.
        names(song.artist).size > 1 -> data.nav.sheet = Sheet.Artists(song)
        else -> data.nav.open(Route.OnlineArtistPage(song.artist, video = video(song)))
    }
}

@Composable
internal fun ArtistsSheet(song: Song, data: PageData) {
    val plain = remember(song) { names(song.artist).map { ArtistRef(it, "") } }
    var makers by remember(song) { mutableStateOf<List<ArtistRef>?>(null) }
    LaunchedEffect(song) {
        makers = try { video(song)?.let { HaloApp.get().google.makers(it) }.orEmpty().ifEmpty { plain } } catch (e: CancellationException) { throw e } catch (_: Exception) { plain }
    }
    Label("Artists", Type.Headline, modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp))
    // The names are there at once; their own pages are known a moment later.
    (makers ?: plain).forEach { artist -> MenuItem(Icons.Person, artist.name) { data.nav.open(Route.OnlineArtistPage(artist.name, artist.id.ifEmpty { null })) } }
}

/** Plays one of an artist's own endless lists, or [instead] when there is none. */
internal fun CoroutineScope.playList(list: String?, instead: List<Song>, onBusy: (Boolean) -> Unit) = launch {
    onBusy(true)
    val app = HaloApp.get()
    try {
        val songs = list?.let { app.google.listed(it, app.store.data.value.settings.musicOnly) }.orEmpty()
        if (songs.isNotEmpty()) app.player.play(songs) else if (instead.isNotEmpty()) app.player.play(instead, shuffle = true) else throw java.io.IOException("Nothing to play here just now")
    } catch (e: CancellationException) { throw e } catch (e: Exception) {
        if (instead.isNotEmpty()) app.player.play(instead, shuffle = true) else android.widget.Toast.makeText(app, PlaylistLink.said(e), android.widget.Toast.LENGTH_SHORT).show()
    } finally { onBusy(false) }
}

/** Shuffle and Mix, side by side: the artist's own songs, or theirs among others like them. */
@Composable
internal fun ArtistButtons(lists: ArtistLists, songs: List<Song>, modifier: Modifier = Modifier, strong: Color = palette.text, on: Color = palette.page, soft: Color = palette.text.copy(alpha = 0.12f)) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf("") }
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Pill(if (busy == "s") "Starting…" else "Shuffle", Icons.Shuffle, Modifier.weight(1f), on, strong) { if (busy.isEmpty()) scope.playList(lists.shuffle, songs) { busy = if (it) "s" else "" } }
        Pill(if (busy == "m") "Starting…" else "Mix", Icons.Radio, Modifier.weight(1f), strong, soft) { if (busy.isEmpty()) scope.playList(lists.mix, songs) { busy = if (it) "m" else "" } }
    }
}

/** An artist as YouTube Music has them. Known by [id], or else found from a song of theirs or by name. */
@Composable
fun OnlineArtistPage(name: String, id: String?, video: String?, data: PageData) = OnArtwork {
    val google = HaloApp.get().google
    var turn by remember { mutableStateOf(0) }
    val page = load(name, id, video, turn) { google.artist(id ?: video?.let { v -> runCatching { google.makers(v) }.getOrNull()?.firstOrNull()?.id } ?: google.artistNamed(name)) }
    val artist = (page as? Load.Done)?.value
    val portrait = remember(artist) { artist?.let { HaloApp.get().youtube.online("pic-${it.id}", it.name, it.name, 0, it.thumb) } }
    val color = rememberPageColor(portrait)
    val list = rememberLazyListState()
    val away = rememberScrolledAway(list, 340.dp)
    var whole by remember { mutableStateOf(false) }
    InnerPage(artist?.name ?: name, data, color, showTitle = artist == null, list = list, onRefresh = { turn++ }) {
        when (page) {
            Load.Busy -> { item { Waiting() }; return@InnerPage }
            is Load.Failed -> { item { Trouble(page.why) }; item { Box(Modifier.fillMaxWidth(), Alignment.Center) { Pill("Try Again", null) { turn++ } } }; return@InnerPage }
            is Load.Done -> Unit
        }
        val a = artist!!
        still("hero") {
            Box(Modifier.fillMaxWidth()) {
                Cover(portrait, Artwork.FULL, Modifier.headCover(away).fillMaxWidth().aspectRatio(heroShape()), 0.dp, false)
                Box(Modifier.fillMaxWidth().aspectRatio(heroShape()).background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to color)))
                Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp).padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label(a.name, Type.Hero.copy(fontSize = TextUnit(40f, TextUnitType.Sp), lineHeight = TextUnit(44f, TextUnitType.Sp)), lines = 2, align = TextAlign.Center)
                    if (a.audience.isNotEmpty()) Label(a.audience, Type.Callout, Color.White.copy(alpha = 0.72f), Modifier.padding(top = 2.dp))
                    Spacer(Modifier.height(14.dp))
                    ArtistButtons(a.lists, a.songs, strong = Color.White, on = Color.Black, soft = Color.White.copy(alpha = 0.18f))
                }
            }
        }
        if (a.songs.isNotEmpty()) {
            item("top") { SectionTitle("Top Songs", a.allSongs?.let { all -> { data.nav.open(Route.YouTubeList(all, a.name)) } }) }
            itemsIndexed(a.songs, key = { _, s -> "top-${s.id}" }) { i, song ->
                SongRow(song, { play(a.songs, i) }, { data.nav.sheet = Sheet.SongMenu(song) }, current = data.now.song?.id == song.id, playing = data.now.playing)
            }
        }
        // Music Only leaves out the rows that are nothing but videos.
        val shelves = if (data.user.settings.musicOnly) a.shelves.filterNot { it.title == "Videos" || it.title == "Live performances" } else a.shelves
        feedShelves(shelves, Feed.State(shelves), data) { turn++ }
        if (a.about.isNotBlank()) item("about") {
            Column(Modifier.padding(horizontal = 20.dp).clickable(null, null) { whole = !whole }) {
                Label("About", Type.Title, modifier = Modifier.padding(top = 26.dp, bottom = 8.dp))
                Label(a.about, Type.Callout, palette.dim, lines = if (whole) 200 else 4)
            }
        }
    }
}
