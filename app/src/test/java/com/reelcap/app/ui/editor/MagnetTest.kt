package com.reelcap.app.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetTest {
    private val centre = listOf(SnapTarget(0.5f, 0.02f, "cx"))

    @Test fun locksOnAndHoldsAgainstSmallMoves() {
        val m = Magnet()
        assertEquals(0.40f, m.pull(0.40f, centre), 0f)
        assertNull(m.held)
        assertEquals(0.5f, m.pull(0.49f, centre), 0f)
        assertTrue(m.justSnapped)
        // A slight nudge past the grab distance stays locked.
        assertEquals(0.5f, m.pull(0.535f, centre), 0f)
        assertFalse(m.justSnapped)
        // A real move lets go.
        assertEquals(0.56f, m.pull(0.56f, centre), 0f)
        assertNull(m.held)
    }

    @Test fun anglesLockStraightHarderThanDiagonals() {
        val m = Magnet()
        assertEquals(0f, m.pull(Snaps.angle(365f), Snaps.angles), 0f)
        m.reset()
        assertEquals(40f, m.pull(40f, Snaps.angles), 0f)
        assertEquals(45f, m.pull(43f, Snaps.angles), 0f)
        assertEquals(-90f, Magnet().pull(Snaps.angle(265f), Snaps.angles), 0f)
    }

    @Test fun edgesLineUpWithTheMargins() {
        // An item 0.2 wide: its left edge sits on the margin when its centre is 0.06 + 0.1.
        val xs = Snaps.xs(-0.1f, 0.1f)
        assertEquals(0.16f, Magnet().pull(0.165f, xs), 1e-6f)
        assertEquals(Snaps.SIDE, Snaps.lineX(xs[1]))
    }
}
