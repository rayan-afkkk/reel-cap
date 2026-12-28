package com.reelcap.app.whisper

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class LanguageEarTest {
    private val rate = 16_000
    private fun sound(seconds: Int, loudAt: (Int) -> Boolean) = FloatArray(seconds * rate) { i ->
        (sin(i * 0.1) * if (loudAt(i / rate)) 0.2 else 0.0004).toFloat()
    }

    @Test fun aShortVideoIsHeardFromTheStart() {
        assertArrayEquals(intArrayOf(0), LanguageEar.spots(sound(12) { true }))
        assertArrayEquals(intArrayOf(0), LanguageEar.spots(sound(38) { true }))
        assertArrayEquals(intArrayOf(0), LanguageEar.spots(FloatArray(0)))
    }

    @Test fun aQuietOpeningIsSkipped() {
        val spots = LanguageEar.spots(sound(120) { it >= 40 }, most = 2)
        assertTrue(spots.toList().toString(), spots.all { it >= 39 * rate })
        assertEquals(2, spots.size)
    }

    @Test fun stretchesStayInsideAndApart() {
        for (s in listOf(41, 55, 61, 90, 91, 179, 600)) {
            val spots = LanguageEar.spots(sound(s) { it % 7 != 0 })
            assertTrue(spots.isNotEmpty() && spots.size <= 3)
            assertTrue(spots.all { it >= 0 && it + 30 * rate <= s * rate })
            for (i in 1 until spots.size) assertTrue(spots[i] - spots[i - 1] >= 30 * rate)
        }
    }

    @Test fun silenceStillGivesAnAnswer() = assertEquals(1, LanguageEar.spots(FloatArray(90 * rate)).size)

    @Test fun urduAndHindiCountTogether() {
        val codes = listOf("en", "hi", "ur", "tr")
        fun pick(vararg v: Float) = LanguageEar.choose(v) { codes.getOrNull(it) }
        assertEquals("ur", pick(0.4f, 0.25f, 0.3f, 0.05f))
        assertEquals("hi", pick(0.4f, 0.35f, 0.2f, 0.05f))
        assertEquals("en", pick(0.8f, 0.1f, 0.05f, 0.05f))
        assertEquals("tr", pick(0.1f, 0.05f, 0.05f, 0.8f))
        assertNull(LanguageEar.choose(FloatArray(0)) { null })
    }
}
