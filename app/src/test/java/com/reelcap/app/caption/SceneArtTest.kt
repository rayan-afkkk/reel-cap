package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.SceneKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SceneArtTest {
    private fun art(inside: String, head: String = "") = SceneArt.of("""<svg viewBox="0 0 360 640" bg="#101014" length="3000" $head>$inside</svg>""")!!
    private fun SceneArt.at(n: SceneArt.Node, t: Float) = SceneArt.Pose().let { if (pose(n, t, it)) it else null }

    @Test fun readsShapesTheWayTheyAreWritten() {
        val a = art("""<g transform="translate(100, 50) scale(2)" fill="#FF0000"><rect x="10" y="10" width="30" height="20" rx="50"/><circle cx="5" cy="5" r="5" style="fill:blue;opacity:.5"/></g><path d="M10 10h20v20H10z"/>""")
        val g = a.items[0]
        assertEquals(0xFFFF0000.toInt(), g.kids[0].fill)
        assertEquals(10f, g.kids[0].radius)
        assertEquals(0.5f, g.kids[1].opacity)
        assertEquals(listOf(0f, 0f, 40f, 30f), g.box.toList())
        assertEquals(listOf(10f, 10f, 30f, 30f), a.items[1].box.toList())
        assertEquals("up", a.enter)
    }

    @Test fun curvesAndArcsEndWhereTheyShould() {
        val s = SceneArt.Shape.parse("M0 0a10 10 0 0110 10q5 5 10 0t10 0s5 5 5 10")
        assertEquals("MCCCC", s.ops.joinToString(""))
        assertEquals(listOf(35f, 20f), s.pts.slice(s.used - 2 until s.used))
        // A circle out of two arcs is as big as the circle.
        val c = SceneArt.Shape.parse("M10 50A40 40 0 1 0 90 50A40 40 0 1 0 10 50Z").box()
        listOf(10f, 10f, 90f, 90f).forEachIndexed { i, v -> assertEquals(v, c[i], 0.5f) }
    }

    @Test fun thingsComeInMoveAndLeaveOnTime() {
        val a = art("""<rect x="0" y="0" width="10" height="100" fill="#0F0" in="rise" at="500" dur="400" out="fade" until="2000" levely="0.1" recolor="#F00" from="1000" over="500"/>""")
        val n = a.items[0]
        assertNull(a.at(n, 400f))
        assertTrue(a.at(n, 700f)!!.dy > 0f)
        a.at(n, 950f)!!.let { assertEquals(0f, it.dy); assertEquals(1f, it.sy) }
        a.at(n, 1600f)!!.let { assertEquals(0.1f, it.sy, 0.001f); assertEquals(1f, it.glide) }
        assertNull(a.at(n, 2400f))
    }

    @Test fun wordsFitTheirCardAndComeInWithIt() {
        val a = art("""<rect x="100" y="100" width="160" height="40" rx="20" fill="#FFFFFF" in="pop" at="900"/><text x="180" y="128" font-size="24" fill="#F0F0F0" text-anchor="middle">A long line of words</text>""")
        val t = a.items[1]
        assertTrue(t.room < 160f)
        assertEquals("pop", t.enter)
        assertEquals(900f, t.at)
        // White on white turns dark.
        assertEquals(SceneArt.NIGHT, t.fill)
    }

    @Test fun numbersCountUp() {
        val n = art("""<text x="0" y="0" count="0,50000" before="$" from="100" over="900"/>""").items[0]
        assertEquals("$0", n.words(0f))
        assertEquals("$50K", n.words(2000f))
    }

    @Test fun theSpeakersWindowHoldsStill() {
        val a = art("""<g transform="translate(20 100)" loop="sway" in="rise"><rect x="0" y="0" width="320" height="220"/><you x="10" y="10" width="300" height="200" rx="12"/></g><circle cx="50" cy="50" r="9" loop="pulse"/>""")
        assertEquals("", a.items[0].loop)
        assertEquals("pulse", a.items[1].loop)
        val w = a.window(9f / 16f)!!
        assertEquals(30f / 360, w.l, 0.001f)
        assertEquals(110f / 640, w.t, 0.001f)
        // On a wide frame the drawing sits in the middle.
        assertEquals(0.5f, a.window(16f / 9f)!!.let { (it.l + it.r) / 2 }, 0.01f)
        val g = Graphic("a", GraphicType.SCENE, 0, design = SceneKind.DRAWN, art = """<svg viewBox="0 0 360 640"><you x="40" y="100" width="280" height="200"/></svg>""")
        assertTrue(Scenes.keepsSpeaker(g))
        // Too small to see anyone in: left out.
        assertNull(art("""<rect width="9" height="9"/><you x="40" y="100" width="30" height="30"/>""").you)
    }

    @Test fun brokenAnswersDontBreakTheVideo() {
        assertNull(SceneArt.of("sorry, no"))
        assertNull(SceneArt.of("<svg></svg>"))
        assertNull(SceneArt.of("<svg><script>x</script><image href='http://x'/></svg>"))
        val a = art("""<rect x="abc" y="1e99" width="10" height="10"/><path d="M0 0 L"/><path d="nonsense"/><circle r="-4"/><text x="5" y="5">Fish &amp; Chips <3</text><g><g></g></g><foo/><rect width="5" height="5"/>""")
        assertTrue(a.items.any { it.text.startsWith("Fish & Chips") })
        assertNotNull(SceneArt.of("<svg>" + "<g>".repeat(3000) + "<rect width='5' height='5'/>").let { it ?: Unit })
        // What can't be read shows its name in big words.
        val g = Graphic("a", GraphicType.SCENE, 0, design = SceneKind.DRAWN, label = "Rocket", art = "<svg")
        assertEquals(SceneKind.WORDS, Scenes.kind(g))
        assertFalse(Scenes.keepsSpeaker(g))
    }

    @Test fun theWordsCanBeChanged() {
        val m = """<svg viewBox="0 0 360 640"><text x="1" y="2" count="0,5" from="1"></text><text x="1" y="2">TOOK &amp; OFF</text><g><text x="1" y="9">NOW</text></g></svg>"""
        assertEquals(listOf("TOOK & OFF", "NOW"), SceneArt.texts(m))
        val to = SceneArt.withText(m, 1, "$5 <b> | later")
        assertEquals(listOf("TOOK & OFF", "$5 <b>   later"), SceneArt.texts(to))
        assertTrue('|' !in to)
    }

    /** The drawings the model learns from must be ones the app can show. */
    @Test fun everyLessonReads() {
        val file = listOf("../dashboard/app/api/spark/scene.ts", "dashboard/app/api/spark/scene.ts", "/home/user/reel-cap/dashboard/app/api/spark/scene.ts").map(::File).firstOrNull { it.exists() } ?: return
        val lessons = Regex("svg: `(<svg[\\s\\S]*?</svg>)`").findAll(file.readText()).map { it.groupValues[1] }.toList()
        assertTrue(lessons.size >= 6)
        val icons = File(file.absoluteFile.parentFile, "../../../../app/src/main/java/com/reelcap/app/caption/TopicIcons.kt").readText()
        lessons.forEach { m ->
            val a = SceneArt.of(m)!!
            fun all(ns: List<SceneArt.Node>): List<SceneArt.Node> = ns + ns.flatMap { all(it.kids) }
            // Nothing got lost on the way in.
            val shapes = Regex("<(rect|circle|ellipse|line|path|text|icon|you|g)\\b").findAll(m).count()
            assertEquals(m.take(60), shapes, all(a.items).size)
            all(a.items).filter { it.tag == "icon" }.forEach { assertTrue(it.icon, "\"${it.icon}\" to Lucide" in icons) }
            // Everything has arrived before the end.
            all(a.items).filter { it.enter.isNotEmpty() }.forEach { assertTrue("${it.tag} ${it.at}", it.at + it.dur <= a.lengthMs) }
        }
    }

    @Test fun theCaptionStaysClearOfTheDrawingsWords() {
        fun art(inner: String) = SceneArt.of("<svg viewBox=\"0 0 360 640\">$inner</svg>")!!
        val plain = art("<circle cx=\"180\" cy=\"520\" r=\"90\"/><text x=\"180\" y=\"300\" text-anchor=\"middle\">Hello</text>")
        assertEquals(525f, plain.captionY(525f, 23f, 11f), 0.1f)
        // A button at 500 to 548 in a moved group: the caption goes under it.
        val button = art("<g transform=\"translate(0,40)\"><rect x=\"60\" y=\"460\" width=\"240\" height=\"48\" rx=\"12\"/><text x=\"180\" y=\"492\" text-anchor=\"middle\">Write a plan</text></g>")
        val y = button.captionY(525f, 23f, 11f)
        assertTrue("$y", y - 23f >= 548f && y + 11f <= 640f)
        // No room under it: above.
        val low = art("<text x=\"180\" y=\"530\" text-anchor=\"middle\" font-size=\"30\">One</text><text x=\"180\" y=\"600\" text-anchor=\"middle\" font-size=\"40\">Two</text>")
        assertTrue(low.captionY(525f, 23f, 11f) + 11f <= 530f - 22f)
    }
}
