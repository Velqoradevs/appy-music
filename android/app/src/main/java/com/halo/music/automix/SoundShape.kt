package com.halo.music.automix

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/** How loud a song is, and how much of that is bass, [RATE] times a second, both 0 to 1. For drawing, never for mixing. */
class SoundShape internal constructor(private val levels: FloatArray, private val lows: FloatArray) {
    fun level(at: Double) = read(levels, at)

    /** How far the bass stands above what it was just before: a kick, for songs whose beat is not known. */
    fun kick(at: Double): Float {
        var before = 0f
        for (i in 1..KICK) before += read(lows, at - i / RATE)
        return ((read(lows, at) - before / KICK) * 2.2f).coerceIn(0f, 1f)
    }

    private fun read(from: FloatArray, at: Double): Float {
        val x = at * RATE - 0.5
        if (x < 0 || x >= from.size) return 0f
        val i = x.toInt()
        val a = from[i]
        return a + (from.getOrElse(i + 1) { a } - a) * (x - i).toFloat()
    }

    /** Adds a song up as it is decoded, so none of its sound is kept. */
    class Maker(seconds: Double) {
        private val size = (seconds * RATE).toInt() + 1
        private val all = DoubleArray(size)
        private val low = DoubleArray(size)
        private val counts = IntArray(size)
        private var bass = 0.0

        fun add(samples: FloatArray, at: Double, rate: Int) {
            val glide = 1 - exp(-2 * PI * 150 / rate)
            for (n in samples.indices) {
                val x = samples[n].toDouble()
                bass += (x - bass) * glide
                val i = ((at + n.toDouble() / rate) * RATE).toInt()
                if (i !in 0 until size) continue
                all[i] += x * x
                low[i] += bass * bass
                counts[i]++
            }
        }

        fun finish() = SoundShape(scaled(all), scaled(low))

        /** Against the song's own loud parts, so a quiet master moves as much as a loud one. */
        private fun scaled(sums: DoubleArray): FloatArray {
            val rms = FloatArray(size) { if (counts[it] == 0) 0f else sqrt(sums[it] / counts[it]).toFloat() }
            val top = rms.sorted()[(size * 0.96).toInt().coerceAtMost(size - 1)]
            return if (top < 1e-4f) FloatArray(size) else FloatArray(size) { (rms[it] / top).coerceIn(0f, 1f) }
        }
    }

    companion object {
        const val RATE = 25.0
        private const val KICK = 8
    }
}
