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
}
