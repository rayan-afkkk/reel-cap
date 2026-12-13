package com.reelcap.app.caption

import com.reelcap.app.data.Segment
import com.reelcap.app.data.TimeMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ViralMotionTest {

    // 20 s of source with a long pause cut at 5 s (a new section) and a short one at 12 s.
    private val map = TimeMap(listOf(Segment(0, 5000), Segment(6200, 12000), Segment(12300, 20000)))

    private fun groups(text: String, wordMs: Long = 400): List<RenderGroup> {
        val words = text.split(" ").mapIndexed { i, t ->
            RenderWord(t, i * wordMs, (i + 1) * wordMs - 40, isKey = ViralMotion.isImpact(t))
        }
        return words.chunked(3).mapIndexed { i, ws -> RenderGroup("g$i", ws.first().startMs, ws.last().endMs, ws) }
    }

    private val talk = groups(
        "so here is the thing nobody tells you about growing a page from scratch in a year " +
            "we went from zero to fifty thousand dollars a month and honestly it was not luck at all " +
            "it was three simple habits that you can start today and I will show you every single one right now",
    )

    @Test
    fun framing_keeps_changing_but_never_flickers() {
        val plan = ViralMotion.plan(talk, map, map.editedDurationMs)
        val starts = plan.shots.map { it.startMs }
        assertTrue("several framings over the video", plan.shots.size >= 5)
        starts.zipWithNext { a, b ->
            assertTrue("no flicker: ${b - a} ms", b - a >= ViralMotion.MIN_SHOT_MS)
            assertTrue("something changes often: ${b - a} ms", b - a <= ViralMotion.BEAT_MS + 1300)
        }
        plan.shots.zipWithNext { a, b -> assertTrue("consecutive shots differ", a.scale != b.scale || a.dx != b.dx) }
        // Every cut gets its own framing, so jump cuts read as deliberate.
        assertTrue(starts.contains(map.offsetOf(1)))
    }

    @Test
    fun camera_never_shows_an_edge() {
        val plan = ViralMotion.plan(talk, map, map.editedDurationMs)
        val cam = Camera()
        var t = 0L
        while (t < map.editedDurationMs) {
            plan.camera(t, cam)
            assertTrue("zoomed in or level at $t", cam.scale >= 1f)
            val room = (cam.scale - 1f) / 2f
            assertTrue("shift inside the zoom at $t", abs(cam.dx) <= room + 1e-4f && abs(cam.dy) <= room + 1e-4f)
            t += 10
        }
        // Opens with a quick zoom-out.
        plan.camera(0, cam)
        val first = cam.scale
        plan.camera(MotionPlan.OPEN_MS, cam)
        assertTrue(first > cam.scale + 0.1f)
    }

    @Test
    fun slams_land_on_strong_words_and_keep_the_whole_amount() {
        val plan = ViralMotion.plan(talk, map, map.editedDurationMs)
        assertTrue(plan.slams.isNotEmpty())
        assertTrue(plan.slams.any { it.text == "fifty thousand dollars" })
        plan.slams.zipWithNext { a, b -> assertTrue(b.startMs - a.startMs >= ViralMotion.SLAM_GAP_MS) }
        plan.slams.forEach { assertTrue("readable", it.endMs - it.startMs >= 550) }
        // Each slam comes with a shake.
        plan.slams.forEach { s -> assertTrue(plan.shakes.contains(s.startMs)) }
    }

    @Test
    fun flashes_only_where_a_long_pause_was_cut() {
        val plan = ViralMotion.plan(talk, map, map.editedDurationMs)
        assertEquals(listOf(map.offsetOf(1)), plan.flashes)
        assertTrue(plan.flashAt(map.offsetOf(1)) > 0.5f)
        assertEquals(0f, plan.flashAt(map.offsetOf(1) + MotionPlan.FLASH_MS), 0f)
        assertEquals(0f, plan.flashAt(map.offsetOf(2)), 0f)
    }

    @Test
    fun knows_impact_words() {
        listOf("never", "\$10,000", "50%", "FREE", "millions", "fifty").forEach { assertTrue(it, ViralMotion.isImpact(it)) }
        listOf("the", "a", "7", "hello", "", "and").forEach { assertTrue(it, !ViralMotion.isImpact(it)) }
    }

    @Test
    fun timeline_uses_the_viral_camera_only_when_on() {
        val words = talk.flatMap { it.words }.map { com.reelcap.app.data.Word(it.text, it.startMs, it.endMs, isKey = it.isKey) }
        val cg = words.chunked(3).mapIndexed { i, ws -> com.reelcap.app.data.CaptionGroup("c$i", ws) }
        val one = TimeMap(listOf(Segment(0, 20_000)))
        val on = CaptionTimeline.build(cg, emptyList(), one, uppercase = true, romanize = false, viral = true)
        val off = CaptionTimeline.build(cg, emptyList(), one, uppercase = true, romanize = false, viral = false)
        assertTrue(on.motion != null && on.hasCamera)
        assertTrue(off.motion == null && !off.hasCamera)
        val cam = Camera()
        off.camera(5000, cam)
        assertEquals(1f, cam.scale, 0f)
    }
}
