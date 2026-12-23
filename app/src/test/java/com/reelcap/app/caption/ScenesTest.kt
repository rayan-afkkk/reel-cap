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
}
