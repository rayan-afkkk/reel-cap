package com.reelcap.app.caption

/** Picks the height a pop-up sits at when the user hasn't placed it: clear of the captions and of the speaker's face. */
object PopupSpot {
    /** Nothing goes higher: the apps draw their own buttons there. */
    private const val SAFE_TOP = 0.08f
    /** Room captions take above and below their centre. */
    const val CAPTION_HALF = 0.07f
    /** The same for one small line of words. */
    const val SMALL_CAPTION = 0.045f
    private const val SAFE_BOTTOM = 0.84f
    /** Half of a usual pop-up, and the gap that holds one comfortably. */
    private const val HALF = 0.09f
    private const val ROOMY = 0.2f
    /** The measured face ends just above the chin: stay clear of it by this much of the head's height. */
    private const val CHIN = 0.12f
    /** Smaller than this and its text gets hard to read. */
    const val MIN_FIT = 0.7f

    /** All values are fractions of the frame height; [headTop] and [headBottom] are -1 when no face was found. */
    fun y(captionY: Float, headTop: Float, headBottom: Float): Float {
        val usual = when {
            captionY < 0.38f -> 0.5f
            captionY < 0.6f -> 0.2f
            else -> 0.22f
        }
        if (headTop < 0f || headBottom <= headTop) return usual
        if (usual + HALF <= headTop || usual - HALF >= headBottom) return usual

        // The free bands around the head, minus the captions.
        val capTop = captionY - CAPTION_HALF
        val capBottom = captionY + CAPTION_HALF
        val gaps = buildList {
            fun band(from: Float, to: Float) {
                if (to <= from) return
                if (capBottom <= from || capTop >= to) { add(from to to); return }
                if (capTop > from) add(from to capTop)
                if (capBottom < to) add(capBottom to to)
            }
            band(SAFE_TOP, headTop)
            band(headBottom, SAFE_BOTTOM)
        }
        // Above the head reads best, so it wins whenever it has room; otherwise the widest gap does.
        val best = gaps.firstOrNull { it.second <= headTop && it.second - it.first >= ROOMY } ?: gaps.maxByOrNull { it.second - it.first } ?: return usual
        // Too tight everywhere: the face fills the frame, so keep the usual place.
        if (best.second - best.first < HALF) return usual
        return (best.first + best.second) / 2f
    }

    /** Titles start a little lower than pop-ups may: the apps' own tabs are drawn over the very top. */
    private const val TITLE_TOP = 0.09f
    /** As high as a title may go when the head is close to the top. */
    private const val TITLE_TIGHT = 0.065f
    /** What a title of two lines and a label needs. */
    private const val TITLE_ROOM = 0.115f

    /**
     * Where titles go, top and bottom: over the speaker's head, or under the face when the head is too close to
     * the top. The same for every title of a video, so they don't move around.
     */
    fun title(captionY: Float, headTop: Float, headBottom: Float, captionHalf: Float = CAPTION_HALF): Pair<Float, Float> {
        val known = headTop >= 0f && headBottom > headTop
        val capTop = captionY - captionHalf
        val capBottom = captionY + captionHalf
        // No face to stay clear of: the upper third.
        val over = (if (captionY < 0.38f) maxOf(TITLE_TOP, capBottom) else TITLE_TOP) to (if (known) headTop else 0.32f)
        if (over.second - over.first >= TITLE_ROOM) return over
        if (captionY >= 0.38f && over.second - TITLE_TIGHT >= TITLE_ROOM) return over.second - TITLE_ROOM to over.second
        val from = if (known) headBottom + (headBottom - headTop) * CHIN else maxOf(capBottom, 0.4f)
        val under = (if (capTop <= from) maxOf(from, capBottom) else from) to (if (capTop > from) capTop else SAFE_BOTTOM)
        return if (under.second - under.first > over.second - over.first && under.second - under.first >= TITLE_ROOM * MIN_FIT) under
        // The face fills the frame: the forehead has to give way.
        else TITLE_TOP to TITLE_TOP + TITLE_ROOM
    }

    /** The free space around [y]: from one edge, the captions or the face to the next. */
    private fun space(y: Float, captionY: Float, headTop: Float, headBottom: Float): Pair<Float, Float> {
        var from = SAFE_TOP
        var to = SAFE_BOTTOM
        if (captionY >= y) to = minOf(to, captionY - CAPTION_HALF) else from = maxOf(from, captionY + CAPTION_HALF)
        if (headTop >= 0f && headBottom > headTop) {
            if (headBottom <= y) from = maxOf(from, headBottom + (headBottom - headTop) * CHIN) else if (headTop >= y) to = minOf(to, headTop)
        }
        return from to to
    }

    /** Whether a pop-up this [tall] can go around [y] without covering the captions or the face (shrunk a little if need be). */
    fun hasRoom(y: Float, tall: Float, captionY: Float, headTop: Float, headBottom: Float): Boolean {
        val (from, to) = space(y, captionY, headTop, headBottom)
        return tall * MIN_FIT <= to - from
    }

    /**
     * Fits a pop-up around [y] into the free space there: moves it, and shrinks a tall one a little, so it covers
     * neither the captions nor the face. [above] and [below] are how far it reaches from its centre.
     * Returns its centre and how much smaller to draw it.
     */
    fun fit(y: Float, above: Float, below: Float, captionY: Float, headTop: Float, headBottom: Float): FloatArray {
        val tall = above + below
        if (tall <= 0f) return floatArrayOf(y, 1f)
        val (from, to) = space(y, captionY, headTop, headBottom)
        val captionsUnder = captionY >= y
        if (to <= from) return floatArrayOf(y, 1f)
        val scale = ((to - from) / tall).coerceIn(MIN_FIT, 1f)
        val a = above * scale
        val b = below * scale
        val lowest = to - b
        val highest = from + a
        val spot = when {
            highest <= lowest + 0.0005f -> y.coerceIn(minOf(highest, lowest), lowest)
            // Too tall even so: the captions stay readable.
            captionsUnder -> maxOf(minOf(captionY - CAPTION_HALF, SAFE_BOTTOM) - b, SAFE_TOP + a)
            else -> minOf(maxOf(captionY + CAPTION_HALF, SAFE_TOP) + a, SAFE_BOTTOM - b)
        }
        return floatArrayOf(spot, scale)
    }
}
