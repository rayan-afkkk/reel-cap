package com.reelcap.app.caption

import com.reelcap.app.data.Project
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FillerWordsTest {
    private fun w(t: String, s: Long, e: Long) = Word(t, s, e)

    @Test
    fun finds_fillers_and_stutters_but_not_real_words() {
        val words = listOf(w("So", 0, 200), w("um,", 300, 600), w("I", 700, 800), w("I", 900, 1000), w("think", 1050, 1400), w("umbrella", 1500, 1900))
        val spans = FillerWords.spans(words)
        assertEquals(2, spans.size)
        assertTrue(spans[0].startMs >= 200 && spans[0].endMs <= 700)
        assertTrue(450 in spans[0])
        assertTrue(750 in spans[1])
    }

    @Test
    fun cut_fillers_shortens_project() {
        val words = listOf(w("Hello", 0, 400), w("uh", 500, 900), w("world", 1000, 1500))
        val base = Project(id = "p", name = "p", sourceUri = "", createdAt = 0, updatedAt = 0, durationMs = 1500, words = words, cutSilences = false, cutFillers = false)
        val off = base.withDerived()
        val on = base.copy(cutFillers = true).withDerived()
        assertEquals(1500, off.editedDurationMs)
        assertTrue(on.editedDurationMs <= 1500 - 400)
    }

    @Test
    fun italian_words_said_twice_on_purpose_stay() {
        val words = listOf(w("Ehm", 0, 300), w("allora", 400, 800), w("piano", 900, 1200), w("piano", 1250, 1550), w("il", 1600, 1700), w("il", 1750, 1850), w("gioco", 1900, 2300))
        val spans = FillerWords.spans(words)
        assertEquals(spans.toString(), 2, spans.size)
        assertTrue(150 in spans[0])
        assertTrue(1650 in spans[1])
    }
}
