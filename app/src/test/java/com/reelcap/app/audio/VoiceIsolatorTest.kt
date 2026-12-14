package com.reelcap.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class VoiceIsolatorTest {
    @Test fun fftRoundTripKeepsTheSignal() {
        val n = 4096
        val x = FloatArray(n) { (sin(it * 0.05) * 0.6 + sin(it * 0.31) * 0.2).toFloat() }
        val re = x.copyOf()
        val im = FloatArray(n)
        VoiceIsolator.fft(re, im, false)
        VoiceIsolator.fft(re, im, true)
        for (i in 0 until n) assertEquals(x[i], re[i], 1e-3f)
    }

    @Test fun fftFindsAPureTone() {
        val n = 1024
        val re = FloatArray(n) { kotlin.math.cos(2 * Math.PI * 37 * it / n).toFloat() }
        val im = FloatArray(n)
        VoiceIsolator.fft(re, im, false)
        val mags = FloatArray(n / 2) { abs(re[it]) + abs(im[it]) }
        assertEquals(37, mags.indices.maxBy { mags[it] })
    }

    @Test fun levelNeverClips() {
        val x = FloatArray(1000) { if (it == 10) 0.5f else 0.001f }
        val out = VoiceIsolator.level(x)
        assertTrue(out.all { abs(it) <= 0.951f })
    }
}
