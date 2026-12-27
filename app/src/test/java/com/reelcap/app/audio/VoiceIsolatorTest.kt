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

    private fun speechLike(n: Int) = FloatArray(n) { (sin(it * 0.05) * 0.4 + sin(it * 0.0071) * 0.3 + sin(it * 0.31) * 0.1).toFloat() }

    private fun keep(pcm: FloatArray, split: (FloatArray) -> Pair<FloatArray, FloatArray>) =
        kotlinx.coroutines.runBlocking { VoiceIsolator.keepVoice(pcm, {}, split) }

    /** Everything counts as voice: the sound must come back as it was, also where one segment meets the next. */
    @Test fun allVoiceComesBackUnchanged() {
        for (n in intArrayOf(0, 1, 5_000, 512 * 1024 - 1, 512 * 1024, 44_100 * 30)) {
            val x = speechLike(n)
            val y = keep(x.copyOf()) { it to FloatArray(it.size) }
            assertEquals(n, y.size)
            for (i in 0 until n) assertEquals("sample $i of $n", x[i], y[i], 2e-3f)
        }
    }

    /** Everything counts as music: silence. */
    @Test fun allMusicBecomesSilence() {
        val y = keep(speechLike(44_100 * 30)) { FloatArray(it.size) to it }
        assertTrue(y.all { abs(it) < 1e-3f })
    }

    /** What is worked on lands back in the array it came from, so a long video fits in memory. */
    @Test fun worksInPlace() {
        val x = speechLike(100_000)
        assertTrue(x === keep(x) { it to FloatArray(it.size) })
    }
}
