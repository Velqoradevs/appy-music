package com.halo.music.library

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SongOrderTest {
    private val songs = listOf(
        Song(1, "beta", "C", "Last", 4, 500L, 2, 2020, 20, ""),
        Song(2, "Zed", "b", "First", 3, 300L, 1, 2020, 10, ""),
        Song(3, "Alpha", "a", "Last", 4, 400L, 1, 2020, 30, ""),
    )

    @Test fun sortBothDirectionsWithoutChangingSource() {
        fun check(order: SongOrder, up: List<Long>, down: List<Long> = up.reversed()) {
            assertEquals(up, order.sorted(songs, false).map { it.id })
            assertEquals(down, order.sorted(songs, true).map { it.id })
        }
        check(SongOrder.TITLE, listOf(3, 1, 2))
        check(SongOrder.ARTIST, listOf(3, 2, 1))
        check(SongOrder.ALBUM, listOf(2, 3, 1), listOf(3, 1, 2))
        check(SongOrder.ADDED, listOf(2, 1, 3))
        check(SongOrder.DURATION, listOf(2, 3, 1))
        assertEquals(listOf(1L, 2L, 3L), songs.map { it.id })
    }

    @Test fun equalMetadataKeepsEveryRecordingInStableOrder() {
        val equal = listOf(songs.first().copy(id = 7), songs.first())
        for (order in SongOrder.entries) {
            assertEquals(listOf(1L, 7L), order.sorted(equal, true).map { it.id })
            assertEquals(emptyList(), order.sorted(emptyList(), false))
        }
    }

    @Test fun oldDataAndUnknownSortKeysRemainReadable() {
        val old = Json.decodeFromString<UserData>("""{"settings":{"automix":false},"favourites":[9],"history":[8,9]}""")
        assertEquals("title", old.settings.songsSort)
        assertFalse(old.settings.songsDescending)
        assertEquals(SongOrder.TITLE, SongOrder.fromKey("unknown"))
        assertFalse(old.settings.automix)
        assertEquals(setOf(9L), old.favourites)
        assertEquals(listOf(8L, 9L), old.history)
    }

    @Test fun savedPreferenceRoundTripsWithQueueAndFavourites() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        for (order in SongOrder.entries) {
            val before = UserData(settings = Settings(songsSort = order.key, songsDescending = true),
                favourites = setOf(2L), queue = SavedQueue(listOf(5, 2, 5), 1, 1234))
            val restored = json.decodeFromString<UserData>(json.encodeToString(UserData.serializer(), before))
            assertEquals(before, restored)
            assertEquals(order, SongOrder.fromKey(restored.settings.songsSort))
        }
    }
}
