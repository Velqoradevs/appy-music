package com.halo.music

import com.halo.music.player.playbackFailure
import com.halo.music.player.retryPosition
import java.io.IOException
import kotlin.test.*

class PlaybackRetryTest {
    @Test fun retryOnlyFailedSelection() {
        assertEquals(0L, retryPosition(1L to 0L, 1L, false))
        assertEquals(1200L, retryPosition(2L to 1200L, 2L, false))
        assertNull(retryPosition(1L to 0L, 2L, false))
        assertNull(retryPosition(1L to 0L, 1L, true))
        assertNull(retryPosition(null, 1L, false))
    }
    @Test fun messages() {
        assertTrue(playbackFailure(IOException("YouTube probably temporarily blocked"), true).contains("Sign in under Accounts"))
        assertTrue(playbackFailure(IOException("YouTube probably temporarily blocked"), true, signedIn = true).contains("later"))
        assertTrue(playbackFailure(IOException("network", IOException("HTTP 429")), true).contains("later"))
        assertTrue(playbackFailure(null, false).contains("Offline"))
        assertTrue(playbackFailure(IOException("timeout"), true).contains("Play"))
    }
}
