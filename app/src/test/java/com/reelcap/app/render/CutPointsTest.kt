package com.reelcap.app.render

import com.reelcap.app.data.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CutPointsTest {
    private val rate = 44_100L
    private val sound = LongArray(5_380) { it * 1024L * 1_000_000 / rate }
    private val keep = (0 until 30).map { Segment(it * 4_000L + 137 * it % 900, it * 4_000L + 3_100 + 61 * it % 700) }

    /** What the player plays of the sound: the packets that start inside the part. */
    private fun played(c: Cut) = sound.count { it >= c.startUs && it < c.endUs } * 1024L * 1_000_000 / rate

    @Test fun soundAndPictureStayTogetherOverManyCuts() {
        val cuts = CutPoints.of(keep, sound)
        var off = 0L
        cuts.forEach { off += played(it) - (it.endUs - it.startUs) }
        assertTrue("$off us apart at the end", abs(off) < 100)
        assertTrue(cuts.drop(1).all { it.joins })
        assertFalse(cuts.first().joins)
        // Without lining up it would have been off by a good part of a packet at every cut.
        assertTrue(keep.sumOf { played(Cut(it.startMs * 1000, it.endMs * 1000, false)) - it.durationMs * 1000 }.let { abs(it) } > 5_000)
    }

    @Test fun cutsMoveLessThanHalfAPacket() {
        CutPoints.of(keep, sound).zip(keep).forEach { (c, s) ->
            assertTrue(abs(c.startUs - s.startMs * 1000) <= 11_700)
            assertTrue(abs(c.endUs - s.endMs * 1000) <= 11_700)
        }
    }

    @Test fun splitWithoutAGapLosesNothing() {
        val cuts = CutPoints.of(listOf(Segment(1_000, 2_005), Segment(2_005, 3_000)), sound)
        assertEquals(cuts[0].endUs, cuts[1].startUs)
        assertEquals(played(Cut(cuts[0].startUs, cuts[1].endUs, false)), cuts.sumOf { played(it) })
    }

    @Test fun startsOverWhenTheSpeedChanges() {
        val cuts = CutPoints.of(listOf(Segment(0, 1_000), Segment(1_500, 2_500, speed = 2f), Segment(3_000, 4_000, speed = 2f)), sound)
        assertEquals(listOf(false, false, true), cuts.map { it.joins })
    }

    @Test fun startsOverWhereTheSoundIsMissingOrUnknown() {
        assertTrue(CutPoints.of(keep, null).none { it.joins })
        // The sound ends after ten seconds, the picture goes on.
        val short = sound.copyOf(431)
        val cuts = CutPoints.of(listOf(Segment(0, 4_000), Segment(5_000, 9_000), Segment(11_000, 12_000), Segment(13_000, 14_000)), short)
        assertEquals(listOf(false, true, false, false), cuts.map { it.joins })
        assertEquals(Cut(11_000_000, 12_000_000, false), cuts[2])
    }

    @Test fun aSilentVideoJustRunsOn() {
        val cuts = CutPoints.of(listOf(Segment(0, 1_000), Segment(2_000, 3_000)), LongArray(0))
        assertEquals(listOf(Cut(0, 1_000_000, false), Cut(2_000_000, 3_000_000, true)), cuts)
    }

    @Test fun aTinyPartIsLeftAsItIs() {
        val cuts = CutPoints.of(listOf(Segment(0, 1_000), Segment(2_000, 2_004), Segment(3_000, 4_000)), sound)
        assertEquals(Cut(2_000_000, 2_004_000, false), cuts[1])
        assertFalse(cuts[2].joins)
    }
}
