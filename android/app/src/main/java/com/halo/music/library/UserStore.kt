package com.halo.music.library

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Playlist(val id: Long, val name: String, val songs: List<Long> = emptyList(), val createdAt: Long = 0)

/**
 * Every knob on the glass. The defaults are the iOS 26 tab bar as Dm-code-prog/liquid-glass
 * measured it: a 3.3 pt Gaussian, an 8 pt rim that looks 32 pt inward, and about a third of
 * the page let through with its colour doubled.
 *
 * Lengths are in dp; the rest are multipliers or 0..1.
 */
@Serializable
data class GlassLook(
    /** Drawn by the converted liquid-glass shader, not the general one. Needs Android 13. */
    val measured: Boolean = true,
    val blur: Float = 4.9f,
    /** How far the edge bends what is behind it, and how wide that bent edge is. */
    val refraction: Float = 32f,
    val bevel: Float = 8f,
    val tint: Float = 0.6f,
    val saturation: Float = 2f,
    val brightness: Float = 0f,
    val rim: Float = 1f,
    val shadow: Float = 1f,
    /** How much a pane swells under a finger. */
    val jelly: Float = 1f,
    /** Splits the bent edge into colours, like a prism. */
    val prism: Boolean = false,
    /** Curves the whole pane instead of only its edge. */
    val dome: Boolean = false,
    /** Stains the glass with the playing cover's colour, 0..1. */
    val stain: Float = 0f,
    /** The rim light follows the way the phone is held. */
    val tilt: Boolean = false,
) {
    companion object {
        val PRESETS = listOf(
            "iOS 26" to GlassLook(),
            "Soft" to GlassLook(measured = false, blur = 7f, tint = 0.46f, refraction = 24f, bevel = 24f, saturation = 1.5f),
            "Clear" to GlassLook(measured = false, blur = 1.5f, tint = 0.16f, refraction = 30f, bevel = 24f, saturation = 1.3f, rim = 1.2f),
            "Frosted" to GlassLook(measured = false, blur = 20f, tint = 0.5f, refraction = 14f, bevel = 14f, saturation = 1.7f, rim = 0.7f),
            "Prism" to GlassLook(measured = false, blur = 2f, tint = 0.14f, refraction = 44f, bevel = 26f, saturation = 1.6f, rim = 1.3f, prism = true, tilt = true),
            "Bubble" to GlassLook(measured = false, blur = 0.8f, tint = 0.08f, refraction = 58f, bevel = 31f, saturation = 1.4f, rim = 1.5f, jelly = 1.9f, prism = true, dome = true, tilt = true),
            "Stained" to GlassLook(measured = false, blur = 6f, tint = 0.42f, refraction = 30f, bevel = 24f, saturation = 2f, stain = 0.8f, tilt = true),
            "Ink" to GlassLook(measured = false, blur = 11f, tint = 0.78f, refraction = 20f, bevel = 20f, saturation = 1.2f, brightness = -0.08f, rim = 0.9f),
        )
    }
}

/** A USB DAC the listener added: known again when it is plugged in, with its own choices. */
@Serializable
data class SavedDac(val key: String, val name: String, val way: Int = 1, val convert: Boolean = true, val fixed: Boolean = false)

/** Sort only the full Songs view. Saved queues and playlists retain their own sequence. */
internal enum class SongOrder(val key: String, val label: String) {
    TITLE("title", "Title"), ARTIST("artist", "Artist"), ALBUM("album", "Album"),
    ADDED("added", "Added"), DURATION("duration", "Length");

    fun sorted(songs: List<Song>, descending: Boolean): List<Song> {
        val primary: Comparator<Song> = when (this) {
            TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            ARTIST -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist }
            ALBUM -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.album }
            ADDED -> compareBy { it.addedAt }
            DURATION -> compareBy { it.durationMs }
        }
        val ordered = if (descending) primary.reversed() else primary
        // Reversing the album order should not play the tracks on each album backwards.
        val grouped = if (this == ALBUM) ordered.thenBy { it.albumId }.thenBy { it.track } else ordered
        return songs.sortedWith(grouped.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.artist }.thenBy { it.id })
    }

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key } ?: TITLE
    }
}

@Serializable
data class Settings(
    val automix: Boolean = true,
    /** 0 lets the planner choose; 8 and 16 fix the mix to that many bars. */
    val phraseBars: Int = 0,
    /** Used when Automix is off, and as the fallback for a pair it cannot mix. 0 is off. */
    val crossfadeSeconds: Int = 6,
    val autoplay: Boolean = true,
    val glass: GlassLook = GlassLook(),
    /** How the covers change over in a mix: 0 oil lens, 1 dissolve, 2 slide, 3 flip. */
    val mixCover: Int = 0,
    val mixAmbient: Boolean = true,
    /** 0 follows the phone, 1 light, 2 dark. */
    val theme: Int = 0,
    /** Colours the listener chose, by part of the app, as ARGB. */
    val paints: Map<String, Long> = emptyMap(),
    /** Now Playing's background: 0 fluid, 1 still blur, 2 the cover's colour, 3 black. */
    val backdrop: Int = 0,
    /** The big cover: 0 square, 1 a turning record. */
    val coverShape: Int = 0,
    /** The cover edge to edge at the top of the player, melting into its own blur. */
    val fullCover: Boolean = true,
    val coverCorner: Float = 16f,
    val beatPulse: Boolean = true,
    val marquee: Boolean = true,
    val tabLabels: Boolean = true,
    val startTab: Int = 0,
    val gridColumns: Int = 2,
    val lyricSize: Float = 1f,
    val lyricBlur: Boolean = true,
    val lyricsOffsetMs: Int = 0,
    /** Prefer a source that times every word over one that answers sooner. */
    val wordLyrics: Boolean = true,
    /** Lyrics sources switched off, by name. */
    val lyricsOff: Set<String> = emptySet(),
    /** What older versions had in place of the switches below; [untangled] turns it into them. */
    val performance: Boolean = false,
    /** Now Playing's background drifts, rather than holding still. */
    val movingBackdrop: Boolean = true,
    /** Lyrics fill word by word, on every frame. */
    val lyricMotion: Boolean = true,
    /** 0 full, 3 optimised for middling phones, 1 light, 2 off. */
    val glassMode: Int = 0,
    /** Effects step down by themselves while frames are being dropped, and come back when there is room. */
    val autoOptimise: Boolean = true,
    /** The first, full liquid glass stays, whatever else Auto Optimise lightens. */
    val keepGlass: Boolean = false,
    /** The tab bar's bubble turns into a lens under a finger and as it travels. */
    val tabLens: Boolean = true,
    /** The first question has been answered, so the app opens without asking for the phone's music. */
    val started: Boolean = false,
    /** JioSaavn's catalogue in Search. Its songs play from YouTube Music or a lossless source. */
    val jioSaavn: Boolean = true,
    val musicOnly: Boolean = true,
    /** Asks the project's page now and then whether there is a newer version. */
    val updateCheck: Boolean = true,
    /** 0 floating capsule with Search beside it, 4 the first one, with all five tabs in the capsule, 1 a normal solid bar across the foot of the screen, with no glass at all, 2 the same bar frosted, 3 a solid floating pill. */
    val dock: Int = 0,
    val reduceMotion: Boolean = false,
    val blurEdges: Boolean = true,
    /** Titles, covers and rows change in size, light and sharpness as a page is scrolled. */
    val scrollMotion: Boolean = true,
    val highRefresh: Boolean = true,
    /** The rate asked for while [highRefresh] is on, in Hz. 0 is the fastest the screen has. */
    val refreshRate: Int = 0,
    /** Sixty frames a second on every screen: even, cool and easy on the battery. Off, a faster screen may run faster. */
    val lock60: Boolean = true,
    /** While the phone is warm: nothing moves by itself, the screen keeps its normal rate and no song is measured. */
    val stayCool: Boolean = true,
    val hideVolume: Boolean = false,
    val keepAwake: Boolean = false,
    val stats: Boolean = false,
    val speed: Float = 1f,
    val skipSilence: Boolean = false,
    /** Semitones. */
    val pitch: Float = 0f,
    /** -1 left, 1 right. */
    val balance: Float = 0f,
    val mono: Boolean = false,
    /** Brings measured songs to one loudness. */
    val normalize: Boolean = true,
    val stopWithApp: Boolean = false,
    val equalizer: Boolean = false,
    /** YouTube Music, online lyrics and Canvas. */
    val online: Boolean = true,
    val onlineCanvas: Boolean = true,
    val canvasOnMobile: Boolean = false,
    /** YouTube Music's sound on each kind of connection: 0 low, 2 normal, 1 high, 3 lossless from the listener's own sources. */
    val wifiQuality: Int = 1,
    val mobileQuality: Int = 1,
    val downloadQuality: Int = 1,
    val downloadOnWifiOnly: Boolean = false,
    val sources: List<com.halo.music.online.MusicSource> = emptyList(),
    /** 0 none, 1 HTTP, 2 SOCKS5. */
    val proxyKind: Int = 0,
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    val proxyUser: String = "",
    /** The accent follows the cover of the song that is playing. */
    val coverAccent: Boolean = false,
    /** How much of the singing is taken out, 0 to 1. */
    val karaoke: Float = 0f,
    /** What streamed songs may take up before the oldest are dropped. */
    val cacheMb: Int = 800,
    /** How hard Automix may work the processor: 0 efficient, 1 balanced, 2 fast. */
    val automixPower: Int = 1,
    /** Covers decoded at about half the size: less memory, quicker scrolling. */
    val smallCovers: Boolean = false,
    /** How strongly a Canvas melts behind the controls. */
    val canvasBlur: Float = 1f,
    /** Sound straight to a DAC: 0 off, 1 the app's own USB driver, 2 the phone's own DAC alone, 3 Android 14's bit-perfect mixer. */
    val dac: Int = 0,
    /** A song the DAC has no rate for is converted, rather than sent through Android. */
    val dacConvert: Boolean = true,
    /** Plays on a USB DAC whose volume cannot be set, at its full level. */
    val dacFixed: Boolean = false,
    /** DACs added by the listener. One of these, once connected, is used its own way instead of the choice above. */
    val dacs: List<SavedDac> = emptyList(),
    /** Android's own output goes to a USB DAC whenever one is connected. */
    val preferUsb: Boolean = false,
    /** Call recordings and voice notes stay out of the library. */
    val hideRecordings: Boolean = true,
    /** Minutes the open player is left alone before Ambient Mode comes up. 0 leaves it to the menu. */
    val ambientAfter: Int = 0,
    /** The sound around the cover, the beat and the sung words in Ambient Mode. Off, it is a still clock. */
    val ambientMotion: Boolean = true,
    /** Gain in dB at 60, 230, 910, 3600 and 14000 Hz. */
    val bands: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    // Stable keys, independent of the order or wording of the controls.
    val songsSort: String = "title",
    val songsDescending: Boolean = false,
) {
    /** Every effect that costs a slow phone something is on. */
    val allEffects get() = glassMode != 2 && blurEdges && scrollMotion && !reduceMotion && movingBackdrop && beatPulse && mixAmbient && lyricMotion && lyricBlur && marquee && onlineCanvas && ambientMotion && !smallCovers

    /** Nothing leaves the phone, and nothing is asked of the network. */
    val localOnly get() = !online

    /**
     * What is drawn at each step of Auto Optimise. Only ever takes effects away from what was chosen, and
     * never writes to the choices themselves. The liquid glass is the last thing touched: everything around it
     * gives way first, and at the final step it only moves to the quicker shader, which still bends and shines.
     */
    fun eased(level: Int): Settings = if (level <= 0) this else copy(
        glass = if (glass.tilt) glass.copy(tilt = false) else glass,
        lyricBlur = false,
        blurEdges = false,
        scrollMotion = scrollMotion && level < 3,
        movingBackdrop = movingBackdrop && level < 2,
        mixAmbient = mixAmbient && level < 2,
        beatPulse = beatPulse && level < 3,
        ambientMotion = ambientMotion && level < 3,
        marquee = marquee && level < 3,
        onlineCanvas = onlineCanvas && level < 3,
        glassMode = if (level >= 3 && glassMode == 0 && !keepGlass) 3 else glassMode,
    )

    /** What is drawn while the phone is warm. The choices themselves stay. */
    fun cooled() = copy(movingBackdrop = false, beatPulse = false, mixAmbient = false, ambientMotion = false, highRefresh = false)

    /** Switching glass on brings back the bar that is made of it, or little would seem to change. Off, that same bar turns solid. */
    fun withGlass(on: Boolean) = copy(glassMode = if (!on) 2 else if (glassMode == 2) 0 else glassMode, dock = if (on && (dock == 1 || dock == 3)) 0 else dock)

    fun withEffects(on: Boolean) = withGlass(on).copy(
        blurEdges = on, scrollMotion = on, reduceMotion = !on, movingBackdrop = on, beatPulse = on,
        mixAmbient = on, lyricMotion = on, lyricBlur = on, marquee = on, onlineCanvas = on, ambientMotion = on, smallCovers = !on,
    )

    /** The old Performance Mode as the single switches it stood for, so each one shows what it really does. */
    fun untangled() = if (!performance) this else copy(
        performance = false, glassMode = glassMode.coerceAtLeast(1), blurEdges = false, scrollMotion = false, reduceMotion = true, movingBackdrop = false, beatPulse = false, mixAmbient = false, lyricMotion = false, lyricBlur = false, ambientMotion = false,
    )
}

@Serializable
data class SavedQueue(val songs: List<Long> = emptyList(), val index: Int = 0, val positionMs: Long = 0)

@Serializable
data class UserData(
    val settings: Settings = Settings(),
    val favourites: Set<Long> = emptySet(),
    /** "album:12", "artist:Name", "playlist:3" — shown at the top of the library. */
    val pins: List<String> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    /** Most recent first. */
    val history: List<Long> = emptyList(),
    val plays: Map<Long, Int> = emptyMap(),
    val queue: SavedQueue = SavedQueue(),
    /** Looping videos chosen for songs, by song id. */
    val canvases: Map<Long, String> = emptyMap(),
    val listenedMs: Long = 0,
    val online: List<Song> = emptyList(),
    /** What was looked for before, latest first. */
    val searches: List<String> = emptyList(),
)

/** Playlists, favourites, history and settings, in one small file on the device. */
@OptIn(FlowPreview::class)
class UserStore(context: Context, scope: CoroutineScope) {
    private val file = AtomicFile(File(context.filesDir, "halo.json"))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _data = MutableStateFlow(
        runCatching { json.decodeFromString<UserData>(file.readFully().decodeToString()) }.getOrDefault(UserData()),
    )
    val data: StateFlow<UserData> = _data

    init {
        scope.launch(Dispatchers.IO) {
            _data.drop(1).debounce(400).collect { write(it) }
        }
    }

    /** Writes at once, for when the process may be about to go. */
    fun flush() = write(_data.value)

    @Synchronized
    private fun write(value: UserData) {
        val stream = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            stream.write(json.encodeToString(UserData.serializer(), value).encodeToByteArray())
            file.finishWrite(stream)
        } catch (_: Exception) {
            file.failWrite(stream)
        }
    }

    /** Everything but the queue and the sources, whose addresses can hold a private key. */
    fun export(): String = json.encodeToString(UserData.serializer(), _data.value.let { it.copy(queue = SavedQueue(), settings = it.settings.copy(sources = emptyList(), proxyKind = 0, proxyHost = "", proxyUser = "")) })

    /** Puts a backup in place of what is here, keeping this phone's own sources and proxy. Throws if it is not one. */
    fun restore(text: String) {
        val saved = json.parseToJsonElement(text)
        require(saved is kotlinx.serialization.json.JsonObject && "playlists" in saved && "settings" in saved) { "That is not an Appy Music backup" }
        val back = json.decodeFromString<UserData>(text)
        _data.update { now -> back.copy(queue = now.queue, settings = back.settings.untangled().copy(sources = now.settings.sources, proxyKind = now.settings.proxyKind, proxyHost = now.settings.proxyHost, proxyPort = now.settings.proxyPort, proxyUser = now.settings.proxyUser)) }
    }

    fun settings(change: (Settings) -> Settings) = _data.update { it.copy(settings = change(it.settings)) }

    fun toggleFavourite(id: Long) = _data.update {
        it.copy(favourites = if (id in it.favourites) it.favourites - id else it.favourites + id)
    }

    fun togglePin(pin: String) = _data.update {
        it.copy(pins = if (pin in it.pins) it.pins - pin else (it.pins + pin).takeLast(MAX_PINS))
    }

    fun played(id: Long) = _data.update {
        it.copy(
            history = (listOf(id) + it.history.filter { old -> old != id }).take(200),
            plays = it.plays + (id to (it.plays[id] ?: 0) + 1),
        )
    }

    /** Keeps an online song's details, so history and playlists can still name it. */
    fun remember(song: Song) = _data.update {
        if (song.remoteId == null || it.online.any { s -> s.id == song.id }) it else it.copy(online = listOf(song) + it.online)
    }

    fun remember(songs: List<Song>) = _data.update {
        val known = it.online.mapTo(HashSet()) { s -> s.id }
        val fresh = songs.filter { s -> s.remoteId != null && known.add(s.id) }
        if (fresh.isEmpty()) it else it.copy(online = fresh + it.online)
    }

    fun setCanvas(song: Long, video: String?) = _data.update {
        it.copy(canvases = if (video == null) it.canvases - song else it.canvases + (song to video))
    }

    fun listened(ms: Long) = _data.update { it.copy(listenedMs = it.listenedMs + ms) }

    fun searched(words: String) { val said = words.trim(); if (said.length > 1) _data.update { it.copy(searches = (listOf(said) + it.searches.filterNot { old -> old.equals(said, true) }).take(12)) } }
    fun forgetSearch(words: String? = null) = _data.update { it.copy(searches = if (words == null) emptyList() else it.searches - words) }

    fun saveQueue(queue: SavedQueue) = _data.update { it.copy(queue = queue) }

    fun createPlaylist(name: String, songs: List<Long> = emptyList()): Long {
        val id = System.currentTimeMillis()
        _data.update { it.copy(playlists = it.playlists + Playlist(id, name, songs, id)) }
        return id
    }

    fun addToPlaylist(playlist: Long, songs: List<Long>) = edit(playlist) { it.copy(songs = it.songs + (songs - it.songs.toSet())) }
    fun removeFromPlaylist(playlist: Long, song: Long) = edit(playlist) { it.copy(songs = it.songs - song) }
    /** Puts the songs of a playlist in the order of [shown]. Songs that are missing from the phone just now keep their places. */
    fun sortPlaylist(playlist: Long, shown: List<Long>) = edit(playlist) { it.copy(songs = com.halo.music.ui.resorted(it.songs, shown)) }
    fun deletePlaylist(playlist: Long) = _data.update {
        it.copy(playlists = it.playlists.filter { p -> p.id != playlist }, pins = it.pins - "playlist:$playlist")
    }

    private fun edit(id: Long, change: (Playlist) -> Playlist) = _data.update {
        it.copy(playlists = it.playlists.map { p -> if (p.id == id) change(p) else p })
    }

    private companion object { const val MAX_PINS = 6 }
}
