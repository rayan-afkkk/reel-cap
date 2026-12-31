package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropPartsTest {
    private val studio = Backdrop(BackdropKind.STUDIO)
    private val blur = Backdrop(BackdropKind.BLUR)
    private val red = Backdrop(BackdropKind.COLOR, 0xFFFF0000.toInt())

    private fun project() = Project("p", "Test", "", 0, 0, durationMs = 20_000, keepSegments = listOf(Segment(0, 20_000)))

    @Test fun onlyThePartAskedForChanges() {
        val p = project().withBackdrop(studio, 4000L..8000L)
        assertEquals(null, p.backdrop)
        assertEquals(listOf(BackdropSpan(4000, 8000, studio)), p.backdropSpans())
        // A second one leaves the first alone.
        val two = p.withBackdrop(blur, 12_000L..15_000L)
        assertEquals(listOf(BackdropSpan(4000, 8000, studio), BackdropSpan(12_000, 15_000, blur)), two.backdropSpans())
        // One over it takes only what it covers.
        assertEquals(
            listOf(BackdropSpan(4000, 6000, studio), BackdropSpan(6000, 10_000, red), BackdropSpan(12_000, 15_000, blur)),
            two.withBackdrop(red, 6000L..10_000L).backdropSpans(),
        )
        assertEquals(listOf(BackdropSpan(4000, 5000, studio), BackdropSpan(7000, 8000, studio)), p.withBackdrop(null, 5000L..7000L).backdropSpans())
        // Next to each other with the same background: one.
        assertEquals(1, p.withBackdrop(studio, 8000L..9000L).backdropParts.size)
    }

    @Test fun theWholeVideoTakesThePartsWithIt() {
        val p = project().withBackdrop(studio, 4000L..8000L)
        assertEquals(listOf(BackdropSpan(0, 20_000, blur)), p.withBackdrop(blur).backdropSpans())
        assertEquals(emptyList<BackdropSpan>(), p.withBackdrop(null).backdropSpans())
        assertEquals(listOf(BackdropSpan(0, 20_000, red)), p.withBackdrop(red, 0L..20_000L).backdropSpans())
        // The room back for a part of a video that has another background everywhere else.
        assertEquals(listOf(BackdropSpan(0, 5000, blur), BackdropSpan(6000, 20_000, blur)), project().withBackdrop(blur).withBackdrop(null, 5000L..6000L).backdropSpans())
        // Too short to see: nothing.
        assertEquals(project(), project().withBackdrop(red, 5000L..5100L))
    }

    @Test fun everyMixOfBackgroundsHasItsOwnFile() {
        fun key(p: Project) = BackdropParts.key(p.backdropSpans(), 1_000_000, p.durationMs)
        val keys = listOf(
            project().withBackdrop(studio), project().withBackdrop(blur), project().withBackdrop(studio, 4000L..8000L),
            project().withBackdrop(studio, 4000L..8001L), project().withBackdrop(blur, 4000L..8000L),
        ).map(::key)
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(key(project().withBackdrop(studio, 4000L..8000L)), key(project().withBackdrop(studio, 4000L..8000L)))
        assertNotEquals(keys[0], BackdropParts.key(project().withBackdrop(studio).backdropSpans(), 1_000_001, 20_000))
        assertTrue(keys.all { it.length < 80 && it.all { c -> c.isLetterOrDigit() || c in "_-" } })
    }

    @Test fun timesOfTheEditedVideoAreFoundInTheOriginal() {
        // Two seconds cut out in the middle, then a part at double speed.
        val map = TimeMap(listOf(Segment(0, 5000), Segment(7000, 10_000), Segment(10_000, 20_000, speed = 2f)))
        fun near(a: LongRange, b: LongRange) = assertTrue("$b", kotlin.math.abs(a.first - b.first) <= 2 && kotlin.math.abs(a.last - b.last) <= 2)
        near(1000L..3000L, map.sourceRanges(1000, 3000).single())
        // Over the cut it is one part with what was cut between, so the background doesn't stop there.
        near(4000L..8000L, map.sourceRanges(4000, 6000).single())
        near(9000L..14_000L, map.sourceRanges(7000, 10_000).single())
        assertEquals(emptyList<LongRange>(), map.sourceRanges(20_000, 25_000))
        // Clips in another order stay apart.
        val turned = TimeMap(listOf(Segment(10_000, 15_000), Segment(0, 5000)))
        assertEquals(2, turned.sourceRanges(4000, 6000).size)
    }
}
