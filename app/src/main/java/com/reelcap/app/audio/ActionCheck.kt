package com.reelcap.app.audio

import com.reelcap.app.data.Segment

/**
 * Tells a video of someone talking from one where what happens matters as much: a game, a match, cooking, a workout.
 * In the first the quiet between two sentences is a pause and goes. In the second it's the video itself, so it stays
 * until the person turns the cuts on.
 */
object ActionCheck {
    /** Set over the air, see [com.reelcap.app.update.LiveConfig.Tuning]. */
    data class Limits(
        /** A video the cuts leave more of than this is a talking video, whatever can be heard in its pauses. */
        val mostLeft: Float = 0.75f,
        /** ... otherwise sound worth hearing in this share of it, all of which the cuts would take, makes it action. */
        val sound: Float = 0.08f,
    )

    /** Getting ready before the first word, and reaching for the phone after the last one, are not action. */
    private const val ENDS_MS = 5_000L
    /** With nobody to be seen talking, cuts that would take more than half of a silent video are not about pauses. */
    private const val HALF = 0.5f
    /** A video that had music under it was put together already: there are few real pauses left in one. */
    private const val EDITED = 0.6f

    /**
     * Should [pauses] stay in a video of [videoMs]? [cleaned]: its music was taken out, and with it the sound of a game, so
     * only how much would be left can tell. [face]: someone is in the picture; true when that isn't known.
     */
    fun keeps(map: SpeechMap, pauses: List<Segment>, videoMs: Long, cleaned: Boolean, face: Boolean, limits: Limits = Limits()): Boolean {
        if (videoMs <= 0) return false
        val counted = pauses.filterNot { it.durationMs < ENDS_MS && (it.startMs <= 0 || it.endMs >= videoMs - 50) }
        val left = 1f - counted.sumOf { it.durationMs }.toFloat() / videoMs
        if (counted.isEmpty() || left >= limits.mostLeft) return false
        if (cleaned && left < EDITED) return true
        if (map.lively(counted) >= limits.sound * videoMs) return true
        return !face && left < HALF
    }
}
