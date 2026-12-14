package com.reelcap.app.caption

import com.reelcap.app.data.SubjectTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class FollowTest {
    private fun track(n: Int, x: (Int) -> Float, y: (Int) -> Float = { 0.35f }) =
        SubjectTrack(250, List(n) { x(it) }, List(n) { y(it) })

    @Test
    fun a_still_speaker_in_the_middle_changes_nothing() {
        val p = FollowPath.build(track(80, { 0.5f }), 1f, 1f)!!
        assertTrue(p.isStill)
    }

    @Test
    fun no_face_means_no_follow() {
        assertNull(FollowPath.build(track(80, { -1f }, { -1f }), 1f, 1f))
    }

    @Test
    fun wide_video_pans_after_the_speaker_without_zooming() {
        // A landscape video in a 9:16 frame: the window is about a third of the width.
        val (w, h) = FollowPath.window(16f / 9f, 9f / 16f)
        val p = FollowPath.build(track(120, { if (it < 60) 0.3f else 0.7f }), w, h)!!
        assertEquals(1f, p.zoom, 0f)
        val pan = Pan()
        p.at(2_000, pan)
        assertTrue("on the left at first: ${pan.cx}", pan.cx < 0.4f)
        p.at(28_000, pan)
        assertTrue("on the right later: ${pan.cx}", pan.cx > 0.6f)
        // Never past the picture's edge.
        var t = 0L
        while (t < 30_000) {
            p.at(t, pan)
            assertTrue(pan.cx >= w / 2 - 1e-4f && pan.cx <= 1 - w / 2 + 1e-4f)
            t += 50
        }
    }

    @Test
    fun a_moving_speaker_in_a_full_frame_gets_a_gentle_zoom_and_smooth_motion() {
        val p = FollowPath.build(track(160, { 0.5f + 0.15f * sin(it / 20f) }), 1f, 1f)!!
        assertTrue(p.zoom > 1f && p.zoom <= FollowPath.MAX_ZOOM)
        val pan = Pan()
        var prev = -1f
        var t = 0L
        while (t < 40_000) {
            p.at(t, pan)
            if (prev >= 0f) assertTrue("smooth at $t", abs(pan.cx - prev) < 0.01f)
            prev = pan.cx
            val w = 1f / p.zoom
            assertTrue(pan.cx >= w / 2 - 1e-4f && pan.cx <= 1 - w / 2 + 1e-4f)
            t += 20
        }
    }

    @Test
    fun small_wobbles_stay_inside_the_dead_zone() {
        val (w, h) = FollowPath.window(16f / 9f, 9f / 16f)
        val p = FollowPath.build(track(80, { 0.5f + if (it % 2 == 0) 0.005f else -0.005f }), w, h)!!
        val pan = Pan()
        p.at(5_000, pan)
        val a = pan.cx
        p.at(15_000, pan)
        assertEquals(a, pan.cx, 0.003f)
    }
}
