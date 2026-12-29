package com.reelcap.app.render

import androidx.media3.transformer.Composition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpeningTest {
    private fun next(now: Opening, writing: Boolean = false, decoder: Boolean = false, hdr: Boolean = false, sdk: Int = 35) =
        nextOpening(now, writing, decoder, hdr, sdk)

    @Test fun `a decoder that stops is followed by the one in software, once`() {
        assertEquals(Opening(software = true), next(Opening(), decoder = true))
        assertNull(next(Opening(software = true), decoder = true))
    }

    @Test fun `another way of reading doesn't help the encoder or a full phone`() {
        assertNull(next(Opening(), writing = true, hdr = true))
    }

    @Test fun `a normal video that fails elsewhere is not tried again`() = assertNull(next(Opening()))

    @Test fun `every way to flatten an HDR video gets a turn, and then it ends`() {
        val seen = generateSequence(Opening()) { next(it, hdr = true) }.map { it.hdr }.toList()
        assertEquals(
            listOf(
                Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL,
                Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC,
                Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR,
            ),
            seen,
        )
    }

    @Test fun `with a decoder that always stops it still comes to an end`() {
        assertEquals(6, generateSequence(Opening()) { next(it, decoder = true, hdr = true) }.take(50).count())
    }

    @Test fun `older phones skip what they don't have`() {
        assertEquals(Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR, next(Opening(), hdr = true, sdk = 30)?.hdr)
        assertNull(next(Opening(), hdr = true, sdk = 28))
    }
}
