package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeMapCardsTest {

    private val keep = listOf(Segment(0, 4000), Segment(6000, 10000, speed = 2f))

    @Test
    fun cardsAddTimeAroundTheVideo() {
        val plain = TimeMap(keep)
        val map = TimeMap(keep, leadMs = 2000, tailMs = 1500)
        assertEquals(plain.editedDurationMs + 3500, map.editedDurationMs)
        assertEquals(2000 + plain.editedDurationMs, map.videoEndMs)
        // The video's first frame now starts after the opening card instead of under it.
        assertEquals(2000L, map.toEdited(0))
        assertEquals(2000L + 4000 + 1000, map.toEdited(8000))
        assertEquals(8000L, map.toSource(2000L + 4000 + 1000))
    }

    @Test
    fun cardTimeIsNotVideoTime() {
        val map = TimeMap(keep, leadMs = 2000, tailMs = 1500)
        assertTrue(map.onCard(0))
        assertTrue(map.onCard(1999))
        assertFalse(map.onCard(2000))
        assertFalse(map.onCard(map.videoEndMs - 1))
        assertTrue(map.onCard(map.videoEndMs))
        assertEquals(0 to 0L, map.locate(500))
        assertEquals(0L, map.toSource(500))
        assertEquals(10000L, map.toSource(map.editedDurationMs - 1))
    }

    @Test
    fun noCardsMeansNoChange() {
        val map = TimeMap(keep)
        assertEquals(map.videoEndMs, map.editedDurationMs)
        assertFalse(map.onCard(0))
        assertFalse(map.onCard(map.editedDurationMs))
        assertEquals(0L, map.toEdited(0))
    }

    @Test
    fun aTitleThatStartsJustBeforeACutEndsStillShows() {
        // The pause 4000-6000 was cut; the word starts at 6000 and its title a beat before that.
        val map = TimeMap(keep)
        assertTrue(map.shows(5930))
        assertEquals(4000L, map.toEdited(5930))
        // In the middle of what was cut there is nothing to show it on.
        assertFalse(map.shows(4800))
        assertTrue(map.shows(3999))
        assertFalse(map.shows(10_000))
        val title = Graphic("t", GraphicType.TITLE, atMs = 5930, durationMs = 2000, label = "Second")
        val gone = title.copy(id = "gone", atMs = 4800)
        val shown = com.reelcap.app.caption.CaptionTimeline.build(emptyList(), emptyList(), map, uppercase = false, romanize = false, graphics = listOf(title, gone)).graphics
        assertEquals(listOf("t"), shown.map { it.g.id })
        assertEquals(4000L, shown[0].startMs)
    }

    @Test
    fun onlyThePartOfAPauseInsideTheTrimCounts() {
        val p = Project("p", "Test", "", 0, 0, durationMs = 10_000, silences = listOf(Segment(500, 1500), Segment(4000, 5000), Segment(9000, 9500)), trim = Segment(1000, 8000))
        assertEquals(listOf(Segment(1000, 1500), Segment(4000, 5000)), p.pausesInTrim())
        assertEquals(3, p.copy(trim = null).pausesInTrim().size)
    }
}
