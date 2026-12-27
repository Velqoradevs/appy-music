package com.halo.music

import com.halo.music.library.SavedDac
import com.halo.music.library.Settings
import com.halo.music.player.Dac
import org.junit.Assert.assertEquals
import org.junit.Test

class DacTest {
    private val mine = SavedDac("262a:0001", "Desk DAC", way = 1, convert = false, fixed = true)
    private val settings = Settings(dac = 0, dacConvert = true, dacFixed = false, dacs = listOf(mine))

    @Test fun anAddedDacUsesItsOwnChoices() =
        assertEquals(Dac.Use(1, convert = false, fixed = true), Dac.use(settings, Dac.Attached("262a:0001", "whatever it says")))

    @Test fun anotherDacNeverGetsFullLevelFromThisOne() =
        assertEquals(Dac.Use(0, convert = true, fixed = false), Dac.use(settings, Dac.Attached("1234:5678", "Other")))

    @Test fun nothingConnectedUsesTheGeneralChoice() =
        assertEquals(Dac.Use(0, convert = true, fixed = false), Dac.use(settings, null))
}
