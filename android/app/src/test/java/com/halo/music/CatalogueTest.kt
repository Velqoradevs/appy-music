package com.halo.music

import com.halo.music.account.*
import com.halo.music.library.*
import com.halo.music.ui.names
import kotlinx.serialization.json.*
import kotlin.test.*

class CatalogueTest {
    private val reader = CatalogueReader { id, title, artist, ms, thumb -> Song(id.hashCode().toLong(), title, artist, "", 0, ms, 0, 0, 0, "", id, thumb) }
    private fun runs(vararg parts: Pair<String, String?>) = """{"runs":[${parts.joinToString(",") { (t, to) -> """{"text":"$t"${if (to == null) "" else ""","navigationEndpoint":{"browseEndpoint":{"browseId":"$to"}}"""}}""" }}]}"""
    private fun row(title: String, line: String, video: String? = null, page: String? = null, third: String = runs("5M plays" to null)) = """{"musicResponsiveListItemRenderer":{"flexColumns":[${listOf(runs(title to null), line, third).joinToString(",") { """{"musicResponsiveListItemFlexColumnRenderer":{"text":$it}}""" }}]
        ${if (video == null) "" else ""","playlistItemData":{"videoId":"$video"}"""}${if (page == null) "" else ""","navigationEndpoint":{"browseEndpoint":{"browseId":"$page"}}"""}}}"""
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private val page = json("""{"contents":{"sectionListRenderer":{"contents":[
        {"musicCardShelfRenderer":{"title":${runs("Seedhe Maut" to "UCabc")},"subtitle":${runs("Artist" to null, " • " to null, "12.4M monthly audience" to null)},
          "buttons":[{"command":{"watchPlaylistEndpoint":{"playlistId":"RDAOx"}}},{"command":{"watchPlaylistEndpoint":{"playlistId":"RDEMx"}}}],
          "contents":[${row("KODAK", runs("Song" to null, " • " to null, "6:04" to null), "v1")}]}},
        {"itemSectionRenderer":{"contents":[${row("Hola Amigo", runs("Song" to null, " • " to null, "KR\u0024NA" to "UC1", " & " to null, "Seedhe Maut" to "UCabc"), "v2")}]}},
        {"itemSectionRenderer":{"contents":[${row("King", runs("Artist" to null, " • " to null, "38.8M monthly audience" to null), page = "UC2")}]}},
        {"itemSectionRenderer":{"contents":[${row("Lunch Break", runs("Album" to null, " • " to null, "Seedhe Maut" to "UCabc"), page = "MPREb_1")}]}},
        {"itemSectionRenderer":{"contents":[${row("Some Show", runs("Podcast" to null), page = "MPSP1")}]}}
    ]}}}""")

    @Test fun readsTheArtistOnTopAndWhatFollows() {
        val found = reader.search(page)
        assertEquals("Seedhe Maut", found.top?.title); assertEquals("UCabc", found.top?.browseId); assertEquals("12.4M monthly audience", found.top?.about)
        assertEquals("RDAOx", found.lists?.shuffle); assertEquals("RDEMx", found.lists?.mix)
        found.topSongs.single().let { assertEquals("Seedhe Maut", it.artist); assertEquals(364_000, it.durationMs) }
        assertEquals("KR\$NA, Seedhe Maut", found.of(Narrow.SONGS).single().song?.artist)
        assertEquals(listOf("King"), found.of(Narrow.ARTISTS).map { it.title })
        assertEquals("MPREb_1", found.of(Narrow.ALBUMS).single().browseId)
        assertEquals(3, found.hits.size)
    }
    @Test fun narrowedLinesDoNotSayWhatTheyAre() {
        val song = json(row("Nanchaku", runs("Seedhe Maut" to "UCabc", " • " to null, "Nayaab" to "MPREb_2", " • " to null, "3:21" to null), "v3"))["musicResponsiveListItemRenderer"]!!.jsonObject
        assertNull(reader.hit(song)); assertEquals("Seedhe Maut", reader.hit(song, Narrow.SONGS)?.song?.artist); assertEquals(201_000, reader.hit(song, Narrow.SONGS)?.song?.durationMs)
    }
    @Test fun findsWhoMadeASong() {
        val panel = json("""{"a":[{"playlistPanelVideoRenderer":{"videoId":"v9","longBylineText":${runs("Pritam" to "UC1", ", " to null, "Arijit Singh" to "UC2", " • " to null, "Album" to "MPREb_3")}}},{"playlistPanelVideoRenderer":{"videoId":"other","longBylineText":${runs("X" to "UC7")}}}]}""")
        assertEquals(listOf("UC1", "UC2"), reader.makers("v9", panel).map { it.id })
    }
    @Test fun picksTheArtistOfThatName() {
        val all = listOf(Hit(Narrow.ARTISTS, "KR\$NA", "", null, browseId = "a"), Hit(Narrow.ARTISTS, "Kr\$na ", "", null, browseId = "b"), Hit(Narrow.ARTISTS, "King", "", null, browseId = "c"))
        assertEquals("c", closest("king", all)?.browseId); assertEquals("a", closest("nobody", all)?.browseId); assertNull(closest("x", emptyList()))
    }
    @Test fun anArtistCalledWhatWasTypedGoesOnTop() {
        val rapper = Hit(Narrow.ARTISTS, "KR\$NA", "242M monthly audience", null, browseId = "UC1")
        val song = Hit(Narrow.SONGS, "Tu Mil Jaaye", "", null, browseId = null)
        val list = Found(Hit(Narrow.PLAYLISTS, "Jai Shri Krishna", "", null, browseId = "VL1"))
        assertEquals(rapper, better("krshna", list, listOf(song, rapper), true))
        assertEquals(rapper, better("krshna", Found(Hit(Narrow.ARTISTS, "Krishna Das", "", null, browseId = "UC9")), listOf(rapper), true))
        assertNull(better("honey sing", Found(Hit(Narrow.ARTISTS, "Yo Yo Honey Singh", "", null, browseId = "UC8")), listOf(rapper), true))
        assertNull(better("krishna bhajan", list, listOf(song, rapper), true))
        val video = Found(Hit(Narrow.VIDEOS, "Tu Mil Jaaye", "", null))
        assertEquals(song, better("tu mil jaye", video, listOf(song), true)); assertNull(better("tu mil jaye", video, listOf(song), false))
        assertNull(better("king", Found(Hit(Narrow.ARTISTS, "King", "", null, browseId = "UC2")), listOf(rapper), true))
        assertTrue(alike("ap dilon", "AP Dhillon")); assertFalse(alike("ap", "AP Dhillon")); assertFalse(alike("red", "ked"))
    }
    @Test fun suggestedArtistsAreGivenWithoutTheWord() {
        assertEquals(Narrow.ARTISTS, reader.suggested(json("""{"contents":[${row("KR\u0024NA", runs("242M monthly audience" to null), page = "UC1")}]}""")).single().kind)
    }
    @Test fun splitsNames() {
        assertEquals(listOf("Pritam", "Arijit Singh", "Amitabh Bhattacharya"), names("Pritam, Arijit Singh & Amitabh Bhattacharya"))
        assertEquals(listOf("Seedhe Maut"), names("Seedhe Maut"))
    }
    @Test fun ownLibraryForgivesSpellingAndOrder() {
        fun s(q: String, title: String, artist: String) = score(plain(q), title to 5, artist to 4)
        assertTrue(s("beyonce halo", "Halo", "Beyoncé") > 0)
        assertTrue(s("blindng lights", "Blinding Lights", "The Weeknd") > 0)
        assertTrue(s("weeknd blinding", "Blinding Lights", "The Weeknd") > 0)
        assertEquals(0, s("blinding adele", "Blinding Lights", "The Weeknd"))
        assertTrue(s("halo", "Halo", "Beyoncé") > s("halo", "Halogen Dreams", "Someone"))
        assertTrue(s("तू मिल", "तू मिल जाए", "Sachin-Jigar") > 0)
        assertEquals(0, s("", "Halo", "Beyoncé"))
    }
}
