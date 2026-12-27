package com.halo.music

import com.halo.music.ui.SavedLyrics
import com.halo.music.ui.SongLyrics
import com.music.bitchord.data.lyrics.LrcLib
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.Lyricsfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LyricsfileTest {
    private val sample = """
version: '1.0'
metadata:
  title: Example
lines:
- text: Hello
  start_ms: 1000
  end_ms: 1900
  words:
  - text: Hello
    start_ms: 1050
- text: I've been here, waiting
  start_ms: 2000
  end_ms: 4000
  words:
  - text: 'I''ve '
    start_ms: 2010
  - text: 'been '
    start_ms: 2400
  - text: 'here, '
    start_ms: 2800
    end_ms: 3100
  - text: wait
    start_ms: 3200
  - text: ing
    start_ms: 3500
- text: >-
    A line so long that it was
    folded over two rows
  start_ms: 5000
- text: "Quoted: \"yes\""
  start_ms: 7000
plain: |
  nothing from here on
  - text: not a line
""".trimStart()

    @Test fun readsLinesAndWords() {
        val lines = Lyricsfile.parse(sample)
        assertEquals(listOf("Hello", "I've been here, waiting", "A line so long that it was folded over two rows", "Quoted: \"yes\""), lines.map { it.text })
        assertEquals(listOf("I've" to 2400L, "been" to 2800L, "here," to 3100L, "waiting" to 4000L), lines[1].words.map { it.text to it.endMs })
        assertTrue(lines[2].words.isEmpty())
        assertTrue(Lyricsfile.parse("[00:01.00] an lrc file").isEmpty())
    }

    @Test fun savedLyricsComeBackAsTheyWere() {
        val lines = Lyricsfile.parse(sample).mapIndexed { i, l -> if (i == 1) l.copy(background = LyricLine(2500, "ooh")) else l }
        val back = SavedLyrics.decode(SavedLyrics.encode(SongLyrics("LRCLIB", lines, true)))
        assertEquals(lines, back.lines)
        assertEquals("LRCLIB", back.source)
    }

    /** Asks the real service, so only when told to: LIVE_LINKS=1. */
    @Test fun realSongs() {
        assumeTrue(System.getenv("LIVE_LINKS") == "1")
        listOf(Triple("Blinding Lights", "The Weeknd", 200), Triple("Espresso", "Sabrina Carpenter", 175), Triple("Kesariya", "Arijit Singh", 268), Triple("Tum Hi Ho", "Arijit Singh", 262), Triple("Naach Meri Jaan", "Pritam", 287)).forEach { (title, artist, seconds) ->
            val lines = runBlocking { LrcLib.lyrics(title, artist, seconds * 1000L) }
            println("LIVE $title: ${lines?.size ?: 0} lines, ${lines?.count { it.isWordSynced } ?: 0} by word")
            assertTrue(title, !lines.isNullOrEmpty() && lines.last().timeMs < seconds * 1000L)
        }
    }
}
