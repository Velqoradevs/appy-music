/* Request shape and signing after BitChord's Innertube client (GPL-3.0-or-later). */
package com.halo.music.account

import com.halo.music.library.Song
import com.halo.music.online.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@Serializable
data class GoogleSession(
    val cookie: String, val pageId: String?, val dataSyncId: String?, val authUser: String,
    val visitorData: String?, val clientVersion: String?,
)

/** One tile of a feed: a song to play, or a playlist or album to open. */
@Serializable
class FeedItem(val title: String, val subtitle: String, val thumb: String?, val song: Song?, val browseId: String?)
@Serializable
class Shelf(val title: String, val items: List<FeedItem>)

/** A playlist somebody made, not one of YouTube Music's own such as Liked Music. */
internal fun ownList(id: String) = Regex("(VL)?PL[\\w-]+").matches(id)

/** YouTube Music's pages: anybody's while nobody is signed in, and the listener's own feed, playlists and likes once they are. */
class GoogleAccount(private val secure: SecureStore, private val youtube: YouTubeMusic) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _session = MutableStateFlow(secure.get("google")?.let { runCatching { json.decodeFromString<GoogleSession>(it) }.getOrNull() })
    val session: StateFlow<GoogleSession?> = _session

    fun signIn(session: GoogleSession) {
        secure.put("google", json.encodeToString(GoogleSession.serializer(), session))
        _session.value = session
    }

    fun signOut() {
        secure.put("google", null)
        LoginActivity.forget()
        _session.value = null
    }

    /** The home page, with the shelves that only come as it is scrolled. */
    suspend fun home(): List<Shelf> = withContext(Dispatchers.IO) {
        var page = browse("FEmusic_home")
        val found = ArrayList(shelves(page))
        repeat(4) {
            val next = sectionsAfter(page) ?: return@withContext found
            page = runCatching { post("browse") { put("continuation", next) } }.getOrNull() ?: return@withContext found
            found += shelves(page)
        }
        found
    }

    /** New albums, what is trending and new videos. */
    suspend fun explore(): List<Shelf> = withContext(Dispatchers.IO) { shelves(browse("FEmusic_explore")) }

    suspend fun stationTracks(id: String, audioOnly: Boolean): List<Song> = withContext(Dispatchers.IO) {
        panelSongs(post("next") { put("videoId", id); put("playlistId", "RDAMVM$id") }, audioOnly)
    }

    private fun panelSongs(panel: JsonObject, audioOnly: Boolean): List<Song> {
        val songs = mutableListOf<Song>()
        walk(panel) { key, node ->
            if (key == "playlistPanelVideoRenderer") {
                val video = node["videoId"].string()
                val title = runs(node["title"])
                val artist = runs(node["longBylineText"]).substringBefore(" • ")
                val type = first(node, "musicVideoType").string()
                if (video != null && title.isNotBlank() && (!audioOnly || type == null || type == "MUSIC_VIDEO_TYPE_ATV"))
                    songs.add(youtube.online(video, title, artist, clock(runs(node["lengthText"])), node["thumbnail"]?.let(::biggest)))
            }
        }
        return songs.distinctBy { it.id }
    }

    // ---- Search and artists ----

    private val reader = CatalogueReader(youtube::online)
    /** The last few answers: going back to one, or typing a word again, shows it at once. */
    private val answers = object : LinkedHashMap<String, Pair<Long, Found>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Pair<Long, Found>>) = size > 40
    }

    fun answered(query: String, only: Narrow): Found? = synchronized(answers) { answers["$only|$query"]?.takeIf { System.currentTimeMillis() - it.first < 15 * 60_000 }?.second }

    suspend fun search(query: String, only: Narrow): Found = answered(query, only) ?: withContext(Dispatchers.IO) {
        kotlinx.coroutines.coroutineScope {
            val hints = if (only == Narrow.ALL) async { runCatching { reader.suggested(post("music/get_search_suggestions") { put("input", query) }) }.getOrDefault(emptyList()) } else null
            val found = reader.search(post("search") { put("query", query); only.ask?.let { put("params", it) } }, only)
            val top = hints?.let { better(query, found, it.await(), com.halo.music.HaloApp.get().store.data.value.settings.musicOnly) }
            when (top?.kind) {
                null -> found
                // The card needs the artist's own lists and songs, which only their page has.
                Narrow.ARTISTS -> runCatching { artist(top.browseId!!) }.getOrNull().let { Found(top, it?.lists ?: ArtistLists(null, null), it?.songs.orEmpty().take(3), listOfNotNull(found.top) + found.hits.filter { h -> h.browseId != top.browseId }) }
                else -> Found(top, null, found.topSongs.filter { it.id != top.song?.id }, found.hits)
            }
        }
    }.also { if (!it.empty) synchronized(answers) { answers["$only|$query"] = System.currentTimeMillis() to it } }

    suspend fun suggestions(typed: String): List<String> = withContext(Dispatchers.IO) { reader.suggestions(post("music/get_search_suggestions") { put("input", typed) }) }

    suspend fun artist(id: String): OnlineArtist = withContext(Dispatchers.IO) {
        val page = browse(id)
        reader.artist(id, page, shelves(page)) ?: throw IOException("YouTube Music has no page for this artist")
    }

    /** Everybody who made a song, each with a page of their own. */
    suspend fun makers(videoId: String): List<ArtistRef> = withContext(Dispatchers.IO) { reader.makers(videoId, post("next") { put("videoId", videoId); put("playlistId", "RDAMVM$videoId") }) }

    suspend fun artistNamed(name: String): String = closest(name, search(name, Narrow.ARTISTS).hits)?.browseId ?: throw IOException("YouTube Music has no page for $name")

    /** The songs of one of an artist's own endless lists. */
    suspend fun listed(list: String, audioOnly: Boolean): List<Song> = withContext(Dispatchers.IO) {
        val panel = post("next") { put("playlistId", list); if (list.startsWith("RDAO")) put("params", "wAEB8gECGAE%3D") else put("params", "wAEB") }
        panelSongs(panel, audioOnly).ifEmpty { panelSongs(panel, false) }
    }

    private fun sectionsAfter(page: JsonObject): String? {
        var token: String? = null
        walk(page) { name, node -> if (name == "nextContinuationData") token = node["continuation"].string() ?: token }
        return token
    }

    private fun signedIn() { if (_session.value == null) throw IOException("Sign in to YT Music first") }

    suspend fun playlists(): List<FeedItem> = withContext(Dispatchers.IO) {
        signedIn()
        val items = ArrayList<FeedItem>()
        walk(browse("FEmusic_liked_playlists")) { name, node -> if (name == "musicTwoRowItemRenderer") tile(node)?.takeIf { it.browseId?.startsWith("VL") == true }?.let(items::add) }
        listOf(FeedItem("Liked Music", "Songs you liked on YouTube Music", null, null, "VLLM")) + items.filter { it.browseId != "VLLM" }
    }

    /** Every song of a playlist or album, a page at a time. */
    suspend fun songs(browseId: String): List<Song> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<Long, Song>()
        var page = browse(browseId)
        // An album's rows carry no cover of their own; the page's does for all of them.
        val cover = biggest(page)
        repeat(40) {
            walk(page) { name, node -> if (name == "musicResponsiveListItemRenderer") row(node, cover)?.let { found.putIfAbsent(it.id, it) } }
            val next = continuation(page) ?: return@withContext found.values.toList()
            page = post("browse") { put("continuation", next) }
        }
        found.values.toList()
    }

    suspend fun like(videoId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        signedIn()
        post(if (liked) "like/like" else "like/removelike") { putJsonObject("target") { put("videoId", videoId) } }
        Unit
    }

    /** Makes a private playlist of [videos] in the account, and gives back its id. */
    suspend fun createPlaylist(title: String, videos: List<String>): String = withContext(Dispatchers.IO) {
        signedIn()
        val answer = post("playlist/create") {
            put("title", title.filter { it != '<' && it != '>' }.take(150).ifBlank { "Appy Music" })
            put("description", "")
            put("privacyStatus", "PRIVATE")
            putJsonArray("videoIds") { videos.take(BATCH).forEach { add(it) } }
        }
        val id = (answer["playlistId"] ?: first(answer, "playlistId")).string() ?: throw IOException("YouTube Music did not make the playlist")
        videos.drop(BATCH).chunked(BATCH).forEach { add(id, it, "YouTube Music stopped adding songs part of the way") }
        id
    }

    private fun add(id: String, videos: List<String>, trouble: String) {
        val edit = post("browse/edit_playlist") {
            put("playlistId", id.removePrefix("VL"))
            putJsonArray("actions") { videos.forEach { video -> addJsonObject { put("action", "ACTION_ADD_VIDEO"); put("addedVideoId", video) } } }
        }
        // It refuses with a cheerful 200, so the words count as well.
        edit["status"].string()?.let { if (it != "STATUS_SUCCEEDED") throw IOException(trouble) }
    }

    suspend fun addToPlaylist(id: String, video: String) = withContext(Dispatchers.IO) {
        signedIn()
        add(id, listOf(video), "YouTube Music did not add the song. Only the playlist's owner can.")
    }

    /** Takes a playlist out of the account, and so off every device. */
    suspend fun deletePlaylist(id: String) = withContext(Dispatchers.IO) {
        signedIn()
        if (!ownList(id)) throw IOException("This playlist cannot be deleted")
        val answer = post("playlist/delete") { put("playlistId", id.removePrefix("VL")) }
        if (answer["error"] != null) throw IOException("Only the playlist's owner can delete it")
    }

    // ---- Requests ----

    /** How [videoId] may be played, asked as the listener where they are signed in. [stamp] says which player will read the answer. */
    internal fun player(videoId: String, stamp: Int): JsonObject = post("player") {
        put("videoId", videoId)
        put("contentCheckOk", true)
        put("racyCheckOk", true)
        putJsonObject("playbackContext") { putJsonObject("contentPlaybackContext") { put("signatureTimestamp", stamp) } }
    }

    private fun browse(id: String) = post("browse") { put("browseId", id) }

    private fun post(path: String, body: JsonObjectBuilder.() -> Unit): JsonObject {
        val s = _session.value
        val version = s?.clientVersion ?: "1.20250101.01.00"
        val visitorId = s?.visitorData ?: visitor
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") { put("clientName", "WEB_REMIX"); put("clientVersion", version); put("hl", "en"); put("gl", java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"); visitorId?.let { put("visitorData", it) } }
                if (s != null) putJsonObject("user") { (s.pageId ?: s.dataSyncId?.substringBefore("||"))?.let { put("onBehalfOfUser", it) } }
            }
            body()
        }
        val c = URL("$ORIGIN/youtubei/v1/$path?prettyPrint=false").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 12_000
        c.readTimeout = 20_000
        mapOf(
            "Content-Type" to "application/json", "Origin" to ORIGIN, "X-Origin" to ORIGIN, "Referer" to "$ORIGIN/", "X-YouTube-Client-Name" to "67", "X-YouTube-Client-Version" to version,
            "User-Agent" to YouTubeMusic.USER_AGENT,
        ).forEach(c::setRequestProperty)
        if (s != null) mapOf("Cookie" to s.cookie, "Authorization" to signature(s.cookie), "X-Goog-AuthUser" to s.authUser).forEach(c::setRequestProperty)
        s?.pageId?.let { c.setRequestProperty("X-Goog-PageId", it) }
        visitorId?.let { c.setRequestProperty("X-Goog-Visitor-Id", it) }
        c.outputStream.use { it.write(payload.toString().encodeToByteArray()) }
        if (c.responseCode == 401 || c.responseCode == 403) {
            throw if (s != null) com.halo.music.online.SessionExpired() else IOException("YouTube Music refused the request (HTTP ${c.responseCode})")
        }
        if (c.responseCode != 200) throw IOException("YouTube Music answered ${c.responseCode}")
        return json.parseToJsonElement(c.inputStream.use { it.readBytes().decodeToString() }).jsonObject.also {
            // A visitor keeps the name it was given, so one page carries on from the last.
            if (s == null) visitor = (it["responseContext"] as? JsonObject)?.get("visitorData").string() ?: visitor
        }
    }

    @Volatile private var visitor: String? = null

    /** Google's own scheme for its web pages: a dated hash of one cookie, so the cookie proves itself. */
    private fun signature(cookie: String): String {
        val jar = cookie.split(';').associate { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }
        val sid = listOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID").firstNotNullOfOrNull { jar[it]?.ifEmpty { null } } ?: throw IOException("Not signed in")
        val now = System.currentTimeMillis() / 1000
        val hash = MessageDigest.getInstance("SHA-1").digest("$now $sid $ORIGIN".encodeToByteArray()).joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${now}_$hash"
    }

    private fun continuation(page: JsonObject): String? {
        var token: String? = null
        walk(page) { name, node -> if (name == "continuationItemRenderer") token = first(node, "token").string() ?: token }
        return token
    }

    private fun shelves(page: JsonObject): List<Shelf> {
        val shelves = ArrayList<Shelf>()
        walk(page) { name, node ->
            if (name == "musicCarouselShelfRenderer") {
                val title = node["header"]?.let { first(it, "title") }.let(::runs)
                val items = (node["contents"] as? JsonArray).orEmpty().mapNotNull { entry ->
                    val o = entry as? JsonObject
                    (o?.get("musicTwoRowItemRenderer") as? JsonObject)?.let(::tile)
                        ?: (o?.get("musicResponsiveListItemRenderer") as? JsonObject)?.let { row(it, null) }?.let { FeedItem(it.title, it.artist, it.thumb, it, null) }
                }
                if (items.isNotEmpty()) shelves += Shelf(title, items)
            }
        }
        return shelves
    }

    private fun tile(node: JsonObject): FeedItem? {
        val title = runs(node["title"]).ifEmpty { return null }
        val subtitle = runs(node["subtitle"])
        val thumb = node["thumbnailRenderer"]?.let(::biggest)
        val go = node["navigationEndpoint"] as? JsonObject
        val video = go?.get("watchEndpoint")?.let { first(it, "videoId") }.string()
        val browse = go?.get("browseEndpoint")?.let { first(it, "browseId") }.string()
        val song = video?.let { youtube.online(it, title, subtitle.split(" • ").firstOrNull { p -> p != "Song" && p != "Video" }.orEmpty(), 0, thumb) }
        // Podcast pages have nothing to open here.
        return if (song == null && browse?.let { it.startsWith("VL") || it.startsWith("MPRE") || isArtist(it) } != true) null else FeedItem(title, subtitle, thumb, song, browse)
    }

    private fun row(node: JsonObject, cover: String?): Song? {
        val video = (node["playlistItemData"] as? JsonObject)?.get("videoId").string() ?: node["overlay"]?.let { first(it, "videoId") }.string() ?: return null
        val columns = (node["flexColumns"] as? JsonArray).orEmpty().map { runs(first(it, "text")) }
        val title = columns.firstOrNull()?.ifEmpty { null } ?: return null
        val length = (node["fixedColumns"] as? JsonArray)?.firstOrNull()?.let { runs(first(it, "text")) }.orEmpty()
        val ms = length.split(':').mapNotNull { it.toLongOrNull() }.fold(0L) { sum, part -> sum * 60 + part } * 1000
        return youtube.online(video, title, columns.getOrNull(1).orEmpty().split(" • ").first(), ms, node["thumbnail"]?.let(::biggest) ?: cover)
    }

    private companion object { const val ORIGIN = "https://music.youtube.com"; const val BATCH = 100 }
}
