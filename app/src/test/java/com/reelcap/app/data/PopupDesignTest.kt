package com.reelcap.app.data

import com.reelcap.app.smart.ChatPlanner
import com.reelcap.app.update.LiveConfig
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PopupDesignTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
    private val examples: List<PopupDesign> by lazy {
        val f = listOf(File("../ota/examples/popups.json"), File("ota/examples/popups.json")).first { it.exists() }
        json.decodeFromString(LiveConfig.serializer(), "{\"popups\":${f.readText()}}").popups.map { assertNotNull(it.id, it.safe(9999)); it.safe(9999)!! }
    }
    private val measure = { s: String, _: String, size: Float -> s.length * size * 0.55f }
    private fun g(type: GraphicType, label: String, value: Double = 0.0, auto: Boolean = true, id: String = "g") = Graphic(id, type, 0, label = label, value = value, auto = auto, suffix = if (type == GraphicType.PERCENT) "%" else "")

    @After fun clean() = PopupDesigns.setLive(emptyList())

    @Test fun everyExampleStaysOnScreen() {
        examples.forEach { d ->
            listOf("Hi", "Business idea", "A very long label that would never fit on one single line of a phone").forEach { s ->
                val lay = PopupLayout.of(d, g(d.graphicType!!, s, 80.0), measure)
                assertTrue("${d.id} ${lay.width}", lay.width in 6f..92f)
                lay.texts.forEach { (k, t) ->
                    val l = d.layers[k.first]; val w = t.lines.maxOf { measure(it, l.font, t.size) }
                    assertTrue("${d.id} '$s' sticks out", kotlin.math.abs(lay.x(l, w)) + w / 2 <= lay.width / 2 + 0.1f)
                    val h = t.lines.size * t.size * PopupLayout.LINE
                    assertTrue("${d.id} '$s' runs over the card's top or bottom", kotlin.math.abs(lay.y(l, h, k.second, d.row)) + h / 2 <= lay.height / 2 + 0.1f)
                }
            }
        }
    }

    @Test fun itemsAddRowsAndLongTextAddsLines() {
        val rows = examples.first { it.id == "rows" }
        val one = PopupLayout.of(rows, g(GraphicType.LIST, "Water"), measure)
        val three = PopupLayout.of(rows, g(GraphicType.LIST, "Water\nWalk\nReading"), measure)
        assertEquals(one.height + 2 * rows.row, three.height, 0.01f)
        assertEquals(listOf("Water", "Walk", "Reading"), three.items)
        val quote = examples.first { it.id == "sidebar" }
        val long = PopupLayout.of(quote, g(GraphicType.QUOTE, "Most people waste the first hour of the day on their phone and wonder why"), measure)
        assertTrue(long.texts.values.single().lines.size in 2..4)
        assertTrue(long.height > quote.height)
    }

    @Test fun numbersAreFilledInAndMetersFollow() {
        val dial = examples.first { it.id == "dial" }
        val p = g(GraphicType.PERCENT, "GROWTH", 80.0)
        val text = dial.layers.first { it.text == "{value}" }
        assertEquals("80%", PopupLayout.words(text, p, listOf("GROWTH"), 0))
        assertEquals("40%", PopupLayout.words(text, p, listOf("GROWTH"), 0, 0.5f))
        assertEquals(0.8f, PopupLayout.share(p), 0.001f)
    }

    @Test fun brokenDesignsAreLeftOut() {
        assertNull(PopupDesign("", "x", layers = listOf(PopupLayer())).safe(200))
        assertNull(PopupDesign("a", "x", type = "NOPE", layers = listOf(PopupLayer())).safe(200))
        assertNull(PopupDesign("a", "x", layers = listOf(PopupLayer(kind = "hologram"))).safe(200))
        assertNull(PopupDesign("a", "x", minVersionCode = 300, layers = listOf(PopupLayer())).safe(200))
        val wild = PopupDesign("a", "x", height = 9000f, layers = List(50) { PopupLayer(size = 900f, ms = -5) }).safe(200)!!
        assertEquals(PopupDesign.MAX_LAYERS, wild.layers.size)
        assertTrue(wild.height <= 90f && wild.layers.all { it.size <= 30f && it.ms >= 1 })
    }

    @Test fun newVideosUseOnlyDesignsMeantForThem() {
        val pops = listOf(g(GraphicType.TOPIC, "Pets", id = "1").copy(design = 0), g(GraphicType.TOPIC, "Gym", auto = false, id = "2"), g(GraphicType.LIST, "A\nB\nC", id = "3"))
        PopupDesigns.setLive(examples)
        assertEquals(pops, PopupDesigns.dress(pops, "p"))
        PopupDesigns.setLive(examples.map { if (it.id == "neon") it.copy(auto = "always") else it })
        val out = PopupDesigns.dress(pops, "p")
        assertEquals(listOf("neon", null, null), out.map { it.live?.id })
        // The video keeps its own copy, saved and read back.
        assertEquals(out[0], json.decodeFromString(Graphic.serializer(), json.encodeToString(Graphic.serializer(), out[0])))
    }

    @Test fun theChatCanChangeTheDesign() {
        PopupDesigns.setLive(examples)
        val words = "Most people waste their first hour".split(" ").mapIndexed { i, w -> Word(w, i * 330L, i * 330L + 280) }
        val p = Project("p", "Test", "", 0, 0, 5000, words = words, graphics = listOf(g(GraphicType.TOPIC, "Pets")))
        val out = ChatPlanner.apply("say|ok\npopdesign|neon\nend", p)
        assertEquals("neon", out.project.graphics.single().live?.id)
        assertEquals(listOf("Neon pop-ups"), out.changes)
        assertNull(ChatPlanner.apply("say|ok\npopdesign|default\nend", out.project).project.graphics.single().live)
        assertTrue(ChatPlanner.system(ChatPlanner.designRule(PopupDesigns.all)).let { "Neon (topic)" in it && it.length < ChatPlanner.MAX_SYSTEM })
        assertTrue(ChatPlanner.designRule(emptyList()).isEmpty())
    }
}
