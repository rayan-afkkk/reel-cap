package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PicturesTest {
    private val tall = 9f / 16f
    private val wide = 16f / 9f

    @Test
    fun everyPictureKeepsItsShapeAndStaysInTheFrame() {
        for (frame in listOf(tall, 1f, 4f / 5f, wide)) for (aspect in listOf(0.2, 0.56, 1.0, 1.78, 4.0)) for (scale in listOf(0.5f, 1f)) {
            val (w, h) = Pictures.size(aspect, PICTURE_PLAIN, frame)
            assertEquals("frame $frame picture $aspect", aspect.toFloat(), w / h * frame, 0.02f * aspect.toFloat())
            for (place in listOf("top-left", "top", "top-right", "left", "middle", "right", "bottom-left", "bottom", "bottom-right")) {
                val (x, y) = Pictures.spot(place, w * scale, h * scale, frame)!!
                assertTrue("$place in $frame", x - w * scale / 2 >= -0.001f && x + w * scale / 2 <= 1.001f && y - h * scale / 2 >= -0.001f && y + h * scale / 2 <= 1.001f)
            }
        }
    }

    @Test
    fun aCircleIsRound() {
        for (frame in listOf(tall, 1f, wide)) {
            val (w, h) = Pictures.size(1.8, PICTURE_CIRCLE, frame)
            assertEquals(1f, w * frame / h, 0.01f)
        }
    }

    @Test
    fun placesAreReadHoweverTheyAreWritten() {
        assertEquals(Pictures.spot("top-left", 0.2f, 0.1f, tall), Pictures.spot("Top_Left", 0.2f, 0.1f, tall))
        assertEquals(Pictures.spot("top-left", 0.2f, 0.1f, tall), Pictures.spot("top left corner", 0.2f, 0.1f, tall))
        assertNull(Pictures.spot("somewhere", 0.2f, 0.1f, tall))
        assertNull(Pictures.spot("", 0.2f, 0.1f, tall))
    }

    @Test
    fun aLogoKeepsItsEdgesAndAPhotoGetsSoftCorners() {
        assertEquals(PICTURE_PLAIN, Pictures.layer(Picture("a", 300, 100, seeThrough = true), tall).design)
        assertEquals(PICTURE_ROUNDED, Pictures.layer(Picture("a", 300, 100), tall).design)
        assertEquals(PICTURE_CIRCLE, Pictures.layer(Picture("a", 300, 100), tall, look = "Circle").design)
        val full = Pictures.layer(Picture("a", 300, 100), tall, place = "full")
        assertTrue(full.fillsFrame && full.wholeFrame && full.isPicture && !full.auto)
        // An unknown place is no reason to lose it.
        assertEquals(Pictures.layer(Picture("a", 300, 100), tall).x, Pictures.layer(Picture("a", 300, 100), tall, place = "by the lamp").x, 0f)
    }

    @Test
    fun aBackgroundIsMadeAgainOnlyWhenSomethingAboutItChanged() {
        fun Backdrop.key(bytes: Long, ms: Long) = BackdropParts.key(BackdropParts.spans(this, emptyList(), ms), bytes, ms)
        val red = Backdrop(BackdropKind.COLOR, 0xFFE0301E.toInt())
        assertEquals(red.key(9_000_000, 30_000), red.copy().key(9_000_000, 30_000))
        val keys = listOf(
            red.key(9_000_000, 30_000), red.key(9_000_001, 30_000), red.copy(color = 0xFF111114.toInt()).key(9_000_000, 30_000), Backdrop().key(9_000_000, 30_000),
            Backdrop(BackdropKind.BLUR).key(9_000_000, 30_000), Backdrop(BackdropKind.PICTURE, file = "a.jpg").key(9_000_000, 30_000), Backdrop(BackdropKind.PICTURE, file = "b.jpg").key(9_000_000, 30_000),
        )
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.all { k -> k.all { it.isLetterOrDigit() || it == '_' || it == '-' } })
        assertNotEquals("", keys.first())
    }
}
