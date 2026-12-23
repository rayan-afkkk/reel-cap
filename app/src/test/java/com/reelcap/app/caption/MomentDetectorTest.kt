package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentDetectorTest {
    private fun words(text: String): List<Word> {
        var t = 0L
        return text.split(" ").map { w -> Word(w, t, t + 280).also { t += if (w.last() in ".?!") 700 else 330 } }
    }
    private fun find(text: String) = MomentDetector.detect(words(text)).map { "${it.type} ${it.prefix}${if (it.prefix.isEmpty()) "" else ": "}${it.label.replace("\n", ", ")}" }

    @Test fun oneThingAgainstAnother() {
        assertEquals(listOf("COMPARE Motivation | Discipline"), find("It's not about motivation, it's about discipline."))
        assertEquals(listOf("COMPARE Talent | Hard work"), find("The answer is not talent but hard work."))
        assertEquals(listOf("COMPARE Scrolling | Building"), find("So please stop scrolling and start building."))
        assertEquals(listOf("COMPARE Soda | Drink water"), find("Every day, drink water instead of soda."))
        assertEquals(listOf("COMPARE Broke | Debt free"), find("In one year I went from broke to debt free."))
        assertEquals(emptyList<String>(), find("I'm not sure, but it was fun. It's not only cheap but also good. That's not it, it's fine."))
    }

    @Test fun thingsInOneBreath() {
        assertEquals(listOf("LIST Water, Protein, Sleep"), find("All you need is water, protein, and sleep."))
        assertEquals(listOf("LIST Paris, Tokyo, New York, Dubai"), find("I filmed this in Paris, Tokyo, New York and Dubai."))
        assertEquals(emptyList<String>(), find("Yeah, yeah, yeah. Well, honestly, bro, I don't know. One, two, three, go."))
        assertEquals(emptyList<String>(), find("First, always hook your viewers in the first three seconds. Second, add captions."))
    }

    @Test fun oneMakesRoomForTheNext() {
        assertEquals(
            listOf("LIST Water, Protein, Sleep", "COMPARE Motivation | Discipline"),
            find("All you need is water, protein, and sleep. It's not about motivation. It's about discipline."),
        )
        val both = MomentDetector.detect(words("All you need is water, protein, and sleep. It's not about motivation, it's about discipline."))
        assertTrue(both[0].atMs + both[0].durationMs < both[1].atMs)
    }

    @Test fun whatSomebodySaid() {
        assertEquals(listOf("QUOTE My coach: Winners show up when they're tired"), find("One day my coach told me, winners show up when they're tired."))
        assertEquals(listOf("QUOTE You will never make it"), find("Then she said, \"you will never make it.\""))
        assertEquals(emptyList<String>(), find("My boss said that I should leave early today. He said it was fine."))
    }

    @Test fun thingsWithAName() {
        val g = MomentDetector.detect(words("I use an app called Notion every single day.")).single()
        assertEquals("Notion", g.label)
        assertEquals("smartphone", g.suffix)
        assertEquals(listOf("TOPIC Atomic Habits"), find("There is a book called Atomic Habits that changed me."))
        assertEquals(emptyList<String>(), find("My mom called Monday. It's called working hard."))
    }

    private val busy = "I spent three weeks filming and two months editing. We tested five tools in ten days. It cost four hundred dollars a month. " +
        "Then my coach told me, winners show up when they're tired. I drank coffee every morning. We made twenty thousand dollars in six weeks. " +
        "It's not about motivation, it's about discipline. I took a trip to Dubai for four days. Sixty percent of people quit in three months. " +
        "All you need is water, protein, and sleep. My dog waited for two hours. Why do we keep doing this?"

    @Test fun numbersDontTakeOver() {
        val number = setOf(GraphicType.CHART, GraphicType.COUNTER, GraphicType.PERCENT, GraphicType.SOCIAL, GraphicType.RATING)
        val ws = words(busy)
        for (scenes in listOf(false, true)) {
            val all = GraphicDetector.detectAll(ws, scenes)
            fun counts(g: Graphic) = g.type in number || (g.isScene && (g.design == SceneKind.NUMBER || g.design == SceneKind.CHART))
            println("scenes=$scenes: " + all.joinToString { (if (it.isScene) "SCENE-" + it.type.designs[it.design] else it.type.name) + " '" + it.label.replace("\n", ", ") + "'" })
            assertTrue(all.count { counts(it) } * 3 <= all.size)
            assertTrue(all.map { if (it.isScene) "S${it.design}" else it.type.name }.toSet().size >= 4)
        }
        // The money is what's kept, not the weeks.
        assertTrue(GraphicDetector.detectAll(ws).any { it.value == 20_000.0 })
        // What a number is about comes from its own sentence, and never ends on "in".
        GraphicDetector.detectAll(ws).filter { it.type == GraphicType.COUNTER }.forEach { assertTrue(it.label, it.label !in setOf("DAYS", "IN")) }
    }

    @Test fun scenesComeInDifferentKinds() {
        val scenes = GraphicDetector.detectAll(words(busy), scenes = true).filter { it.isScene }
        assertTrue(scenes.size >= 2)
        assertEquals(scenes.size, scenes.map { it.design }.toSet().size)
        // A video without a single number gets them too.
        val calm = "I moved to Dubai last summer with my dog. Everything was new and a little scary. My mother told me, just keep going every day. " +
            "So I started cooking at home again. It's not about money, it's about freedom. Now I film my life with a small camera."
        val found = GraphicDetector.detectAll(words(calm), scenes = true)
        println(found.joinToString { (if (it.isScene) "SCENE-" + it.type.designs[it.design] else it.type.name) + " '" + it.label + "'" })
        assertTrue(found.any { it.isScene })
        assertTrue(found.any { it.label == "Dubai" })
    }

    @Test fun topicsShowTheWordThatWasSaid() {
        val g = TopicDetector.detect(words("I had a burger in Dubai last week with friends and it was great.")).first()
        assertEquals("Burger", g.label)
        assertEquals(listOf("Dubai"), TopicDetector.detect(words("so I took a trip to Dubai")).map { it.label })
        assertTrue(TopicDetector.related("Burger").isNotEmpty())
        assertTrue(TopicDetector.related("Dubai").isNotEmpty())
        // The same topic doesn't come back as a pop-up after its scene.
        val scene = Graphic("s", GraphicType.SCENE, 0, 1000, label = "Dubai", suffix = "map-pin", design = SceneKind.ICON)
        assertTrue(TopicDetector.detect(words("um so well then I was in London and in Paris too"), listOf(scene)).isEmpty())
    }
}
