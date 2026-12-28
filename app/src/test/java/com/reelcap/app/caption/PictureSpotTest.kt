package com.reelcap.app.caption

import com.reelcap.app.data.CaptionPlace
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Picture
import com.reelcap.app.data.Pictures
import com.reelcap.app.data.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureSpotTest {
    private val photo = Picture("photo.jpg", 1600, 1200)

    private fun project(top: Float = -1f, bottom: Float = -1f, captions: Float = 0.72f, graphics: List<Graphic> = emptyList()) = Project(
        id = "p", name = "t", sourceUri = "", createdAt = 0, updatedAt = 0, durationMs = 20_000, width = 1080, height = 1920,
        effects = Effects(headTop = top, headBottom = bottom), graphics = graphics, style = CaptionStyle(place = CaptionPlace(y = captions)),
    )

    private fun put(p: Project, place: String = "middle", pic: Picture = photo, size: String = "l"): Pair<Graphic, Pair<Float, Float>> {
        val aspect = CaptionTimeline.aspect(p)
        val g = PictureSpot.clear(Pictures.layer(pic, aspect, place = place, scale = Pictures.SIZES.getValue(size)), p)
        val h = Pictures.size(g.value, g.design, aspect).second * g.scale
        return g to (g.y - h / 2 to g.y + h / 2)
    }

    @Test
    fun aPhotoStaysOffTheFace() {
        for (top in listOf(0.1f, 0.17f, 0.25f, 0.36f, 0.45f)) for (tall in listOf(0.14f, 0.2f, 0.24f)) for (pic in listOf(photo, Picture("t.jpg", 1000, 1500))) {
            for (place in listOf("top", "middle")) {
                val (g, y) = put(project(top, top + tall), place, pic)
                assertTrue("head $top to ${top + tall}, $place: $y", y.second <= top + 0.001f || y.first >= top + tall)
                assertTrue("in the frame $y", y.first >= 0.07f && y.second <= 0.86f)
                assertTrue("size ${g.scale}", g.scale >= 1.6f * (if (pic === photo) 0.67f else 0.5f))
            }
        }
    }

    @Test
    fun aHeadLowInTheFrameLeavesTheRoomOverIt() {
        val (g, y) = put(project(0.45f, 0.65f))
        assertTrue("$y", y.second <= 0.45f)
        assertEquals("full size", 1.6f, g.scale, 0.001f)
    }

    @Test
    fun theWordsStayFreeWhereThereIsRoom() {
        val (_, y) = put(project(0.15f, 0.35f))
        assertTrue("$y", y.second <= 0.72f - PopupSpot.CAPTION_HALF + 0.001f)
    }

    @Test
    fun whatIsClearOfTheFaceStaysWhereItIs() {
        val aspect = 9f / 16f
        // No face found, a small one in a corner, and one that fills the frame.
        val plain = Pictures.layer(photo, aspect, place = "middle", scale = 1.6f)
        assertEquals(plain, PictureSpot.clear(plain, project()))
        val corner = Pictures.layer(photo, aspect, place = "top-right", scale = 0.5f)
        assertEquals(corner, PictureSpot.clear(corner, project(0.05f, 0.3f)))
        val full = Pictures.layer(photo, aspect, place = "full")
        assertEquals(full, PictureSpot.clear(full, project(0.1f, 0.3f)))
    }

    @Test
    fun aLogoKeepsOutOfTheWayOfTheTitles() {
        val title = Graphic("t", GraphicType.TITLE, 1000, 2000)
        assertEquals("top-right", PictureSpot.corner(project()))
        assertEquals("bottom-left", PictureSpot.corner(project(graphics = listOf(title))))
        // Captions down there keep the corner for themselves.
        assertEquals("top-right", PictureSpot.corner(project(captions = 0.8f, graphics = listOf(title))))
        assertEquals("bottom-left", PictureSpot.corner(project(captions = 0.15f)))
        val (_, h) = Pictures.size(2.5, 0, 9f / 16f)
        val y = Pictures.spot("bottom-left", 0.22f, h / 2, 9f / 16f)!!.second
        assertTrue("clear of small captions: ${y - h / 4}", y - h / 4 >= 0.72f + PopupSpot.SMALL_CAPTION)
    }
}
