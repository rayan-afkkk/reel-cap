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

    @Test fun aGuessKnowsItsRunnerUp() {
        val codes = listOf("en", "sa", "la", "hi", "ro", "ur", "es")
        // Urdu in a voice the engine hardly understood, as measured.
        val votes = floatArrayOf(0.33f, 0.16f, 0.08f, 0.07f, 0.05f, 0.02f, 0.04f)
        val code = { i: Int -> codes.getOrNull(i) }
        val known = setOf("en", "hi", "ur", "es")
        assertEquals("en", LanguageEar.choose(votes, code))
        assertTrue(LanguageEar.share(votes, code, "en") < 0.5f)
        assertEquals("hi", LanguageEar.next(votes, code, "en", known))
        // Hindi is no second try for Urdu.
        assertEquals("en", LanguageEar.next(votes, code, "ur", known))
        assertEquals("es", LanguageEar.next(floatArrayOf(0.4f, 0f, 0f, 0.05f, 0f, 0.05f, 0.3f), code, "en", known))
        assertNull(LanguageEar.next(floatArrayOf(1f), code, "en", known))
        assertEquals(0.9f, LanguageEar.share(floatArrayOf(0.1f, 0f, 0f, 0.5f, 0f, 0.4f, 0f), code, "ur"), 0.001f)
        assertEquals(0f, LanguageEar.share(FloatArray(7), code, "en"), 0f)
    }
}
