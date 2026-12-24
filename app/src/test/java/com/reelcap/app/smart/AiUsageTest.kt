package com.reelcap.app.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiUsageTest {
    @Test fun threePromptsPerVideoThenNoMore() {
        var u = AiUsage("2026-12")
        repeat(3) { assertTrue(u.check("a", 30, 3).allowed); u = u.take("a") }
        val c = u.check("a", 30, 3)
        assertFalse(c.allowed)
        assertEquals(0, c.promptsLeft)
        assertEquals(29, c.videosLeft)
    }

    @Test fun thirtyVideosAMonthButStartedOnesCanFinish() {
        var u = AiUsage("2026-12")
        (1..30).forEach { u = u.take("v$it") }
        assertFalse(u.check("new", 30, 3).allowed)
        assertTrue(u.check("v1", 30, 3).allowed) // its other prompts are still there
    }

    @Test fun aNewMonthStartsEmptyAndFailedPromptsComeBack() {
        val u = AiUsage("2026-11").take("a").take("a").take("a")
        assertTrue(u.on("2026-12").check("a", 30, 3).allowed)
        val back = u.giveBack("a")
        assertTrue(back.check("a", 30, 3).allowed)
        assertEquals(0, AiUsage("2026-12").take("b").giveBack("b").videosUsed())
    }

    @Test fun drawnScenesAreOnePoolForEveryVideo() {
        val u = AiUsage("2026-12").draw("a", 10).draw("b", 5).draw("c", 20)
        assertEquals(35, u.scenesUsed())
        assertEquals(0, u.requestsUsed())
        assertEquals(33, u.draw("a", -2).scenesUsed())
        assertFalse("b" in u.draw("b", -9).drawn)
        assertEquals(0, u.on("2027-01").scenesUsed())
        // Asking for scenes is still a request like any other.
        assertEquals(3, u.take("a").take("a").take("b").requestsUsed())
    }

    @Test fun aSecondPhoneCarriesOnWhereTheFirstStopped() {
        val s = AiUsage.Shared("2026-12", requests = 299, scenes = 60, videos = 30)
        val u = AiUsage("2026-12", shared = s).on("2026-12")
        assertEquals(60, u.scenesUsed())
        assertFalse(u.check("new", 30, 10).allowed) // 30 videos were already edited, on the other phone
        assertTrue(u.take("a").check("a", 30, 10).allowed)
        assertEquals(1, u.take("a").check("a", 30, 10).promptsLeft)
        assertFalse(u.take("a").copy(shared = s.copy(requests = 300)).check("a", 30, 10).allowed)
        // What this phone counted itself still stands when the endpoint knows less.
        assertEquals(2, AiUsage("2026-12", shared = AiUsage.Shared("2026-12", requests = 1)).take("a").take("a").requestsUsed())
        // And last month's numbers don't carry over.
        assertEquals(0, u.on("2027-01").requestsUsed())
        assertTrue(u.on("2027-01").check("new", 30, 10).allowed)
    }
}
