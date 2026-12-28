package com.halo.music

import com.halo.music.account.ownList
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnListTest {
    /** Liked Music, history, albums and mixes must never be offered for deletion. */
    @Test fun onlyListsSomebodyMadeCanBeDeleted() {
        assertTrue(ownList("VLPLabc_12-3"))
        assertTrue(ownList("PLabc"))
        for (id in listOf("VLLM", "LM", "FEmusic_history", "MPREb_123", "VLRDAMVM123", "VLOLAK5uy_1", "VLPL", "VLPLabc/../x")) assertFalse(ownList(id), id)
    }
}
