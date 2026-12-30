package com.halo.music

import com.halo.music.library.Settings
import com.halo.music.ui.*
import kotlin.test.*

class MotionTest {
    @Test fun sortingKeepsWhatIsNotShownInPlace() {
        assertEquals(listOf(3, 9, 1, 2), resorted(listOf(1, 9, 2, 3), listOf(3, 1, 2)))
        assertEquals(listOf(1, 2, 3), resorted(listOf(1, 2, 3), emptyList()))
        // A song that was removed while another was in hand.
        assertEquals(listOf(1, 3), resorted(listOf(1, 3), listOf(3, 2, 1)))
    }
    @Test fun rowsLeaveAndArriveGradually() {
        assertEquals(0f, gone(200f, 260f, 100f, 120f))
        assertEquals(0.5f, gone(70f, 130f, 100f, 120f))
        assertEquals(1f, gone(20f, 80f, 100f, 120f))
        assertEquals(0f, coming(200f, 260f, 1000f, 120f))
        assertEquals(0.5f, coming(970f, 1030f, 1000f, 120f))
        // Something taller than the page only fades over its last stretch.
        assertEquals(0f, gone(-900f, 300f, 100f, 120f))
        assertEquals(0f, gone(0f, 0f, 100f, 120f))
    }
    @Test fun pullGivesLessTheFurtherItGoes() {
        assertTrue(rubber(0f, 10f, 100f) > rubber(80f, 10f, 100f) - 80f)
        assertEquals(100f, rubber(100f, 500f, 100f))
    }
    @Test fun drawerFollowsTheFlickBeforeThePlace() {
        assertTrue(opens(0.1f, 3f)); assertFalse(opens(0.9f, -3f)); assertTrue(opens(0.6f, 0f)); assertFalse(opens(0.2f, 0.4f))
    }
    @Test fun scrollMotionIsOneOfTheHeavyEffects() {
        assertTrue(Settings().allEffects); assertFalse(Settings().copy(scrollMotion = false).allEffects)
        assertFalse(Settings().withEffects(false).scrollMotion); assertFalse(Settings().eased(3).scrollMotion); assertTrue(Settings().eased(1).scrollMotion)
    }
}
