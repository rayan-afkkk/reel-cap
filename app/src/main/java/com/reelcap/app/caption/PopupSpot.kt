package com.reelcap.app.caption

/** Picks the height a pop-up sits at when the user hasn't placed it: clear of the captions and of the speaker's face. */
object PopupSpot {
    /** Nothing goes higher: the apps draw their own buttons there. */
    private const val SAFE_TOP = 0.08f
    /** Room captions take above and below their centre. */
    private const val CAPTION_HALF = 0.07f
    private const val SAFE_BOTTOM = 0.84f
    /** Half of a usual pop-up, and the gap that holds one comfortably. */
    private const val HALF = 0.09f
    private const val ROOMY = 0.2f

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

    /** Moves a tall pop-up off the captions; [above] and [below] are how far it reaches from its centre. */
    fun clear(y: Float, above: Float, below: Float, captionY: Float): Float {
        val capTop = captionY - CAPTION_HALF
        val capBottom = captionY + CAPTION_HALF
        return when {
            y <= captionY && y + below > capTop -> (capTop - below).coerceIn(minOf(SAFE_TOP + above, y), y)
            y > captionY && y - above < capBottom -> (capBottom + above).coerceIn(y, maxOf(SAFE_BOTTOM - below, y))
            else -> y
        }
    }
}
