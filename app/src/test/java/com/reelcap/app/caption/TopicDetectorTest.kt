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
        assertTrue(TopicDetector.isCluster(g.first().design))
        assertTrue(TopicDetector.related(g.first().label).size >= 4)
        // The rest share one calm single design, from the same family as the cluster.
        val (single, cluster) = TopicDetector.family(ws.take(40).joinToString(" ") { it.text })
        assertEquals(cluster, g.first().design)
        assertTrue(g.drop(1).all { it.design == single })
    }

    @Test
    fun videos_get_different_pop_up_styles() {
        val seeds = listOf("my dog", "my cat learned this", "the best pizza in town", "how I study", "road trip day one", "gym day", "a new phone", "the beach")
        assertTrue(seeds.map { TopicDetector.family(it) }.toSet().size >= 3)
        TopicDetector.family("anything").let { (single, cluster) ->
            assertTrue(!TopicDetector.isCluster(single) && TopicDetector.isCluster(cluster))
        }
    }

    @Test
    fun lookup_finds_icon_for_typed_text() {
        assertEquals("plane", TopicDetector.lookup("My trip")?.second)
    }

    @Test
    fun covers_every_kind_of_reel_and_language() {
        fun first(text: String) = TopicDetector.detect(words(text)).firstOrNull()?.label?.let { TopicDetector.subject(it) }
        assertEquals("Cooking", first("hoy les enseño mi receta favorita de pollo"))
        assertEquals("Pets", first("this is how I trained my dog to sit"))
        assertEquals("Gaming", first("I finally beat the hardest level in minecraft"))
        assertEquals("Study", first("how I prepare for every exam in one week"))
        assertEquals("Travel", first("minha viagem para o Japão custou pouco"))
        assertEquals("Goal", first("my goal this year is simple"))
        // Every topic has notifications for the Burst design.
        TopicDetector.labels.forEach { assertTrue(it, TopicDetector.related(it).size >= 3) }
    }

    @Test
    fun italian_topics() {
        fun first(text: String) = TopicDetector.detect(words(text)).firstOrNull()?.label?.let { TopicDetector.subject(it) }
        assertEquals("Gaming", first("oggi proviamo il nuovo videogioco insieme"))
        assertEquals("Business", first("ho aperto la mia azienda da solo"))
        assertEquals("Cooking", first("questa ricetta è della nonna"))
        assertEquals("Travel", first("il mio primo viaggio in Giappone"))
        // Italian words that mean something else in English stay out.
        assertEquals(null, first("in case you want the estate then come and compare the fare"))
    }
}
