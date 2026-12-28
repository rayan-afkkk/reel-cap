package com.reelcap.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class VoiceLevelTest {
    private val rate = 44_100

    /** Two seconds of voice, two of what a beat leaves behind, and so on. */
    private fun take(voice: Float, bleed: Float, seconds: Int = 12) = FloatArray(rate * seconds) { i ->
        val t = i / rate.toDouble()
        val talking = (t.toInt() / 2) % 2 == 0
        val syllable = 0.6 + 0.4 * sin(2 * PI * 4 * t)
        val v = if (talking) voice * syllable * (sin(2 * PI * 190 * t) + 0.5 * sin(2 * PI * 620 * t) + 0.25 * sin(2 * PI * 2300 * t)) else 0.0
        val beat = bleed * exp(-((t * 2) % 1.0) * 8) * sin(2 * PI * 160 * t)
        (v + beat).toFloat()
    }

    private fun part(x: FloatArray, from: Double, to: Double) = x.copyOfRange((from * rate).toInt(), (to * rate).toInt())

    @Test fun aQuietVoiceComesOutAsLoudAsAReel() {
        for (v in listOf(0.015f, 0.05f, 0.1f, 0.5f)) {
            val y = VoiceLevel.finish(take(v, 0f), rate)
            assertEquals("voice at $v", VoiceLevel.TARGET_DB, VoiceLevel.loudness(VoiceLevel.envelope(y, rate / 100)), 1.6f)
            assertTrue(y.all { abs(it) <= 0.9f })
        }
    }

    @Test fun whatTheBeatLeftBehindIsGoneBetweenTheWords() {
        val y = VoiceLevel.finish(take(0.1f, 0.0035f), rate)
        // 45 dB under the voice: nobody hears that.
        assertTrue("left between words: ${VoiceLevel.rms(part(y, 2.6, 3.8))} dB", VoiceLevel.rms(part(y, 2.6, 3.8)) < VoiceLevel.TARGET_DB - 45f)
        assertTrue(VoiceLevel.rms(part(y, 4.1, 5.9)) > -18f)
    }

    @Test fun theVoiceItselfIsNotTouchedByTheCleaning() {
        val x = take(0.1f, 0f)
        val y = VoiceLevel.finish(x.copyOf(), rate)
        // The same shape from the first to the last moment of each stretch: only one gain on all of it.
        val g = y[rate / 2 + 60] / x[rate / 2 + 60]
        for (i in rate / 10 until rate * 2 - rate / 10 step 97) assertEquals(x[i] * g, y[i], 0.02f)
    }

    @Test fun silenceStaysSilence() {
        assertTrue(VoiceLevel.finish(FloatArray(rate), rate).all { it == 0f })
        assertEquals(0, VoiceLevel.finish(FloatArray(0), rate).size)
        // Only noise: nothing is blown up out of it.
        val y = VoiceLevel.finish(FloatArray(rate) { (sin(it * 0.7) * 1e-5).toFloat() }, rate)
        assertTrue(y.all { abs(it) < 1e-3f })
    }

    @Test fun aLoudClickIsRoundedOff() {
        val x = FloatArray(rate) { if (it in 20_000..20_010) 3f else (sin(it * 0.05) * 0.3).toFloat() }
        VoiceLevel.limit(x, rate)
        assertTrue(x.all { abs(it) <= 0.89f })
        assertEquals((sin(1000 * 0.05) * 0.3).toFloat(), x[1000], 1e-4f)
    }
}
