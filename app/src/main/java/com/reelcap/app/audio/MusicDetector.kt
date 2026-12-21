package com.reelcap.app.audio

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Finds music in a video's sound, on the device. Edio only edits voice videos, so a video with music
 * (a song, a beat, background music under the voice) is turned away before any editing starts.
 * Voice and sound effects are fine: only the "music", beat and genre labels count (not single
 * instrument sounds such as a bell, a gong or one drum hit), and the music has to keep going for a
 * few seconds, so a short whoosh, ding or boom never blocks a video.
 *
 * A small sound classifier scores about one second of audio at a time; [decide] makes the call from
 * those scores, so the rule can be tested without the model.
 */
object MusicDetector {
    private const val MODEL = "sound/yamnet.tflite"
    private const val WINDOW = 15_600 // 0.975 s at 16 kHz, the model's input
    /**
     * Class indices that mean music: "Music" itself, "Drum kit" and "Drum machine" (beats), and the
     * genre and mood labels ("Pop music" through "Scary music"). Single instruments are left out,
     * because sound effects often sound like one (a bell, a chime, a cymbal crash).
     */
    private val MUSIC_CLASSES = intArrayOf(132, 157, 158) + (211..276).toList().toIntArray()
    private const val CLASSES = 521
    /** At most this many windows are scored, spread over the video, so long videos stay quick. */
    private const val MAX_WINDOWS = 400

    /** A window with a music score at least this high counts as music. Clean speech scores close to 0. */
    const val WINDOW_THRESHOLD = 0.3f
    /** Music must show up in at least this many windows (about two seconds) ... */
    const val MIN_WINDOWS = 2
    /** ... and in at least this share of the video, so one odd second never blocks a video. */
    const val MIN_SHARE = 0.03f

    /** After music removal a little leftover is normal (a beat under a word), so only a clear return of music counts. */
    const val CLEANED_THRESHOLD = 0.5f
    const val CLEANED_SHARE = 0.15f

    data class Result(val hasMusic: Boolean, val musicSeconds: Float, val share: Float)

    /** Scores [pcm] (16 kHz mono). Returns null if the classifier can't run on this phone. */
    fun analyze(context: Context, pcm: FloatArray, cleaned: Boolean = false, onProgress: (Float) -> Unit = {}): Result? {
        if (pcm.size < WINDOW) return Result(false, 0f, 0f)
        val interpreter = runCatching { Interpreter(loadModel(context), Interpreter.Options().setNumThreads(2)) }.getOrNull() ?: return null
        try {
            val total = pcm.size / WINDOW
            val step = if (total <= MAX_WINDOWS) 1f else total / MAX_WINDOWS.toFloat()
            val count = minOf(total, MAX_WINDOWS)
            val scores = FloatArray(count)
            val input = ByteBuffer.allocateDirect(WINDOW * 4).order(ByteOrder.nativeOrder())
            val output = Array(1) { FloatArray(CLASSES) }
            for (i in 0 until count) {
                val start = (i * step).toInt() * WINDOW
                input.rewind()
                for (k in 0 until WINDOW) input.putFloat(pcm[start + k])
                input.rewind()
                interpreter.run(input, output)
                var m = 0f
                for (c in MUSIC_CLASSES) if (output[0][c] > m) m = output[0][c]
                scores[i] = m
                onProgress((i + 1) / count.toFloat())
            }
            val hits = scores.count { it >= (if (cleaned) CLEANED_THRESHOLD else liveThreshold()) }
            val seconds = hits * step * WINDOW / AudioDecoder.SAMPLE_RATE.toFloat()
            return Result(if (cleaned) decideCleaned(scores) else decide(scores, liveThreshold(), liveShare()), seconds, if (count == 0) 0f else hits / count.toFloat())
        } finally {
            interpreter.close()
        }
    }

    /** The call for a video whose music was already removed. */
    fun decideCleaned(scores: FloatArray): Boolean {
        if (scores.isEmpty()) return false
        val hits = scores.count { it >= CLEANED_THRESHOLD }
        return hits >= MIN_WINDOWS && hits >= scores.size * CLEANED_SHARE
    }

    /** Music has to keep going: at least [SUSTAIN] of any [SPAN] seconds in a row. Sound effects are short. */
    const val SPAN = 5
    const val SUSTAIN = 3

    /** The call from per-second music scores. */
    fun decide(scores: FloatArray, threshold: Float = WINDOW_THRESHOLD, share: Float = MIN_SHARE): Boolean {
        if (scores.isEmpty()) return false
        val hits = scores.count { it >= threshold }
        return hits >= MIN_WINDOWS && hits >= scores.size * share && sustained(scores, threshold)
    }

    /** True when some stretch of [SPAN] windows has at least [SUSTAIN] music windows. */
    fun sustained(scores: FloatArray, threshold: Float): Boolean {
        val span = minOf(SPAN, scores.size)
        val need = minOf(SUSTAIN, span)
        var run = 0
        for (i in scores.indices) {
            if (scores[i] >= threshold) run++
            if (i >= span && scores[i - span] >= threshold) run--
            if (i >= span - 1 && run >= need) return true
        }
        return false
    }

    /** The thresholds can be tuned over the air (clamped to safe ranges). */
    private fun liveThreshold() = com.reelcap.app.update.Live.current.tuning.safeMusicThreshold
    private fun liveShare() = com.reelcap.app.update.Live.current.tuning.safeMusicMinShare

    private fun loadModel(context: Context): ByteBuffer {
        val bytes = context.assets.open(MODEL).use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
    }
}
