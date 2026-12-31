package com.reelcap.app.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonMaskTest {
    private val w = 96
    private val h = 160
    private val mid = (h / 2) * w + w / 2

    private fun inside(x: Int, y: Int, dx: Int = 0) = x in w / 3 + dx..2 * w / 3 + dx && y > h / 4

    /** A person in the middle, [dx] blocks to the side, with [stray] a loose patch on the wall it is that sure about. */
    private fun found(dx: Int = 0, stray: Float = 0f) = FloatArray(w * h) { i ->
        val x = i % w; val y = i / w
        if (inside(x, y, dx)) 1f else if (x < 5 && y < 5) stray else 0f
    }

    /** They are dark red, the room is light green. */
    private fun colours(dx: Int = 0) = FloatArray(w * h * 3).also { c ->
        for (i in 0 until w * h) {
            val p = inside(i % w, i / w, dx)
            c[i * 3] = if (p) 0.5f else 0.7f; c[i * 3 + 1] = if (p) 0.1f else 0.9f; c[i * 3 + 2] = if (p) 0.1f else 0.7f
        }
    }

    @Test
    fun findsThePersonAndLeavesTheRoom() {
        val m = PersonMask(w, h)
        m.update(found(), colours())
        assertTrue(m.person[mid] > 0.95f)
        assertTrue(m.person[(h / 2) * w + 5] < 0.05f)
        assertEquals(0.25f, m.share(), 0.03f)
        assertArrayEquals(intArrayOf(w / 3, h / 4 + 1, 2 * w / 3 + 1, h), m.bounds())
    }

    @Test
    fun aLoosePatchOfWallIsNotAPerson() {
        val m = PersonMask(w, h)
        m.update(found(stray = 0.7f), colours())
        assertTrue(m.person[2 * w + 2] < 0.01f)
        assertTrue(m.person[mid] > 0.95f)
    }

    @Test
    fun anEmptyRoomHasNobodyInIt() {
        val m = PersonMask(w, h)
        m.update(FloatArray(w * h), colours())
        assertEquals(0f, m.share(), 0.001f)
        assertNull(m.bounds())
    }

    @Test
    fun somebodyWhoMovesLeavesNoGhost() {
        val m = PersonMask(w, h)
        m.update(found(), colours())
        m.update(found(dx = 6), colours(dx = 6))
        // Where they were a frame ago is all room, and where they are now is all them.
        assertTrue(m.person[(h / 2) * w + w / 3 + 1] < 0.02f)
        assertTrue(m.person[(h / 2) * w + 2 * w / 3 + 4] > 0.98f)
    }

    @Test
    fun whatStandsStillGetsOneAnswer() {
        // A box on the shelf, taken for a person in every third look, while the person themselves moves about.
        fun box(x: Int, y: Int) = x in 2..21 && y in 10..39
        fun look(k: Int, on: Boolean): PersonLook {
            val dx = (k % 3 - 1) * 4
            val f = found(dx)
            for (i in f.indices) if (box(i % w, i / w)) f[i] = if (on) 1f else 0f
            return PersonLook(colours(dx), f)
        }
        val still = StillParts.of(w, h, List(12) { look(it, it % 3 == 0) })
        assertNotNull(still)
        val m = PersonMask(w, h, still)
        for (k in 0 until 6) {
            val l = look(k, k % 3 == 0)
            m.update(l.person, l.rgb)
            assertTrue("look $k", m.person[25 * w + 11] < 0.05f)
            assertTrue("look $k", m.person[mid] > 0.95f)
        }
        // Too few looks, or a camera that never holds still, say nothing.
        assertNull(StillParts.of(w, h, List(3) { look(it, true) }))
        val shaky = List(8) { k -> PersonLook(FloatArray(w * h * 3) { (it * 31 + k * 57) % 97 / 97f }, found()) }
        assertNull(StillParts.of(w, h, shaky))
    }

    @Test
    fun theEdgeGetsTheColoursOfWhatItBelongsTo() {
        val m = PersonMask(w, h)
        val rgb = colours()
        m.update(found(), rgb)
        m.tints(rgb)
        // Right at the edge of them: their red on one side, the green of the room on the other.
        val at = ((h / 2) / 2 * m.tintW + (w / 3) / 2) * 4
        fun v(b: Byte) = (b.toInt() and 255) / 255f
        assertEquals(0.5f, v(m.own[at]), 0.05f); assertEquals(0.1f, v(m.own[at + 1]), 0.05f)
        assertEquals(0.7f, v(m.around[at]), 0.05f); assertEquals(0.9f, v(m.around[at + 1]), 0.05f)
        // The blurred room has none of their colour in it, not even behind them.
        m.blurRoom(rgb)
        val back = ((h / 2) / 4 * m.roomW + m.roomW / 2) * 4
        assertEquals(0.9f, v(m.room[back + 1]), 0.05f)
    }

    @Test
    fun framesAreLookedAtInTheirOwnShape() {
        for (aspect in listOf(9f / 16, 3f / 4, 1f, 16f / 9)) {
            val (bw, bh) = PersonMask.blocks(aspect)
            assertTrue("$bw x $bh", bw % 32 == 0 && bh % 32 == 0)
            assertEquals(aspect, bw / bh.toFloat(), aspect * 0.12f)
        }
        assertEquals(288 to 512, PersonMask.blocks(9f / 16))
        val half = PersonMask.resize(found(), w, h, w / 2, h / 2)
        assertTrue(half[(h / 4) * (w / 2) + w / 4] > 0.99f && half[0] < 0.01f)
    }

    @Test
    fun cutOutFilesAreFoundByWhatTheyHold() {
        val name = CutoutFiles.name(123_456, 2000L..5250L)
        assertEquals(2000L..5250L, CutoutFiles.range(name, 123_456))
        // Of another video, or no such file at all.
        assertNull(CutoutFiles.range(name, 123_457))
        assertNull(CutoutFiles.range("cutout1_x.bin", 123_456))
        assertNull(CutoutFiles.range("source.mp4", 123_456))
        assertEquals(1750L..5250L, CutoutFiles.padded(2000L..5000L, 60_000))
        assertEquals(0L..60_000L, CutoutFiles.padded(100L..59_900L, 60_000))
    }
}
