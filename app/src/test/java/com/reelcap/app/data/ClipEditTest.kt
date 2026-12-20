package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipEditTest {
    private fun project(vararg changes: (Project) -> Project): Project {
        var p = Project("p", "Test", "", 0, 0, durationMs = 10_000, cutSilences = false, cutFillers = false)
        changes.forEach { p = it(p) }
        return p.withDerived()
    }

    @Test fun carriedClipPlaysInItsNewPlace() {
        // Three clips; the last one is carried to the front.
        val p = project({ it.copy(splits = listOf(3000, 6000), order = listOf(6000, 0, 3000)) })
        assertEquals(listOf(Segment(6000, 10_000), Segment(0, 3000), Segment(3000, 6000)), p.orderedClips())
        assertEquals(listOf(Segment(6000, 10_000), Segment(0, 3000), Segment(3000, 6000)), p.keepSegments)
        val map = p.timeMap()
        assertEquals(10_000, map.editedDurationMs)
        assertEquals(0, map.toEdited(6000))
        assertEquals(4000, map.toEdited(0))
        assertEquals(7000, map.toEdited(3000))
        assertEquals(6000L, map.toSource(0))
        assertEquals(4000L to 7000L, map.rangeOf(0, 3000))
        assertEquals(0L to 4000L, map.rangeOf(6000, 10_000))
    }

    @Test fun aSplitAfterReorderingStaysWithItsClip() {
        val p = project({ it.copy(splits = listOf(3000, 6000, 8000), order = listOf(6000, 0, 3000)) })
        // 8000 is new: it plays right after the clip it was cut from.
        assertEquals(listOf(6000L, 8000L, 0L, 3000L), p.orderedClips().map { it.startMs })
    }

    @Test fun splitsMakeClipsWithoutCuttingAnything() {
        val p = project({ it.copy(splits = listOf(4000)) })
        assertEquals(listOf(Segment(0, 4000), Segment(4000, 10_000)), p.clips())
        assertEquals(10_000, p.editedDurationMs)
    }

    @Test fun deletedClipLeavesTheVideo() {
        val p = project({ it.copy(splits = listOf(3000, 6000), removed = listOf(Segment(3000, 6000))) })
        assertEquals(listOf(Segment(0, 3000), Segment(6000, 10_000)), p.clips())
        assertEquals(7000, p.editedDurationMs)
    }

    @Test fun doubleSpeedHalvesTheClip() {
        val p = project({ it.copy(splits = listOf(4000), speeds = listOf(Segment(4000, 10_000, 2f))) })
        assertEquals(4000 + 3000L, p.editedDurationMs)
        val map = TimeMap(p.keepSegments)
        assertEquals(4000, map.toEdited(4000))
        assertEquals(5000, map.toEdited(6000))
        assertEquals(6000, map.toSource(5000))
        // A clipped player seeks in source time within the sped-up part.
        assertEquals(1 to 2000L, map.locate(5000))
        assertEquals(7000, map.editedDurationMs)
    }

    @Test fun slowMotionStretchesTheClip() {
        val map = TimeMap(listOf(Segment(0, 2000, 0.5f), Segment(2000, 3000)))
        assertEquals(5000, map.editedDurationMs)
        assertEquals(2000, map.toEdited(1000))
        assertEquals(1000, map.toSource(2000))
        assertEquals(4000, map.toEdited(2000))
    }

    @Test fun speedFollowsTheClipThroughSilenceCuts() {
        val p = project({ it.copy(cutSilences = true, silences = listOf(Segment(5000, 5500)), speeds = listOf(Segment(4000, 10_000, 2f))) })
        assertEquals(listOf(Segment(0, 4000), Segment(4000, 5000, 2f), Segment(5500, 10_000, 2f)), p.keepSegments)
    }
}
