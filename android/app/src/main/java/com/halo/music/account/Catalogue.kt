package com.halo.music.account

import com.halo.music.library.Song
import com.halo.music.library.near
import com.halo.music.library.plain
import com.halo.music.online.musicKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a search can be narrowed to. [ask] is how YouTube Music's own page asks for just that. */
enum class Narrow(val title: String, internal val ask: String?) {
    ALL("All", null),
    SONGS("Songs", "EgWKAQIIAWoSEAUQAxAKEAQQCRAOEBUQEBAR"),
    ARTISTS("Artists", "EgWKAQIgAWoSEAUQAxAKEAQQCRAOEBUQEBAR"),
    ALBUMS("Albums", "EgWKAQIYAWoSEAUQAxAKEAQQCRAOEBUQEBAR"),
    PLAYLISTS("Playlists", "EgeKAQQoAEABahIQBRADEAoQBBAJEA4QFRAQEBE%3D"),
    VIDEOS("Videos", "EgWKAQIQAWoSEAUQAxAKEAQQCRAOEBUQEBAR"),
}

/** One thing a search found: a [song] to play, or a page to open by its [browseId]. */
class Hit(val kind: Narrow, val title: String, val about: String, val thumb: String?, val song: Song? = null, val browseId: String? = null)

/** An artist's own endless lists: one of their songs in any order, one of them and others like them. */
class ArtistLists(val shuffle: String?, val mix: String?)

/** The answer to a search: the one thing it is most likely about, some songs of it, and everything else in order. */
class Found(val top: Hit? = null, val lists: ArtistLists? = null, val topSongs: List<Song> = emptyList(), val hits: List<Hit> = emptyList()) {
    val empty get() = top == null && hits.isEmpty()
    fun of(kind: Narrow) = hits.filter { it.kind == kind }
}

class ArtistRef(val name: String, val id: String)

class OnlineArtist(
    val id: String, val name: String, val audience: String, val about: String, val thumb: String?, val lists: ArtistLists,
    val songs: List<Song>, val allSongs: String?, val shelves: List<Shelf>,
)

// ---- Reading pages. Found by renderer name wherever it sits, because the nesting changes often. ----

internal fun walk(e: JsonElement, visit: (String, JsonObject) -> Unit) {
    when (e) {
        is JsonArray -> e.forEach { walk(it, visit) }
        is JsonObject -> e.forEach { (name, value) -> if (value is JsonObject) visit(name, value); walk(value, visit) }
        else -> Unit
    }
}

internal fun first(e: JsonElement, name: String): JsonElement? = when (e) {
    is JsonArray -> e.firstNotNullOfOrNull { first(it, name) }
    is JsonObject -> e[name] ?: e.values.firstNotNullOfOrNull { first(it, name) }
    else -> null
}

internal fun JsonElement?.string() = (this as? JsonPrimitive)?.contentOrNull
internal fun parts(e: JsonElement?): List<JsonObject> = ((e as? JsonObject)?.get("runs") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
internal fun runs(e: JsonElement?): String = parts(e).joinToString("") { it["text"].string().orEmpty() }
internal fun biggest(e: JsonElement): String? = (first(e, "thumbnails") as? JsonArray)?.lastOrNull()?.let { (it as? JsonObject)?.get("url").string() }

private fun goes(e: JsonElement?): String? = ((e as? JsonObject)?.get("navigationEndpoint") as? JsonObject)?.get("browseEndpoint")?.let { (it as? JsonObject)?.get("browseId") }.string()
internal fun isArtist(browseId: String?) = browseId?.startsWith("UC") == true
private val Clock = Regex("""\d+(:\d\d)+""")
internal fun clock(text: String): Long = Clock.find(text)?.value.orEmpty().split(':').mapNotNull { it.toLongOrNull() }.fold(0L) { sum, part -> sum * 60 + part } * 1000

/** Reads YouTube Music's search and artist pages. [make] builds a song from id, title, artist, length and picture. */
internal class CatalogueReader(private val make: (String, String, String, Long, String?) -> Song) {
    private fun kind(word: String): Narrow? = when (word.trim()) {
        "Song" -> Narrow.SONGS; "Video" -> Narrow.VIDEOS; "Artist" -> Narrow.ARTISTS; "Album", "Single", "EP" -> Narrow.ALBUMS; "Playlist" -> Narrow.PLAYLISTS
        else -> null
    }

    /** The artists named in a line of text: those with pages of their own, or else its first part that is a name. */
    private fun artists(line: JsonElement?): String {
        val linked = parts(line).filter { isArtist(goes(it)) }.mapNotNull { it["text"].string() }
        if (linked.isNotEmpty()) return linked.joinToString(", ")
        return runs(line).split(" • ").firstOrNull { it.isNotBlank() && kind(it) == null && !Clock.matches(it) && !it.endsWith(" plays") && !it.endsWith(" views") }.orEmpty()
    }

    /** One line of results. [only] is what was asked for, since a narrowed search no longer says of each line what it is. */
    fun hit(node: JsonObject, only: Narrow? = null, by: String? = null): Hit? {
        val columns = (node["flexColumns"] as? JsonArray).orEmpty().map { first(it, "text") }
        val title = runs(columns.firstOrNull()).ifEmpty { return null }
        val line = columns.getOrNull(1)
        val said = runs(line)
        // A suggested artist is given without the word.
        val kind = kind(said.substringBefore(" • ")) ?: only?.takeIf { it != Narrow.ALL } ?: Narrow.ARTISTS.takeIf { isArtist(goes(node)) } ?: return null
        val thumb = node["thumbnail"]?.let(::biggest)
        val about = said.substringAfter(" • ", said).ifEmpty { said }
        val video = (node["playlistItemData"] as? JsonObject)?.get("videoId").string() ?: node["overlay"]?.let { first(it, "videoId") }.string()
        if (kind == Narrow.SONGS || kind == Narrow.VIDEOS) {
            val artist = artists(line).ifEmpty { by.orEmpty() }
            return Hit(kind, title, about, thumb, make(video ?: return null, title, artist, columns.drop(1).firstNotNullOfOrNull { clock(runs(it)).takeIf { ms -> ms > 0 } } ?: 0, thumb))
        }
        val page = goes(node) ?: return null
        val fits = when (kind) { Narrow.ARTISTS -> isArtist(page); Narrow.ALBUMS -> page.startsWith("MPRE"); else -> page.startsWith("VL") }
        return if (fits) Hit(kind, title, if (kind == Narrow.ALBUMS) said else about, thumb, browseId = page) else null
    }

    private fun lists(e: JsonElement): ArtistLists {
        val ids = ArrayList<String>()
        walk(e) { name, node -> if (name == "watchPlaylistEndpoint" || name == "watchEndpoint") node["playlistId"].string()?.let(ids::add) }
        return ArtistLists(ids.firstOrNull { it.startsWith("RDAO") }, ids.firstOrNull { it.startsWith("RDEM") })
    }

    fun search(page: JsonObject, only: Narrow = Narrow.ALL): Found {
        val card = first(page, "musicCardShelfRenderer") as? JsonObject
        var top: Hit? = null
        val under = ArrayList<Song>()
        if (card != null) {
            val said = runs(card["subtitle"])
            val title = runs(card["title"])
            val kind = kind(said.substringBefore(" • "))
            val thumb = card["thumbnail"]?.let(::biggest)
            val go = parts(card["title"]).firstOrNull()
            val video = go?.get("navigationEndpoint")?.let { first(it, "videoId") }.string() ?: card["onTap"]?.let { first(it, "videoId") }.string()
            val about = said.substringAfter(" • ", "")
            top = when {
                kind == null || title.isEmpty() -> null
                kind == Narrow.SONGS || kind == Narrow.VIDEOS -> video?.let { Hit(kind, title, about, thumb, make(it, title, artists(card["subtitle"]), clock(said), thumb)) }
                else -> (goes(go) ?: card["onTap"]?.let { first(it, "browseId") }.string())?.let { Hit(kind, title, if (kind == Narrow.ALBUMS) said else about, thumb, browseId = it) }
            }
            (card["contents"] as? JsonArray).orEmpty().forEach { entry ->
                ((entry as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject)?.let { hit(it, by = title) }?.song?.let(under::add)
            }
        }
        val hits = ArrayList<Hit>()
        (first(page, "sectionListRenderer") as? JsonObject)?.get("contents")?.let { sections ->
            (sections as? JsonArray).orEmpty().filter { (it as? JsonObject)?.containsKey("musicCardShelfRenderer") != true }
                .forEach { walk(it) { name, node -> if (name == "musicResponsiveListItemRenderer") hit(node, only)?.let(hits::add) } }
        }
        return Found(top, card?.let(::lists), under, hits.distinctBy { it.song?.id ?: it.browseId })
    }

    /** The songs, artists and lists that come along with the words while typing. */
    fun suggested(page: JsonObject): List<Hit> {
        val hits = ArrayList<Hit>()
        walk(page) { name, node -> if (name == "musicResponsiveListItemRenderer") hit(node)?.let(hits::add) }
        return hits
    }

    fun suggestions(page: JsonObject): List<String> {
        val words = ArrayList<String>()
        walk(page) { name, node -> if (name == "searchSuggestionRenderer") runs(node["suggestion"]).takeIf { it.isNotBlank() }?.let(words::add) }
        return words.distinct()
    }

    fun artist(id: String, page: JsonObject, shelves: List<Shelf>): OnlineArtist? {
        val header = page["header"]?.let { first(it, "musicImmersiveHeaderRenderer") ?: first(it, "musicVisualHeaderRenderer") ?: first(it, "musicHeaderRenderer") } as? JsonObject ?: return null
        val name = runs(header["title"]).ifEmpty { return null }
        val shelf = first(page, "musicShelfRenderer") as? JsonObject
        val songs = (shelf?.get("contents") as? JsonArray).orEmpty().mapNotNull { ((it as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject)?.let { row -> hit(row, Narrow.SONGS, name) }?.song }
        val all = shelf?.get("bottomEndpoint")?.let { first(it, "browseId") }.string()?.takeIf { it.startsWith("VL") }
        return OnlineArtist(id, name, runs(header["monthlyListenerCount"]), runs(header["description"]), header["thumbnail"]?.let(::biggest), lists(header), songs, all, shelves)
    }

    /** Everybody who made [videoId], from the line under its name in the player's own list. */
    fun makers(videoId: String, panel: JsonObject): List<ArtistRef> {
        var found = emptyList<ArtistRef>()
        walk(panel) { name, node ->
            if (name == "playlistPanelVideoRenderer" && found.isEmpty() && node["videoId"].string() == videoId)
                found = parts(node["longBylineText"]).mapNotNull { part -> goes(part)?.takeIf(::isArtist)?.let { ArtistRef(part["text"].string().orEmpty(), it) } }
        }
        return found.distinctBy { it.id }
    }
}

/** Whether [typed] is [name] give or take a slip: "krshna" for KR$NA. */
internal fun alike(typed: String, name: String): Boolean {
    val a = plain(typed).replace(" ", "")
    val b = plain(name).replace(" ", "")
    return a.length >= 3 && b.length >= 3 && near(a, b, if (minOf(a.length, b.length) >= 7) 2 else if (minOf(a.length, b.length) >= 5) 1 else 0)
}

/** What to put on top in place of [found]'s own choice, or null to leave it. An artist called what was typed comes first, and a video gives way to a song where [audioOnly]. */
internal fun better(typed: String, found: Found, suggested: List<Hit>, audioOnly: Boolean): Hit? {
    val top = found.top
    if (top?.kind == Narrow.ARTISTS && alike(typed, top.title)) return null
    (suggested + found.hits).firstOrNull { it.kind == Narrow.ARTISTS && alike(typed, it.title) }?.let { return it.takeIf { found -> found.browseId != top?.browseId } }
    return if (audioOnly && top?.kind == Narrow.VIDEOS) (suggested + found.hits).firstOrNull { it.kind == Narrow.SONGS } else null
}

/** The artist most likely meant by [name]: the one called just that, or else the first. */
internal fun closest(name: String, hits: List<Hit>): Hit? = hits.filter { it.kind == Narrow.ARTISTS }.let { all -> all.firstOrNull { musicKey(it.title) == musicKey(name) } ?: all.firstOrNull() }
