package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreeQuotaTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 100 * day

    @Test fun threeFreeVideosAWeek() {
        assertEquals(3, FreeQuota.freeLeft(emptyList(), 3, now))
        assertEquals(1, FreeQuota.freeLeft(listOf(now - day, now - 2 * day), 3, now))
        assertEquals(0, FreeQuota.freeLeft(listOf(now - day, now - 2 * day, now - 3 * day), 3, now))
    }

    @Test fun videosOlderThanAWeekDontCount() {
        assertEquals(2, FreeQuota.freeLeft(listOf(now - 8 * day, now - 10 * day, now - day), 3, now))
    }

    @Test fun nextFreeVideoIsAWeekAfterTheOldestUse() {
        val uses = listOf(now - 6 * day, now - 2 * day, now - day)
        assertEquals(now + day, FreeQuota.nextFreeAt(uses, 3, now))
        assertNull(FreeQuota.nextFreeAt(uses.drop(1), 3, now))
    }

    @Test fun zeroMeansEveryVideoNeedsPro() {
        assertEquals(0, FreeQuota.freeLeft(emptyList(), 0, now))
    }

    @Test fun aBlockedVideoGivesBackItsOwnUse() {
        val uses = listOf(now - 2 * day, now - day, now)
        assertEquals(now - day, FreeQuota.closestUse(uses, now - day - 3_000))
        // Made with Pro, or long ago: nothing was used for it.
        assertNull(FreeQuota.closestUse(uses, now - day / 2))
        assertNull(FreeQuota.closestUse(emptyList(), now))
    }
}
