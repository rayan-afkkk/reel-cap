package com.reelcap.app.data

import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.TransitionMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionsTest {
    private val base = Project(id = "p", name = "", sourceUri = "", createdAt = 0, updatedAt = 0, durationMs = 12_000, width = 1080, height = 1920, splits = listOf(4_000, 8_000)).withDerived()
    private fun plan(p: Project) = Transitions.plan(p, TimeMap(p.keepSegments, p.leadMs, p.tailMs))

    @Test fun `it plays where the clips meet`() {
        val p = base.copy(transitions = listOf(ClipTransition(4_000, TransitionKind.FADE)))
        assertEquals(listOf(RenderTransition(4_000, Transitions.HALF_MS, TransitionKind.FADE)), plan(p))
    }

    @Test fun `it goes with its clip when the clips are reordered`() {
        val p = base.copy(order = listOf(4_000, 0, 8_000), transitions = listOf(ClipTransition(4_000, TransitionKind.ZOOM), ClipTransition(0, TransitionKind.WIPE))).withDerived()
        // The clip from 4 s now comes first, so nothing leads into it.
        assertEquals(listOf(RenderTransition(4_000, Transitions.HALF_MS, TransitionKind.WIPE)), plan(p))
    }

    @Test fun `none under b-roll, and never longer than half a clip`() {
        val covered = base.copy(transitions = listOf(ClipTransition(4_000, TransitionKind.FADE)), broll = listOf(BRoll("b", BRollKind.IMAGE, "x.jpg", 3_000, 2_000)))
        assertTrue(plan(covered).isEmpty())
        val short = base.copy(splits = listOf(4_000, 4_300), transitions = listOf(ClipTransition(4_000, TransitionKind.FADE))).withDerived()
        assertEquals(150L, plan(short).single().halfMs)
    }

    @Test fun `a moving picture always covers the frame`() {
        for (kind in listOf(TransitionKind.ZOOM, TransitionKind.SWIPE, TransitionKind.SPIN)) {
            val tr = RenderTransition(1_000, Transitions.HALF_MS, kind)
            for (t in 700L..1_300L step 5) {
                val cam = Camera()
                TransitionMotion.move(tr, t, cam)
                val pose = VideoPose().apply { scale = cam.scale; x = cam.dx; rotation = cam.rotation }
                assertTrue("$kind at $t: ${cam.scale} ${cam.dx} ${cam.rotation}", !Framing.leavesGaps(pose, 9f / 16f, 9f / 16f))
            }
        }
    }
}
