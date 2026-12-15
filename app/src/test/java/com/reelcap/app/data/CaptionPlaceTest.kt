package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptionPlaceTest {
    @Test fun presetIsTheDefaultPlacement() {
        val s = CaptionStyle(position = CaptionPosition.TOP)
        assertEquals(CaptionPosition.TOP.yFraction, s.basePlace.y, 0f)
        assertEquals(0.5f, s.basePlace.x, 0f)
    }

    @Test fun freePlacementWinsOverThePreset() {
        val s = CaptionStyle(position = CaptionPosition.TOP, place = CaptionPlace(0.4f, 0.6f, 1.2f))
        assertEquals(0.6f, s.basePlace.y, 0f)
    }

    @Test fun placementStaysOnTheFrame() {
        val c = CaptionPlace(-1f, 5f, 10f).clamped()
        assertEquals(0.12f, c.x, 0f)
        assertEquals(0.92f, c.y, 0f)
        assertEquals(CaptionPlace.MAX_SCALE, c.scale, 0f)
    }

    @Test fun oldProjectsLoadWithoutPlacements() {
        val g = CaptionGroup("a", emptyList())
        assertNull(g.place)
        assertNull(CaptionStyle().place)
    }
}
