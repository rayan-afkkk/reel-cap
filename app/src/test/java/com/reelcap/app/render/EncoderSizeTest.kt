package com.reelcap.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderSizeTest {
    @Test fun `a phone that takes 1080 keeps it`() =
        assertEquals(1920 to 1080, EncoderSize.nearest(1920, 1080, listOf(1920 to 1088, 1920 to 1080)))

    @Test fun `steps of 16 give 1088`() =
        assertEquals(1920 to 1088, EncoderSize.nearest(1920, 1080, listOf(1920 to 1088)))

    @Test fun `a phone without 4K is left alone`() {
        assertEquals(3840 to 2160, EncoderSize.nearest(3840, 2160, listOf(1920 to 1088)))
        assertEquals(1920 to 1080, EncoderSize.nearest(1920, 1080, emptyList()))
    }

    @Test fun `only videos of nearly the same shape fill the frame`() {
        assertTrue(EncoderSize.sameShape(1080, 1920, 1088, 1920))
        assertFalse(EncoderSize.sameShape(1920, 1080, 1088, 1920))
        assertFalse(EncoderSize.sameShape(1080, 1350, 1088, 1920))
        assertFalse(EncoderSize.sameShape(0, 0, 1088, 1920))
    }
}
