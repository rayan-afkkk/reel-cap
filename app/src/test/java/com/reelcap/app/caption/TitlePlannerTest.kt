package com.reelcap.app.caption

import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.EditStyles
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Project
import com.reelcap.app.data.Segment
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.TitleKind
import com.reelcap.app.data.TitleMark
import com.reelcap.app.data.TitleRow
import com.reelcap.app.data.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlePlannerTest {
    private fun say(text: String): List<Word> {
        var t = 200L
        return text.split(" ").filter { it.isNotBlank() }.map { w ->
            val word = Word(w, t, t + 90L + w.length * 38L)
            t = word.endMs + if (w.last() in ".?!") 420 else if (w.last() == ',') 160 else 30
            word
        }
    }

    private fun plan(text: String) = TitlePlanner.plan(say(text))
    private fun Graphic.said() = rows.joinToString(" ") { it.text }.uppercase()

    private fun project(text: String): Project {
        val ws = say(text)
        return Project("p", "Test", "", 0, 0, ws.last().endMs + 800, words = ws, groups = CaptionGrouper.group(ws, 3)).withDerived()
    }

    @Test fun aStepGetsItsLabelAndItsNameUnderIt() {
        val g = plan("Step one, always hook your viewer in the first three seconds. Step two, cut every pause.").first()
        assertEquals(TitleKind.CHIP, g.rows.first().kind)
        assertTrue(g.said(), "STEP 01" in g.said() && "HOOK" in g.said())
    }

    @Test fun anAmountIsWrittenAsANumber() {
        val all = plan("Today I went from one hundred dollars to ten thousand dollars a month.")
        val text = all.joinToString(" ") { it.said() }
        assertTrue(text, "$100" in text && "$10,000" in text)
    }

    @Test fun whatIsWrongIsCrossedOut() {
        val rows = plan("It's not talent, it's consistency.").flatMap { it.rows }
        assertTrue(rows.toString(), rows.any { it.mark == TitleMark.STRIKE && it.text.contains("talent", true) })
        assertTrue(rows.any { it.mark == TitleMark.NONE && it.text.contains("consistency", true) })
    }

    @Test fun rowsArriveInOrderOnTheirWordsAndNeverOverlap() {
        val text = "I built this app in ninety days with no team, no investors and no ads. Most people quit before they start. " +
            "Here is the truth nobody tells you. You don't need money to begin. You need one hour every single day."
        val ws = say(text)
        val titles = TitlePlanner.plan(ws)
        assertTrue("got ${titles.size}", titles.size >= 3)
        titles.zipWithNext().forEach { (a, b) -> assertTrue(a.atMs + a.durationMs <= b.atMs) }
        for (g in titles) {
            assertTrue(g.durationMs >= TitlePlanner.SHORTEST_MS)
            assertTrue(g.rows.size in 1..5)
            g.rows.zipWithNext().forEach { (a, b) -> assertTrue(a.atMs <= b.atMs) }
            assertTrue(g.rows.all { it.atMs < g.durationMs && it.text.isNotBlank() || it.icon.isNotEmpty() })
        }
    }

    @Test fun titlesLeaveRoomForScenesAndForTitlesTheWriterChanged() {
        val ws = say("Most people quit before they start. Here is the truth nobody tells you. You need one hour every day.")
        val free = TitlePlanner.plan(ws)
        val scene = Graphic("s", GraphicType.SCENE, free[1].atMs, free[1].durationMs)
        assertTrue(TitlePlanner.plan(ws, scenes = listOf(scene)).none { it.atMs < scene.atMs + scene.durationMs && scene.atMs < it.atMs + it.durationMs })
        val mine = free[1].copy(id = "mine", auto = false)
        val again = TitlePlanner.plan(ws, mine = listOf(mine))
        assertTrue(again.none { it.atMs < mine.atMs + mine.durationMs && mine.atMs < it.atMs + it.durationMs })
        // One dragged elsewhere leaves the place over the head free.
        val label = Graphic("t", GraphicType.TEXT, free[1].atMs, 3000, label = "Hi", auto = false, y = 0.8f)
        assertEquals(free.size, TitlePlanner.plan(ws, mine = listOf(label)).size)
    }

    @Test fun nothingSaidMakesNoTitle() {
        assertTrue(TitlePlanner.plan(emptyList()).isEmpty())
        assertTrue(plan("Um, uh.").isEmpty())
    }

    @Test fun aTitleWrittenByHandLandsOnItsWords() {
        val ws = say("The cheap one was honestly the best.")
        val g = TitlePlanner.custom(listOf(TitleRow("The cheap one"), TitleRow("won"), TitleRow("best", TitleKind.BIG)), ws)!!
        assertEquals(0, g.rows[0].atMs)
        assertEquals(ws.last().startMs - TitlePlanner.LEAD_MS - g.atMs, g.rows[2].atMs)
        assertTrue(g.rows[1].atMs in 1 until g.rows[2].atMs)
        assertTrue(g.durationMs >= g.rows[2].atMs + 1000)
        assertNull(TitlePlanner.custom(emptyList(), ws))
    }

    @Test fun cutsAndSpeedMoveTheRowsWithTheirWords() {
        val g = Graphic("t", GraphicType.TITLE, 1000, 3000, rows = listOf(TitleRow("One"), TitleRow("Two", atMs = 2000)))
        val map = TimeMap(listOf(Segment(500, 1500), Segment(2500, 5000)))
        val tl = CaptionTimeline.build(emptyList(), emptyList(), map, false, false, listOf(g))
        val r = tl.popups.single()
        assertEquals(500, r.startMs)
        assertEquals(0L, r.beats[0])
        // 2000 ms in the video is 1000 ms sooner once the second in between is gone.
        assertEquals(1000L, r.beats[2])
        assertEquals(2500, r.endMs)
    }

    @Test fun theCameraStaysCalmUnderTitles() {
        val ws = say("I made fifty thousand dollars in one insane month. Nobody believed it. Then everything changed. It was crazy. " + "Stop wasting your money. This is the secret.")
        val groups = EmphasisDetector.markKeys(CaptionGrouper.group(ws, 3))
        val map = TimeMap(listOf(Segment(0, ws.last().endMs + 500)))
        val loud = CaptionTimeline.build(groups, emptyList(), map, false, false, viral = true).motion!!
        val calm = CaptionTimeline.build(groups, emptyList(), map, false, false, TitlePlanner.plan(ws), viral = true).motion!!
        assertTrue(!loud.calm && loud.slams.isNotEmpty())
        assertTrue(calm.calm && calm.slams.isEmpty())
        val cam = Camera()
        for (t in 0..ws.last().endMs step 100) { calm.camera(t, cam); assertTrue(cam.scale <= 1.16f && cam.rotation == 0f) }
    }

    @Test fun titlesTakeThePlaceOfPopUpsAndGiveItBack() {
        val p = project("Step one, always hook your viewer in the first three seconds. My revenue went from ten thousand dollars to fifty thousand dollars. It's not talent, it's consistency.")
        val creator = EditStyles.apply(p, EditStyle.CREATOR)
        assertTrue(creator.titlesOn && creator.graphics.any { it.isTitle } && creator.graphics.none { it.isPopUp })
        assertEquals("creator", creator.style.templateId)
        assertTrue(!creator.effects.emojiPops)
        val hype = EditStyles.apply(creator, EditStyle.HYPE)
        assertTrue(hype.graphics.none { it.isTitle } && hype.graphics.any { it.isPopUp })
        // One changed by hand is the person's own now, and stays.
        val mine = creator.graphics.first { it.isTitle }.copy(auto = false)
        val kept = GraphicDetector.refreshed(creator.copy(graphics = listOf(mine), autoTitles = false))
        assertNotNull(kept.graphics.firstOrNull { it.id == mine.id })
    }

    @Test fun oldVideosKeepTheirPopUps() {
        val p = project("My revenue went from ten thousand dollars to fifty thousand dollars.")
        assertTrue(!p.titlesOn)
        assertTrue(GraphicDetector.forProject(p, p.words).none { it.isTitle })
    }

    @Test fun aTitleSitsOverTheHeadOrClearOfTheFace() {
        val (a, b) = PopupSpot.title(0.755f, 0.3f, 0.52f)
        assertTrue(a >= 0.05f && b <= 0.3f && b > a)
        // No room over the head: under the face, above the captions.
        val (c, d) = PopupSpot.title(0.755f, 0.06f, 0.4f)
        assertTrue("$c..$d", c >= 0.38f && d <= 0.755f)
    }

    @Test fun theMoneyGetsItsOwnTitleAfterTheMonths() {
        val all = plan("For the first three months I made zero dollars. Then it changed.")
        assertTrue(all.first().said(), "3 MONTHS" in all.first().said())
        assertEquals(listOf("I made", "$0"), all[1].rows.map { it.text })
    }

    @Test fun aShortSentenceIsntSplitJustToLeaveOneWord() {
        assertEquals(listOf("no perfect time"), plan("There is no perfect time.").first().rows.map { it.text }.filter { it.isNotEmpty() })
    }

    @Test fun smallCaptionsLeaveRoomForATitleUnderACloseFace() {
        val (a, b) = PopupSpot.title(0.72f, 0.1f, 0.52f, PopupSpot.SMALL_CAPTION)
        assertTrue("$a..$b", a >= 0.52f && b <= 0.72f && b - a > 0.08f)
    }

    @Test
    fun aShortTextBecomesRows() {
        assertEquals(listOf("Wait for it"), TitlePlanner.rowsOf("Wait for it").map { it.text })
        assertEquals(listOf("Watch this", "until the end"), TitlePlanner.rowsOf(" Watch this  until the end ").map { it.text })
        assertEquals(3, TitlePlanner.rowsOf("The one habit that changed how I edit").size)
        assertTrue(TitlePlanner.rowsOf("  ").isEmpty())
    }

    /** "Se hai un" is full of words that are Hindi in English letters too. */
    @Test fun italianTitlesAreItalian() {
        val text = "Se hai un negozio online, smetti di fare questo errore. Il segreto è semplice: rispondi subito ai tuoi clienti. " +
            "Ho perso tremila euro in un mese perché non lo sapevo. Ma adesso le vendite crescono ogni settimana."
        val titles = plan(text)
        println(titles.map { it.said() })
        assertTrue(titles.map { it.said() }.toString(), titles.size >= 2)
        // No title ends on a small word that belongs to the next one.
        val loose = setOf("IL", "LA", "DI", "UN", "UNA", "CHE", "È", "PER", "IN", "AI", "TUOI", "LE", "NON", "LO")
        titles.forEach { t -> assertTrue(t.said(), t.said().split(" ").last() !in loose) }
    }
}
