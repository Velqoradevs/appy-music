package com.halo.music

import com.halo.music.automix.SoundShape
import com.halo.music.ui.edgeSpot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundShapeTest {
    private val rate = 8_000

    /** Silence, but for 80 ms of 60 Hz at every whole second, handed over in uneven chunks as a decoder does. */
    private fun kicks() = SoundShape.Maker(6.0).apply {
        val song = FloatArray(rate * 6) { i -> if (i % rate < rate * 0.08) sin(2 * PI * 60 * i / rate).toFloat() * 0.3f else 0f }
        var at = 0
        while (at < song.size) { val n = minOf(1_111, song.size - at); add(song.copyOfRange(at, at + n), at.toDouble() / rate, rate); at += n }
    }.finish()

    @Test fun soundIsWhereItWasPlayed() {
        val shape = kicks()
        for (second in 1..5) {
            assertTrue(shape.level(second + 0.05) > 0.6f, "loud at $second")
            assertTrue(shape.kick(second + 0.05) > 0.6f, "kick at $second")
            assertTrue(shape.level(second + 0.5) < 0.05f, "quiet after $second")
            assertEquals(0f, shape.kick(second + 0.6))
        }
        assertEquals(0f, shape.level(-1.0))
        assertEquals(0f, shape.level(99.0))
    }

    @Test fun silenceStaysStill() {
        val shape = SoundShape.Maker(2.0).apply { add(FloatArray(rate * 2), 0.0, rate) }.finish()
        assertEquals(0f, shape.level(1.0))
        assertEquals(0f, shape.kick(1.0))
    }

    @Test fun barsGoEvenlyRoundTheCover() {
        val spots = List(92) { edgeSpot((it + 0.5f) / 92, 250f, 250f, 18f, 13f) }
        spots.forEachIndexed { i, a ->
            assertEquals(1f, hypot(a.outX, a.outY), 0.001f)
            val b = spots[(i + 1) % spots.size]
            assertTrue(hypot(a.x - b.x, a.y - b.y) in 9f..12.5f, "step $i")
            // The two sides mirror each other.
            val m = spots[91 - i]
            assertTrue(abs(a.x + m.x - 250f) < 0.1f && abs(a.y - m.y) < 0.1f, "mirror $i")
        }
    }

    @Test fun aHalfHeardSongIsMeasuredByWhatWasHeard() {
        val tone = FloatArray(rate * 4) { i -> sin(2 * PI * 200 * i / rate).toFloat() * 0.1f }
        val maker = SoundShape.Maker(100.0)
        maker.add(tone, 50.0, rate, 51.0, 100.0)
        val shape = maker.finish()
        assertTrue(shape.level(52.0) > 0.95f)
        assertEquals(0f, shape.level(50.5))
        assertEquals(0f, shape.level(10.0))
    }
}
