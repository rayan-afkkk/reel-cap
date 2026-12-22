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

    @Test fun knowsWhenAStackIsTooTallForTheSpaceUnderTheChin() {
        assertTrue(PopupSpot.hasRoom(0.525f, 0.25f, captions, 0.12f, 0.4f))
        assertTrue(!PopupSpot.hasRoom(0.525f, 0.45f, captions, 0.12f, 0.4f))
        assertTrue(PopupSpot.hasRoom(0.3f, 0.45f, captions, -1f, -1f))
    }

    @Test fun aTallPopUpFitsBetweenChinAndCaptions() {
        val (y, k) = PopupSpot.fit(0.525f, 0.05f, 0.22f, captions, 0.12f, 0.4f)
        assertTrue("$k", k in 0.78f..0.82f)
        assertEquals(0.4336f, y - 0.05f * k, 0.002f)
        assertEquals(0.65f, y + 0.22f * k, 0.002f)
    }

    @Test fun captionsWinWhenThereIsNoRoom() {
        val (y, k) = PopupSpot.fit(0.525f, 0.2f, 0.22f, captions, 0.12f, 0.4f)
        assertEquals(0.7f, k, 0.001f)
        assertEquals(0.65f, y + 0.22f * k, 0.002f)
    }

    @Test fun captionsAtTheTopPushItDown() {
        val (y, k) = PopupSpot.fit(0.35f, 0.15f, 0.1f, 0.2f, -1f, -1f)
        assertEquals(1f, k, 0.001f)
        assertEquals(0.42f, y, 0.001f)
    }

    @Test fun aSmallPopUpStaysPut() {
        val (y, k) = PopupSpot.fit(0.525f, 0.05f, 0.05f, captions, 0.12f, 0.4f)
        assertEquals(0.525f, y, 0.001f)
        assertEquals(1f, k, 0.001f)
    }

    @Test fun neverPushedOffTheFrame() {
        val (y, k) = PopupSpot.fit(0.3f, 0.5f, 0.5f, captions, -1f, -1f)
        assertTrue("$y", y - 0.5f * k >= 0.079f)
    }

    @Test fun aFaceThatFillsTheFrameKeepsTheUsualPlace() = assertEquals(0.22f, PopupSpot.y(captions, 0.05f, 0.7f), 0.001f)
}
