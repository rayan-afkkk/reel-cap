package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.Pictures
import com.reelcap.app.data.Project

/** Finds a good place for a picture nobody placed: off the speaker's face, and a logo out of the way of the titles. */
object PictureSpot {
    /** Smaller than this part of what was asked for and it's no longer the size they meant. */
    private const val LEAST = 0.68f
    private const val SMALLEST = 0.4f
    /** The measured face ends just above the chin. */
    private const val CHIN = 0.14f
    /** How far to each side of the middle a speaker's head usually reaches. */
    private const val HEAD_HALF = 0.2f
    private const val TOP = 0.075f
    private const val BOTTOM = 0.84f

    /** [g], moved over or under the speaker's face when it would cover it, and a little smaller if the room there asks for it. */
    fun clear(g: Graphic, p: Project): Graphic {
        if (g.fillsFrame || g.x < 0f || g.y < 0f) return g
        val e = FramePlan.effects(p)
        if (e.headTop < 0f || e.headBottom <= e.headTop) return g
        val (w1, h1) = Pictures.size(g.value, g.design, CaptionTimeline.aspect(p))
        val w = w1 * g.scale; val h = h1 * g.scale
        val chin = e.headBottom + (e.headBottom - e.headTop) * CHIN
        val beside = g.x + w / 2 <= 0.5f - HEAD_HALF || g.x - w / 2 >= 0.5f + HEAD_HALF
        if (beside || g.y + h / 2 <= e.headTop || g.y - h / 2 >= chin) return g
        val over = e.headTop - TOP
        val captions = p.style.basePlace.y - PopupSpot.CAPTION_HALF
        // Room down to the captions; with captions elsewhere, down to where the apps draw their own buttons.
        val under = (if (captions > chin) captions else BOTTOM) - chin
        return when {
            over >= h * LEAST && (over >= h || over >= under) -> g.fitted(h, over / h) { tall -> e.headTop - maxOf(over, tall) / 2 }
            under >= h * LEAST -> g.fitted(h, under / h) { tall -> chin + maxOf(under, tall) / 2 }
            // No room for it whole: the captions are drawn on top of it, the face isn't.
            BOTTOM - chin >= h * LEAST -> g.fitted(h, LEAST) { tall -> chin + tall / 2 }
            // A tall one: small enough for the room there is.
            else -> maxOf(over, BOTTOM - chin).let { room -> g.fitted(h, room / h, SMALLEST) { tall -> if (room > over) chin + tall / 2 else e.headTop - tall / 2 } }
        }
    }

    /** At most as large as the [room] (a part of [h], its height now) allows, with its middle where [y] says for that height. */
    private inline fun Graphic.fitted(h: Float, room: Float, least: Float = LEAST, y: (Float) -> Float): Graphic {
        val k = room.coerceIn(least, 1f)
        return copy(scale = scale * k, y = y(h * k))
    }

    /** The corner for a logo nobody placed: where the titles, pop-ups and captions of this video don't come by. */
    fun corner(p: Project): String {
        val busyTop = p.graphics.any { !it.isPicture && !it.isScene && !it.isNotice && (it.isTitle && it.y < 0f || it.y in 0f..0.28f) }
        val captions = p.style.basePlace.y
        val lowCaptions = captions > 0.75f
        return if (CaptionTimeline.aspect(p) < 0.7f && busyTop && !lowCaptions || captions < 0.2f) "bottom-left" else "top-right"
    }
}
