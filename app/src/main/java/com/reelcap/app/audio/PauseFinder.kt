package com.reelcap.app.audio

import android.content.Context
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.update.Live
import com.reelcap.app.whisper.WhisperLib
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Listens for talking in a project's sound and works out which pauses to cut (see [SpeechMap]). */
@Singleton
class PauseFinder @Inject constructor(@ApplicationContext private val context: Context, private val projects: ProjectRepository) {

    /**
     * Where people talk in [pcm], the sound of project [id]. The detector's answer is kept, so asking again is instant.
     * In [cleaned] sound the music is gone: whatever can still be heard is the voice, also when it sings, which the
     * detector doesn't always take for a voice.
     */
    fun listen(id: String, pcm: FloatArray, strength: Float = 0f, cleaned: Boolean = false): SpeechMap {
        val kept = projects.voiceFile(id)
        val steps = (pcm.size + SpeechMap.STEP - 1) / SpeechMap.STEP
        val known = if (kept.exists() && kept.lastModified() >= projects.pcmFile(id).lastModified()) {
            AudioAnalysis.readFloats(kept)?.takeIf { it.size in steps - 1..steps + 1 }
        } else null
        val started = android.os.SystemClock.elapsedRealtime()
        val voice = known ?: hear(pcm)?.also { heard ->
            if (cleaned) SpeechMap.addSung(heard, pcm)
            runCatching { AudioAnalysis.writeFloats(kept, heard) }
            val took = android.os.SystemClock.elapsedRealtime() - started
            com.reelcap.app.analytics.Analytics.timing("Voice check", took)
            android.util.Log.i("EdioPauses", "listened to ${pcm.size / AudioDecoder.SAMPLE_RATE} s in $took ms")
        }
        return SpeechMap.of(pcm, voice, strength)
    }

    /** Null when the detector can't run: loudness alone decides then. */
    fun hear(pcm: FloatArray): FloatArray? = try {
        if (pcm.size < SpeechMap.STEP) null
        else WhisperLib.nativeVoice(context.assets.open(MODEL).use { it.readBytes() }, pcm)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        com.reelcap.app.analytics.Analytics.error(e, "voice detector")
        null
    } catch (e: LinkageError) {
        null
    }

    companion object {
        private const val MODEL = "speech/voice.bin"

        /** The "How much to cut" slider, saved in dB since the first version, as -1 (less) to 1 (more). */
        fun strength(db: Float): Float = ((db + 40f) / 15f).coerceIn(-1f, 1f)

        /** That slider in a word. */
        fun strengthWord(db: Float): String = strength(db).let { if (it < -0.4f) "Less" else if (it > 0.4f) "More" else "Normal" }

        /** Should the parts without talking stay in this video? See [ActionCheck]. */
        fun keepsAction(map: SpeechMap, pauses: List<com.reelcap.app.data.Segment>, videoMs: Long, cleaned: Boolean, face: Boolean): Boolean {
            val live = Live.current
            return live.flags.keepAction && ActionCheck.keeps(map, pauses, videoMs, cleaned, face, ActionCheck.Limits(live.tuning.safeKeepActionUnder, live.tuning.safeKeepActionSound))
        }

        fun pacing(): SpeechMap.Pacing = Live.current.tuning.let { SpeechMap.Pacing(it.safeCutPausesFrom, it.safeKeepAfterWord, it.safeKeepBeforeWord) }
    }
}
