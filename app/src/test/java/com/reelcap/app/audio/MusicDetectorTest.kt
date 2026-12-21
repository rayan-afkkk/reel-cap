package com.reelcap.app.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicDetectorTest {
    @Test
    fun clean_speech_passes() {
        assertFalse(MusicDetector.decide(FloatArray(60) { 0.01f }))
        assertFalse(MusicDetector.decide(FloatArray(0)))
    }

    @Test
    fun one_odd_second_does_not_block() {
        val s = FloatArray(60) { 0.02f }
        s[10] = 0.9f
        assertFalse(MusicDetector.decide(s))
    }

    @Test
    fun background_music_under_the_voice_blocks() {
        // Music under the whole video, scored moderately because the voice is on top.
        assertTrue(MusicDetector.decide(FloatArray(40) { if (it % 2 == 0) 0.35f else 0.2f }))
    }

    @Test
    fun a_short_song_clip_blocks() {
        val s = FloatArray(30) { 0f }
        for (i in 5..8) s[i] = 0.8f
        assertTrue(MusicDetector.decide(s))
    }

    @Test
    fun scattered_sound_effects_pass() {
        // A whoosh, a ding and a boom here and there: loud, but each only a second long.
        val s = FloatArray(30) { 0.02f }
        for (i in listOf(3, 9, 15, 21, 27)) s[i] = 0.9f
        assertFalse(MusicDetector.decide(s))
        // Two effects back to back still aren't music.
        val t = FloatArray(30) { 0.02f }.also { it[10] = 0.8f; it[11] = 0.8f }
        assertFalse(MusicDetector.decide(t))
    }

    @Test
    fun a_beat_that_keeps_going_blocks() {
        assertTrue(MusicDetector.decide(FloatArray(12) { 0.6f }))
    }

    @Test
    fun leftover_after_removal_passes_but_clear_music_does_not() {
        val leftover = FloatArray(22) { 0f }.also { it[3] = 0.6f; it[9] = 0.4f; it[15] = 0.55f }
        assertFalse(MusicDetector.decideCleaned(leftover))
        assertTrue(MusicDetector.decideCleaned(FloatArray(22) { if (it % 3 == 0) 0.7f else 0.1f }))
    }
}
