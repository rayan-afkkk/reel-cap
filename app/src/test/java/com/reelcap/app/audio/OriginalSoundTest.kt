package com.reelcap.app.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class OriginalSoundTest {
    private val rate = AudioDecoder.SAMPLE_RATE

    /** Something like a voice: noise that comes and goes. */
    private val voice = Random(3).let { r -> FloatArray(rate * 4) { i -> (r.nextFloat() - 0.5f) * abs(sin(i * 0.0004f)) } }
    private val music = FloatArray(voice.size) { 0.2f * sin(it * 0.11f) }

    private fun share(sound: FloatArray, of: FloatArray): Float {
        var a = 0f; var b = 0f
        for (i in sound.indices) { a += sound[i] * of[i]; b += of[i] * of[i] }
        return a / b
    }

    @Test
    fun aLittleOfTheSongGoesUnderTheVoice() {
        val original = FloatArray(voice.size) { voice[it] * 0.5f + music[it] }
        // Cleaning made the voice twice as loud, and saving it pushed it 40 ms back.
        val late = rate / 25
        val clean = FloatArray(voice.size) { voice.getOrElse(it - late) { 0f } }
        assertEquals(late, OriginalSound.lateness(clean, original))
        val out = OriginalSound.under(clean, original)
        assertTrue(share(out, clean) in 1f..1.25f)
        val behind = share(out, FloatArray(voice.size) { music.getOrElse(it - late) { 0f } })
        assertTrue("music $behind", behind in 0.05f..0.3f)
        assertTrue(out.maxOf { abs(it) } <= 0.96f)
    }

    @Test
    fun silenceStaysAsItIs() {
        val nothing = FloatArray(rate)
        assertArrayEquals(nothing, OriginalSound.under(nothing, nothing), 0f)
        assertArrayEquals(voice, OriginalSound.under(voice, FloatArray(voice.size)), 0f)
        assertEquals(0, OriginalSound.under(FloatArray(0), FloatArray(0)).size)
    }

    @Test
    fun isKeptForItsOwnVideoOnly() {
        val file = File.createTempFile("original", ".s16")
        try {
            val high = FloatArray(44_100 * 3) { 0.4f * sin(it * 0.05f) }
            OriginalSound.keep(high, 44_100, file)
            val back = OriginalSound.read(file, rate * 3)
            assertNotNull(back)
            assertTrue(abs(back!!.size - rate * 3) < 100)
            assertEquals(0.4f / sqrt(2f), sqrt(back.sumOf { (it * it).toDouble() }.toFloat() / back.size), 0.01f)
            // The video got a clip added since.
            assertNull(OriginalSound.read(file, rate * 8))
            file.delete()
            assertNull(OriginalSound.read(file, rate * 3))
        } finally {
            file.delete()
        }
    }
}
