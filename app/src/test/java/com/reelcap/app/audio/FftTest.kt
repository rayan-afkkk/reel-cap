package com.reelcap.app.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class FftTest {
    @Test fun matchesTheDefinition() {
        for (n in listOf(1, 2, 8, 6, 24, 40, 96, 120)) {
            val x = FloatArray(n) { (sin(it * 1.3) + 0.2 * it % 3).toFloat() }
            val y = FloatArray(n) { cos(it * 0.7).toFloat() }
            val re = x.copyOf(); val im = y.copyOf()
            Fft(n).run(re, im)
            for (k in 0 until n) {
                var a = 0.0
                var b = 0.0
                for (i in 0 until n) {
                    val c = cos(2 * PI * i * k / n); val s = -sin(2 * PI * i * k / n)
                    a += x[i] * c - y[i] * s; b += x[i] * s + y[i] * c
                }
                assertEquals("$k of $n", a, re[k].toDouble(), 1e-3)
                assertEquals("$k of $n", b, im[k].toDouble(), 1e-3)
            }
        }
    }

    @Test fun andBackAgain() {
        for (n in listOf(4096, 5120, 6144, 7680)) {
            val x = FloatArray(n) { (sin(it * 0.05) * 0.6 + sin(it * 0.31) * 0.2).toFloat() }
            val re = x.copyOf(); val im = FloatArray(n) { -x[n - 1 - it] }
            val f = Fft(n)
            f.run(re, im); f.run(re, im, inverse = true)
            for (i in 0 until n) { assertEquals(x[i], re[i], 2e-5f); assertEquals(-x[n - 1 - i], im[i], 2e-5f) }
        }
    }
}
