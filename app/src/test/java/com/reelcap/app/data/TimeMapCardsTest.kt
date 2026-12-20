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
}
