package com.reelcap.app.caption

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupSpotTest {
    private val captions = 0.72f

    @Test fun noFaceKeepsTheUsualPlace() = assertEquals(0.22f, PopupSpot.y(captions, -1f, -1f), 0.001f)

    @Test fun roomAboveTheHeadKeepsTheUsualPlace() = assertEquals(0.22f, PopupSpot.y(captions, 0.4f, 0.6f), 0.001f)

    @Test fun aHeadNearTheTopSendsItUnderTheChin() {
        val y = PopupSpot.y(captions, 0.12f, 0.4f)
        assertTrue("$y", y > 0.45f && y < 0.62f)
    }

    @Test fun aHeadInTheMiddleSendsItAbove() {
        val y = PopupSpot.y(0.3f, 0.45f, 0.62f)
        assertTrue("$y", y > 0.62f || y < 0.45f)
    }

    @Test fun aFaceThatFillsTheFrameKeepsTheUsualPlace() = assertEquals(0.22f, PopupSpot.y(captions, 0.05f, 0.7f), 0.001f)
}
