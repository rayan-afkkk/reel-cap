package com.reelcap.app.data

import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.caption.EditSample
import com.reelcap.app.caption.EmphasisDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Switching a video between big titles and pop-ups, and back. */
class EditStylesTest {

    private fun video(): Project {
        var at = 200L
        val words = "I made 50,000 dollars with just my phone. You need three things: a camera, good light and one idea. Post every single day.".split(' ')
            .map { w -> Word(w, at, at + 300).also { at += if (w.endsWith('.')) 700 else 340 } }
        return Project("p", "Test", "", 0, 0, at + 500, words = words, groups = EmphasisDetector.markKeys(CaptionGrouper.group(words, 3)), cutSilences = false).withDerived()
    }

    @Test
    fun eachStartBringsItsOwnCaptionsAndGraphics() {
        val big = EditStyles.start(video(), EditStyle.CREATOR)
        assertEquals(EditStyle.CREATOR, big.startStyle)
        assertEquals(Templates.CREATOR, big.style.templateId)
        assertTrue(big.graphics.any { it.isTitle } && big.graphics.none { it.isPopUp } && !big.effects.emojiPops)
        val pop = EditStyles.start(big, EditStyle.POPUPS)
        assertEquals(EditStyle.POPUPS, pop.startStyle)
        assertEquals("bold_pop", pop.style.templateId)
        assertTrue(pop.graphics.any { it.isPopUp } && pop.graphics.none { it.isTitle } && pop.effects.emojiPops)
    }

    @Test
    fun aVideoKnowsWhichStyleItIsIn() {
        for (s in EditStyle.starts) assertEquals(s, EditStyles.start(video(), s).look)
        assertEquals(null, EditStyles.apply(EditStyles.start(video(), EditStyle.CREATOR), EditStyle.HYPE).look)
        assertEquals(null, EditStyles.apply(video(), EditStyle.STORY).look)
    }

    @Test
    fun cutsAndOwnAdditionsStay() {
        val mine = Graphic("mine", GraphicType.TEXT, 1000, label = "Mine", auto = false)
        val p = video().copy(cutSilences = false, cutFillers = false, graphics = listOf(mine), grade = ColorGrade(ColorFilterKind.WARM))
        for (s in EditStyle.starts) {
            val out = EditStyles.start(p, s)
            assertTrue(out.graphics.any { it.id == "mine" })
            assertTrue(!out.cutSilences && !out.cutFillers && out.grade.filter == ColorFilterKind.WARM)
        }
    }

    @Test
    fun aVideoStillBeingCaptionedOnlyTakesTheChoice() {
        val empty = Project("p", "Test", "", 0, 0, 0)
        val out = EditStyles.start(empty, EditStyle.CREATOR)
        assertTrue(out.autoTitles && !out.graphicsDetected && out.graphics.isEmpty())
        assertTrue(!EditStyles.start(out, EditStyle.POPUPS).autoTitles)
    }

    @Test
    fun theSampleShowsWhatEachStyleDoes() {
        val big = EditSample.of(EditStyle.CREATOR, 680, 1000, 0.23f, 0.53f)
        val pop = EditSample.of(EditStyle.POPUPS, 680, 1000, 0.23f, 0.53f)
        assertTrue(big.project.graphics.count { it.isTitle } >= 3)
        assertTrue(pop.project.graphics.count { it.isPopUp } >= 2)
        // All of it is said and shown before the preview starts over.
        for (s in listOf(big, pop)) assertTrue(s.project.words.last().endMs + 500 <= EditSample.LENGTH_MS && s.project.graphics.all { it.atMs + 1000 < EditSample.LENGTH_MS })
        assertEquals("WITH JUST MY PHONE", pop.project.graphics.first { it.type == GraphicType.COUNTER }.label)
    }
}
