package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingTest {
    private val tall = 9f / 16f
    private fun pose(change: VideoPose.() -> Unit) = VideoPose().apply(change)

    @Test fun `a covering video leaves no gaps`() {
        assertFalse(Framing.leavesGaps(VideoPose(), 16f / 9f, tall))
        assertFalse(Framing.leavesGaps(pose { scale = 1.4f; x = 0.15f }, tall, tall))
        assertTrue(Framing.leavesGaps(pose { scale = 0.8f }, tall, tall))
        assertTrue(Framing.leavesGaps(pose { x = 0.1f }, tall, tall))
        assertTrue(Framing.leavesGaps(pose { rotation = 5f }, tall, tall))
    }

    @Test fun `cover zoom hides the corners of a turned video`() {
        for (deg in listOf(2f, 8f, 20f, 45f, 90f, -12f)) {
            val z = Framing.coverZoom(deg, tall)
            assertFalse("$deg", Framing.leavesGaps(pose { rotation = deg; scale = z * 1.001f }, tall, tall))
            assertTrue("$deg", Framing.leavesGaps(pose { rotation = deg; scale = z * 0.95f }, tall, tall))
        }
    }

    @Test fun `a wide video fits a tall frame across its full width`() {
        val c = Framing.corners(pose { scale = Framing.fitScale(16f / 9f, tall) }, 16f / 9f, 1080f, 1920f)
        assertEquals(0f, c[0], 1f)
        assertEquals(1080f, c[2], 1f)
        assertEquals(1080f * 9 / 16, c[5] - c[1], 1f)
        assertEquals(960f, (c[1] + c[5]) / 2, 1f)
    }

    @Test fun `changing part of a look keeps the rest of it`() {
        val whole = Framing.with(emptyList(), Segment(0, 10_000)) { it.copy(volume = 0.5f) }
        assertEquals(listOf(ClipLook(0, 10_000, volume = 0.5f)), whole)
        val part = Framing.with(whole, Segment(4_000, 6_000)) { it.copy(zoom = 1.5f) }
        assertEquals(listOf(ClipLook(0, 4_000, 0.5f), ClipLook(4_000, 6_000, 0.5f, 1.5f), ClipLook(6_000, 10_000, 0.5f)), part)
        // Back to normal: nothing is stored for it.
        val reset = Framing.with(part, Segment(4_000, 6_000)) { it.copy(zoom = 1f, volume = 1f) }
        assertEquals(listOf(ClipLook(0, 4_000, 0.5f), ClipLook(6_000, 10_000, 0.5f)), reset)
    }

    @Test fun `a clip volume is its own part of the video`() {
        val p = Project(id = "p", name = "", sourceUri = "", createdAt = 0, updatedAt = 0, durationMs = 10_000, width = 1080, height = 1920, looks = listOf(ClipLook(4_000, 6_000, volume = 0f)))
        val kept = p.computeKeepSegments()
        assertEquals(listOf(0L to 4_000L, 4_000L to 6_000L, 6_000L to 10_000L), kept.map { it.startMs to it.endMs })
        assertEquals(1f, p.volumeAt(3_999), 0f)
        assertEquals(0f, p.volumeAt(4_000), 0f)
        assertEquals(1f, p.volumeAt(6_000), 0f)
        assertNull(p.lookAt(6_000))
    }

    @Test fun `camera follow is part of where the video sits`() {
        val p = Project(id = "p", name = "", sourceUri = "", createdAt = 0, updatedAt = 0, durationMs = 10_000, width = 1920, height = 1080, looks = listOf(ClipLook(0, 5_000, zoom = 1.2f, rotation = 90f), ClipLook(5_000, 8_000, zoom = 0.5f)), export = ExportSettings(frame = FrameMode.VERTICAL))
        val path = com.reelcap.app.caption.FollowPath(1000, floatArrayOf(0.4f, 0.4f), floatArrayOf(0.5f, 0.5f), 1.1f)
        val plan = com.reelcap.app.caption.FramePlan(p, path)
        val out = VideoPose()
        val (wide, _) = Framing.cover(16f / 9f, tall)
        // Untouched: the point the camera looks at is in the middle of the frame.
        plan.pose(9_000, out)
        assertEquals(1.1f, out.scale, 1e-4f)
        assertEquals(0.1f * wide * 1.1f, out.x, 1e-3f)
        assertEquals(0f, out.y, 1e-4f)
        // Turned a quarter, what was a move to the right is one down.
        plan.pose(1_000, out)
        assertEquals(1.32f, out.scale, 1e-4f)
        assertEquals(0f, out.x, 1e-3f)
        assertEquals(0.1f * wide * tall * 1.32f, out.y, 1e-3f)
        // A clip made small stays where it was put.
        plan.pose(6_000, out)
        assertEquals(0.5f, out.scale, 1e-4f)
        assertEquals(0f, out.x, 1e-4f)
    }
}
