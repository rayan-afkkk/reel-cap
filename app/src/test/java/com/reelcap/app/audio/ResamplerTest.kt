package com.reelcap.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ResamplerTest {
    private fun tone(hz: Double, rate: Int, n: Int) = FloatArray(n) { sin(2 * PI * hz * it / rate).toFloat() }

    private fun change(x: FloatArray, from: Int, to: Int, piece: Int = 1024): FloatArray {
        val out = AudioDecoder.FloatBuffer()
        val r = Resampler(from, to)
        var i = 0
        while (i < x.size) { val n = minOf(piece, x.size - i); r.push(x.copyOfRange(i, i + n), n, out); i += n }
        r.finish(out)
        return out.toArray()
    }

    private val pairs = listOf(48_000 to 16_000, 44_100 to 16_000, 48_000 to 44_100, 22_050 to 16_000, 8_000 to 16_000, 44_056 to 16_000, 16_000 to 16_000)

    @Test fun aToneComesOutWhereItWas() {
        for ((from, to) in pairs) {
            val y = change(tone(1000.0, from, from), from, to)
            assertEquals("$from to $to", to.toDouble(), y.size.toDouble(), 2.0)
            // In time with the pictures: not a sample early or late.
            for (i in 200 until to - 200) assertEquals("$from to $to at $i", sin(2 * PI * 1000 * i / to).toFloat(), y[i], 0.01f)
        }
    }

    @Test fun whatDoesNotFitIsLeftOut() {
        for ((from, to) in listOf(48_000 to 16_000, 44_100 to 16_000)) {
            val y = change(tone(10_500.0, from, from), from, to)
            assertTrue((200 until to - 200).maxOf { abs(y[it]) } < 0.004f)
            // While what fits stays: the s sounds of a voice.
            val s = change(tone(6_500.0, from, from), from, to)
            assertTrue((200 until to - 200).maxOf { abs(s[it]) } > 0.97f)
        }
    }

    @Test fun theSizeOfThePiecesDoesNotMatter() {
        val x = FloatArray(30_000) { (sin(it * 0.02) * 0.5 + sin(it * 0.33) * 0.3).toFloat() }
        val a = change(x, 44_100, 16_000, 1024)
        for (p in listOf(1, 7, 333, 30_000)) {
            val b = change(x, 44_100, 16_000, p)
            assertEquals(a.size, b.size)
            for (i in a.indices) assertEquals(a[i], b[i], 1e-6f)
        }
    }

    @Test fun silenceAndNothing() {
        assertTrue(change(FloatArray(5000), 48_000, 16_000).all { it == 0f })
        assertTrue(change(FloatArray(0), 48_000, 16_000).size <= 6)
    }
}
