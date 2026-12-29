package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Videos where what happens matters as much as the talking: their pauses stay in until the person says otherwise. */
class ActionTest {
    private val pauses = listOf(Segment(1000, 4000), Segment(6000, 9000), Segment(12000, 15000))
    private val talk = Project("p", "Test", "", 0, 0, 20_000, silences = pauses).withDerived()
    private val game = talk.copy(cutSilences = false, action = listOf(Segment(0, 20_000))).withDerived()

    private fun Project.length() = keepSegments.sumOf { it.durationMs }

    @Test fun aTalkingVideoIsCut() {
        assertFalse(talk.allAction)
        assertEquals(11_000, talk.length())
    }

    @Test fun aGameStaysWholeUntilThePersonTurnsTheCutsOn() {
        assertTrue(game.allAction)
        assertEquals(20_000, game.length())
        val cut = game.cuttingPauses(true)
        assertEquals(11_000, cut.length())
        assertTrue("captioning it again leaves the switch alone", cut.cutsChosen)
        assertEquals(3, cut.pausesInTrim().size)
        assertEquals("and off again", 20_000, cut.cuttingPauses(false).length())
    }

    @Test fun anEditingStyleLeavesTheActionIn() {
        for (style in EditStyle.entries) {
            assertEquals(style.name, 20_000, EditStyles.apply(game, style).length())
            assertEquals(style.name, 11_000, EditStyles.apply(talk.copy(cutSilences = false), style).length())
        }
    }

    /** A clip of a game added to a talking video: the talking is still cut, the clip is not. */
    @Test fun aClipOfActionInATalkingVideo() {
        val p = talk.copy(action = listOf(Segment(10_000, 20_000))).withDerived()
        assertFalse(p.allAction)
        assertEquals(14_000, p.length())
        assertEquals(2, p.pausesInTrim().size)
        assertEquals("the switch goes back to the same cut", 14_000, p.cuttingPauses(false).cuttingPauses(true).length())
    }
}
