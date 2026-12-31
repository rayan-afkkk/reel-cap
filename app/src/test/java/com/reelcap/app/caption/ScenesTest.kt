package com.reelcap.app.caption

import com.reelcap.app.data.CaptionGroup
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.Segment
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScenesTest {
    private fun words(text: String, from: Long = 0): List<Word> {
        var t = from
        return text.split(" ").map { w -> Word(w, t, t + 280).also { t += if (w.last() in ".?!") 700 else 330 } }
    }

    private val filler = "So today I want to talk with you for a bit about how I film at home. "
    private val speech = filler + "We went from ten thousand to fifty thousand dollars in one year. " + filler +
        "Nobody tells you the truth. " + filler + "Around eighty percent of people quit too early. " + filler + "Stop chasing money first. " + filler + filler

    private fun placed(text: String = speech) = words(text.trim()).let { ws -> ws to SceneFinder.place(ws, GraphicDetector.detect(ws)) }

    @Test fun strongMomentsBecomeScenes() {
        val (ws, all) = placed()
        val scenes = all.filter { it.isScene }
        assertTrue(scenes.size >= 3)
        assertTrue(scenes.any { it.design == SceneKind.CHART && it.fromValue == 10_000.0 && it.value == 50_000.0 })
        assertTrue(scenes.all { it.auto })
        // Never over the opening or the ending, and well apart.
        assertTrue(scenes.first().atMs >= ws.first().startMs + SceneFinder.OPEN_MS)
        assertTrue(scenes.last().let { it.atMs + it.durationMs } <= ws.last().endMs - SceneFinder.CLOSE_MS)
        scenes.zipWithNext { a, b -> assertTrue(b.atMs - (a.atMs + a.durationMs) >= SceneFinder.GAP_MS) }
        assertTrue(scenes.size <= (ws.last().endMs / SceneFinder.PER_MS).toInt())
        // Nothing of the app's own shows up on top of one.
        for (s in scenes) for (g in all - scenes.toSet()) assertTrue(g.atMs + g.durationMs <= s.atMs || g.atMs >= s.atMs + s.durationMs)
    }

    @Test fun shortVideosAndPlainTalkStayAsTheyAre() {
        val short = words("We made fifty thousand dollars this year.")
        val found = GraphicDetector.detect(short)
        assertEquals(found, SceneFinder.place(short, found))
        val (_, plain) = placed(filler + filler)
        assertTrue(plain.none { it.isScene })
        assertEquals(emptyList<Graphic>(), SceneFinder.place(emptyList(), emptyList()))
    }

    @Test fun scenesKeepOffWhatThePersonPlaced() {
        val ws = words(speech.trim())
        val found = GraphicDetector.detect(ws)
        val chart = SceneFinder.place(ws, found).first { it.design == SceneKind.CHART && it.isScene }
        val text = Graphic("t", GraphicType.TEXT, chart.atMs + 200, 1500, label = "Mine", auto = false)
        assertTrue(SceneFinder.place(ws, found, listOf(text)).none { it.isScene && it.atMs < text.atMs + 1500 && text.atMs < it.atMs + it.durationMs })
        val scene = Graphic("s", GraphicType.SCENE, chart.atMs, 3000, label = "Mine", auto = false, design = 0)
        assertTrue(SceneFinder.place(ws, found, listOf(scene)).none { it.isScene && kotlin.math.abs(it.atMs - scene.atMs) < 6000 })
    }

    private fun timeline(g: Graphic, speech: List<Word>, aspect: Float = 9f / 16f, head: Float = 0.36f, viral: Boolean = false) = CaptionTimeline.build(
        speech.chunked(3).mapIndexed { i, c -> CaptionGroup("c$i", c) }, emptyList(), TimeMap(listOf(Segment(0, 12_000))), uppercase = true, romanize = false,
        graphics = listOf(g), viral = viral, frame = SceneFrame(aspect, head),
    )

    @Test fun wordsLandAsTheyAreSaid() {
        val ws = words("Nobody tells you the truth.", from = 1200)
        val g = Graphic("s", GraphicType.SCENE, 1000, 3200, label = "Nobody tells you the truth", design = SceneKind.WORDS)
        val r = timeline(g, ws).scenes.single()
        assertTrue(r.spoken)
        assertEquals(5, r.beats.size)
        r.beats.zipWithNext { a, b -> assertTrue(b > a) }
        ws.forEachIndexed { i, w -> assertTrue(kotlin.math.abs(r.startMs + r.beats[i] - w.startMs) <= 120) }
        // Its own words, not said there: an even pace, and captions stay on.
        val typed = timeline(g.copy(label = "Read this twice"), ws).scenes.single()
        assertTrue(!typed.spoken)
        assertEquals(3, typed.beats.size)
        assertTrue(typed.beats.last() < 1000)
    }

    @Test fun listItemsWaitForTheirWord() {
        val ws = words("You need water then a long walk and some reading.", from = 1000)
        val g = Graphic("s", GraphicType.SCENE, 900, 5000, label = "Water\nLong walk\nReading", design = SceneKind.LIST)
        val r = timeline(g, ws).scenes.single()
        assertTrue(kotlin.math.abs(r.startMs + r.beats[2] - ws.last().startMs) <= 120)
    }

    @Test fun theSpeakerAlwaysFillsTheCard() {
        val ws = words("Nobody tells you the truth about money and it never stops being true.", from = 300)
        for (aspect in listOf(9f / 16f, 0.8f, 1f, 16f / 9f)) for (head in listOf(0.1f, 0.36f, 0.7f, 0.95f)) for (viral in listOf(false, true)) {
            val g = Graphic("s", GraphicType.SCENE, 1000, 3000, prefix = "Title", design = SceneKind.WITH_YOU)
            val tl = timeline(g, ws, aspect, head, viral)
            assertTrue(tl.hasCamera)
            val r = tl.scenes.single()
            val cam = Camera()
            for (t in 0L..5000L step 16) {
                tl.camera(t, cam)
                val k = Scenes.card(r, t)
                val card = Scenes.cardAt(aspect, k)
                fun edge(p: Float, pivot: Float, d: Float) = (p - pivot) * cam.scale + pivot + d
                // The picture reaches every side of the card (small tilts are covered by the camera's own spare zoom).
                assertTrue(edge(0f, Scenes.PIVOT_X, cam.dx) <= card.l + 0.002f)
                assertTrue(edge(1f, Scenes.PIVOT_X, cam.dx) >= card.r - 0.002f)
                assertTrue(edge(0f, Scenes.PIVOT_Y, cam.dy) <= card.t + 0.002f)
                assertTrue(edge(1f, Scenes.PIVOT_Y, cam.dy) >= card.b - 0.002f)
            }
        }
    }

    @Test fun scenesComeInAndGoOutSmoothly() {
        val g = Graphic("s", GraphicType.SCENE, 0, 2500, label = "Big", design = 0)
        val r = RenderGraphic(g, 1000, 3500)
        assertEquals(0f, Scenes.cover(r, 999), 0f)
        assertEquals(0f, Scenes.cover(r, 3500), 0f)
        assertEquals(1f, Scenes.cover(r, 2200), 0f)
        var last = 0f
        for (t in 1000L..1420L step 5) Scenes.cover(r, t).let { assertTrue(it >= last); last = it }
        for (t in 3180L..3500L step 5) Scenes.cover(r, t).let { assertTrue(it <= last + 0.0001f); last = it }
        // Even one squeezed very short is never caught half open at the end.
        assertTrue(Scenes.cover(RenderGraphic(g, 0, 400), 399) < 0.2f)
    }

    @Test fun popupsAndScenesAreKeptApart() {
        val ws = words("Nobody tells you the truth.", from = 1200)
        val g = Graphic("s", GraphicType.SCENE, 1000, 2000, label = "Hi", design = 0)
        val tl = CaptionTimeline.build(listOf(CaptionGroup("c", ws)), emptyList(), TimeMap(listOf(Segment(0, 9000))), false, false, listOf(g, Graphic("p", GraphicType.CALLOUT, 4000, label = "WOW")))
        assertEquals(listOf("p"), tl.popups.map { it.g.id })
        assertEquals("s", tl.sceneAt(1500)?.g?.id)
        assertEquals(null, tl.sceneAt(3200))
        assertEquals(2, tl.graphics.size)
        assertTrue(!tl.hasCamera)
    }

    @Test fun theSpeakerInFrontStandsUnderTheWords() {
        // Somebody filmed down to the chest, cut off below: they reach the lower edge, and their head is under the words.
        for (aspect in listOf(9f / 16, 4f / 5)) for (body in listOf(SceneRect(0.2f, 0.25f, 0.8f, 1f), SceneRect(0f, 0.3f, 1f, 1f), SceneRect(0.35f, 0.4f, 0.65f, 1f))) {
            val r = Scenes.spot(aspect, body, 9f / 16)
            val head = r.t + body.t * r.h
            assertTrue("$aspect $body head $head", head >= Scenes.HEAD_TALL - 0.001f && head < 0.75f)
            assertTrue("$aspect $body foot", r.t + body.b * r.h >= 0.969f)
            // The picture keeps its shape.
            assertEquals(9f / 16, r.w * aspect / r.h, 0.01f)
            // Cut off at both sides, they reach both sides here too.
            if (body.l == 0f) assertTrue("$r", r.l <= 0.001f && r.r >= 0.999f)
        }
        // On a wide frame they stand to the right, clear of the words.
        val wide = SceneRect(0.3f, 0.2f, 0.7f, 1f).let { b -> Scenes.spot(16f / 9, b, 16f / 9).let { it.l + b.l * it.w } }
        assertTrue("$wide", wide > 0.45f)
    }

    @Test fun onlyTheMomentsWithTheSpeakerInFrontAreCutOut() {
        fun scene(id: String, at: Long, front: Boolean) = Graphic(id, GraphicType.SCENE, at, 3000, label = "Big words here", design = 0, front = front)
        val p = com.reelcap.app.data.Project(
            "p", "Test", "", 0, 0, durationMs = 60_000, keepSegments = listOf(Segment(0, 60_000)),
            graphics = listOf(scene("a", 5000, true), scene("b", 20_000, false), scene("c", 40_000, true), scene("d", 43_500, true)),
        )
        val cut = Scenes.cutouts(p)
        assertEquals(2, cut.size)
        assertTrue(cut[0].first in 4990L..5000L && cut[0].last in 8000L..8010L)
        assertTrue(cut[1].first in 39_990L..40_000L && cut[1].last in 46_500L..46_510L)
        assertEquals(emptyList<LongRange>(), Scenes.cutouts(p.copy(graphics = p.graphics.map { it.copy(front = false) })))
    }

    @Test fun aSceneWithTheSpeakerInACardLetsThemOut() {
        val g = Graphic("s", GraphicType.SCENE, 0, 3000, label = "One\nTwo", prefix = "My title", design = SceneKind.WITH_YOU)
        val f = Scenes.withFront(g, true)
        assertTrue(Scenes.inFront(f) && !Scenes.keepsSpeaker(f))
        assertEquals(listOf("One", "Two"), Scenes.parts(f))
        assertTrue(!Scenes.inFront(Scenes.withFront(f, false)))
        val words = Scenes.withFront(g.copy(label = ""), true)
        assertEquals("My title", words.label)
        // A drawing loses its window, and is a drawing still.
        val art = """<svg viewBox="0 0 360 640" bg="#101014" length="3000"><rect x="0" y="0" width="360" height="640" fill="#112233"/><you x="40" y="300" width="280" height="280"/><text x="180" y="100">Hi</text></svg>"""
        val drawn = Graphic("d", GraphicType.SCENE, 0, 3000, label = "Drawn", design = SceneKind.DRAWN, art = art)
        assertTrue(Scenes.keepsSpeaker(drawn))
        val out = Scenes.withFront(drawn, true)
        assertEquals(SceneKind.DRAWN, Scenes.kind(out))
        assertTrue(Scenes.inFront(out))
    }
}
