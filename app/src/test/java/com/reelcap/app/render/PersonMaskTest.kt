package com.reelcap.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonMaskTest {
    private val n = PersonMask.N

    /** A dark person in the middle of a light room, with [stray] an unsure patch on the wall. */
    private fun scores(stray: Boolean = false) = FloatArray(n * n * PersonMask.CLASSES).also { s ->
        for (y in 0 until n) for (x in 0 until n) {
            val at = (y * n + x) * PersonMask.CLASSES
            val person = x in n / 3..2 * n / 3 && y > n / 4
            val wall = stray && x < 12 && y < 12
            s[at] = if (person) -6f else if (wall) 0f else 6f
            s[at + 1] = if (person) 6f else if (wall) 0.4f else -6f
        }
    }

    @Test
    fun findsThePersonAndLeavesTheRoom() {
        val m = PersonMask()
        m.update(scores())
        assertTrue(m.person[(n / 2) * n + n / 2] > 0.95f)
        assertTrue(m.person[(n / 2) * n + 10] < 0.05f)
        assertEquals(0.25f, m.share(), 0.03f)
    }

    @Test
    fun aPatchOfWallItIsUnsureAboutIsNotAPerson() {
        val m = PersonMask()
        m.update(scores(stray = true))
        assertTrue(m.person[5 * n + 5] < 0.1f)
        assertTrue(m.person[(n / 2) * n + n / 2] > 0.95f)
    }

    @Test
    fun anEmptyRoomHasNobodyInIt() {
        val m = PersonMask()
        m.update(FloatArray(n * n * PersonMask.CLASSES).also { s -> for (i in 0 until n * n) s[i * PersonMask.CLASSES] = 8f })
        assertTrue(m.share() < 0.005f)
    }
}
