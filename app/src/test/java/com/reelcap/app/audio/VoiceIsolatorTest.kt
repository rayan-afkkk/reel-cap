package com.reelcap.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class VoiceIsolatorTest {
    private val shape = VoiceIsolator.Shape(6144, 2048, 256)

    /** Nothing above the 14.7 kHz the network can hear, and no click at the start and the end. */
    private fun speechLike(n: Int) = FloatArray(n) {
        val soft = minOf(1.0, it / 4000.0, (n - 1 - it) / 4000.0)
        ((sin(it * 0.05) * 0.4 + sin(it * 0.0171) * 0.3 + sin(it * 0.31) * 0.1) * soft * soft * (3 - 2 * soft)).toFloat()
    }

    private fun keep(pcm: FloatArray, shape: VoiceIsolator.Shape = this.shape, voiceOf: (FloatArray) -> Unit) =
        kotlinx.coroutines.runBlocking { VoiceIsolator.keepVoice(pcm, shape, {}, voiceOf) }

    /** Everything counts as voice: the sound must come back as it was, also where one piece meets the next. */
    @Test fun allVoiceComesBackUnchanged() {
        for (n in intArrayOf(0, 1, 5_000, shape.samples - 1, shape.samples, shape.samples * 3 / 4 + 1, 44_100 * 21)) {
            val x = speechLike(n)
            val y = keep(x.copyOf()) {}
            assertEquals(n, y.size)
            for (i in 0 until n) assertEquals("sample $i of $n", x[i], y[i], 6e-3f)
        }
    }

    /** Everything counts as music: silence. */
    @Test fun allMusicBecomesSilence() {
        val y = keep(speechLike(44_100 * 14)) { it.fill(0f) }
        assertTrue(y.all { it == 0f })
    }

    /** What the network says about one moment lands on that moment. */
    @Test fun aMutedMomentIsMutedInItsPlace() {
        val y = keep(speechLike(44_100 * 14)) { s ->
            // Frames 100 to 139 of each piece, in all four channels.
            for (row in 0 until 4 * shape.bins) s.fill(0f, row * shape.frames + 100, row * shape.frames + 140)
        }
        // The first piece starts an eighth of its length early.
        val from = 100 * 1024 - shape.samples / 8
        assertTrue((from + 4000 until from + 35_000).all { abs(y[it]) < 1e-3f })
        assertTrue((from - 20_000 until from - 5_000).maxOf { abs(y[it]) } > 0.3f)
    }

    /** What is worked on lands back in the array it came from, so a long video fits in memory. */
    @Test fun worksInPlace() {
        val x = speechLike(100_000)
        assertTrue(x === keep(x) {})
    }

    @Test fun otherSizesOfNetworkWorkToo() {
        for (s in listOf(VoiceIsolator.Shape(7680, 3072, 256), VoiceIsolator.Shape(5120, 2048, 256), VoiceIsolator.Shape(4096, 2048, 128))) {
            val x = speechLike(300_000)
            val y = keep(x.copyOf(), s) {}
            for (i in x.indices) assertEquals("${s.fft} at $i", x[i], y[i], 6e-3f)
        }
    }
}
