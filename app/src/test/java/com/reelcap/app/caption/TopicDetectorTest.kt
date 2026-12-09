package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicDetectorTest {
    private fun words(text: String): List<Word> = text.split(" ").mapIndexed { i, t -> Word(t, i * 400L, i * 400L + 350) }

    @Test
    fun phrase_beats_single_word_and_topics_are_spaced() {
        val ws = words("so I had this business idea last year and then after that I finally went to the gym every single day for a whole month straight")
        val g = TopicDetector.detect(ws)
        assertEquals("Business idea", g.first().label)
        assertEquals("lightbulb", g.first().suffix)
        assertTrue(g.all { it.type == GraphicType.TOPIC })
        assertTrue(g.any { it.label == "Gym" })
        for (k in 0 until g.size - 1) assertTrue(g[k + 1].atMs - g[k].atMs >= 4200)
    }

    @Test
    fun stays_clear_of_other_graphics() {
        val ws = words("my business grew a lot")
        val taken = listOf(Graphic("x", GraphicType.CHART, 0, 2400))
        assertTrue(TopicDetector.detect(ws, taken).isEmpty())
    }

    @Test
    fun first_business_topic_gets_the_burst_cluster() {
        val ws = words("so I had this business idea last year and then after that I finally went to the gym every single day for a whole month straight")
        val g = TopicDetector.detect(ws)
        assertEquals(1, g.first().design)
        assertTrue(TopicDetector.related(g.first().label).size >= 4)
        assertTrue(g.drop(1).all { it.design == 0 })
    }

    @Test
    fun lookup_finds_icon_for_typed_text() {
        assertEquals("plane", TopicDetector.lookup("My trip")?.second)
    }
}
