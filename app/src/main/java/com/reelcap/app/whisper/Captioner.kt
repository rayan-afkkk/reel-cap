package com.reelcap.app.whisper

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import com.reelcap.app.audio.AudioDecoder
import com.reelcap.app.caption.UrduRoman
import com.reelcap.app.data.Language
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.Word
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

data class Transcript(val words: List<Word>, val language: String)

/** Turns the sound of a video into captions: which language, which caption engine, and in which letters. */
@Singleton
class Captioner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val models: ModelManager,
    private val whisper: WhisperEngine,
) {
    @Volatile private var urdu: UrduRoman? = null

    /**
     * [quality] is the one picked in Settings. Urdu and Hindi use the accurate one whatever it says: the others get too
     * many words wrong. [cleaned] sound had music taken out of it. [status] is told what is happening, in words.
     */
    suspend fun write(
        pcm: FloatArray, language: Language, script: ScriptMode, quality: WhisperModel, cleaned: Boolean,
        status: (String) -> Unit, onProgress: (Float) -> Unit,
    ): Transcript {
        if (language == Language.AUTO || !twoScripts(language.code) || quality == WhisperModel.SMALL) {
            if (!models.isReady(quality)) status("Finishing setup")
            models.awaitReady(quality)
        }
        status(WRITING)
        val heard = if (language == Language.AUTO) whisper.languageOf(pcm, models.file(quality)) else Spoken(language.code)
        val first = write(pcm, heard.code, script, quality, cleaned, status, onProgress)
        if (first.words.isNotEmpty() || heard.maybe == null) return first
        // The language was a guess and nothing came of it: once more with the next likeliest.
        onProgress(0f)
        return write(pcm, heard.maybe, script, quality, cleaned, status, onProgress).takeIf { it.words.isNotEmpty() } ?: first
    }

    private suspend fun write(
        pcm: FloatArray, spoken: String, script: ScriptMode, quality: WhisperModel, cleaned: Boolean,
        status: (String) -> Unit, onProgress: (Float) -> Unit,
    ): Transcript {
        // Spoken Hindi and Urdu are one language, and the engine is far better at writing it in Urdu letters. In English
        // letters nobody sees which of the two it was.
        val written = if (twoScripts(spoken) && script == ScriptMode.ROMAN) "ur" else spoken
        var words: List<Word>? = null
        if (twoScripts(spoken) && quality != WhisperModel.SMALL) {
            val better = accurate(spoken, status, onProgress)
            status(WRITING)
            onProgress(0f)
            if (better != null) words = try {
                whisper.transcribe(pcm, better, written, careful(pcm), cleaned, onProgress)
            } catch (e: ModelLoadException) {
                // Not enough memory for it just now: the usual one can still do it.
                com.reelcap.app.analytics.Analytics.error(e, "accurate captions")
                if (models.damaged(WhisperModel.SMALL)) models.delete(WhisperModel.SMALL)
                null
            }
        }
        if (words == null) {
            if (!models.isReady(quality)) status("Finishing setup")
            val file = models.awaitReady(quality)
            status(WRITING)
            words = whisper.transcribe(pcm, file, written, careful(pcm) && quality == WhisperModel.SMALL && spoken != "en", cleaned, onProgress)
        }
        if (cleaned) words = heard(words, pcm)
        if (script == ScriptMode.ROMAN && written == "ur") {
            val text = roman().write(words.map { it.text })
            words = words.mapIndexed { i, w -> w.copy(text = text[i]) }.filter { it.text.isNotBlank() }
        }
        return Transcript(words, spoken)
    }

    /** Weighing several versions takes twice as long: only where that isn't minutes. */
    private fun careful(pcm: FloatArray) = WhisperLib.fast && pcm.size < 90 * AudioDecoder.SAMPLE_RATE

    /** The accurate engine, fetched the first time it's needed. Null when it can't be had: no internet, or too small a phone. */
    private suspend fun accurate(code: String, status: (String) -> Unit, onProgress: (Float) -> Unit): File? {
        val model = WhisperModel.SMALL
        if (models.isReady(model)) return models.file(model)
        if (!hasRoom(context) || !online()) return null
        status("One-time setup for ${if (code == "ur") "Urdu" else "Hindi"} captions, ${model.sizeLabel}")
        return coroutineScope {
            val ready = async { runCatching { models.awaitReady(model) } }
            var seen = -1L
            var still = 0
            while (!ready.isCompleted) {
                delay(1_000)
                val now = (models.states.value[model] as? ModelState.Downloading)?.downloadedBytes ?: 0L
                onProgress((now.toFloat() / model.approxBytes).coerceIn(0f, 1f))
                still = if (now == seen) still + 1 else 0
                seen = now
                if (still >= STUCK_SECONDS) {
                    // It goes on by itself once there is internet again; this video doesn't wait for it.
                    ready.cancel()
                    return@coroutineScope null
                }
            }
            ready.await().getOrNull()
        }
    }

    private fun online(): Boolean = runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork != null }.getOrDefault(true)

    private fun roman(): UrduRoman = urdu ?: context.assets.open("speech/urdu.txt").use { UrduRoman(it.reader()) }.also { urdu = it }

    companion object {
        const val WRITING = "Writing your captions"
        private const val STUCK_SECONDS = 45
        /** What a phone sold with 3 GB says it has. */
        private const val LEAST_MEMORY = 2_500_000_000L

        /** Whether this phone has the memory for the accurate engine. */
        fun hasRoom(context: Context): Boolean =
            ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }.totalMem >= LEAST_MEMORY

        private fun twoScripts(code: String) = code == "ur" || code == "hi"

        /**
         * With the music gone it is quite silent where nobody sings, and there the caption engine makes words up. What has
         * no sound under it goes.
         */
        internal fun heard(words: List<Word>, pcm: FloatArray): List<Word> {
            val rate = AudioDecoder.SAMPLE_RATE
            val slot = rate / 20
            val loud = FloatArray(pcm.size / slot + 1)
            for (i in pcm.indices) loud[i / slot] += pcm[i] * pcm[i]
            return words.filter { w ->
                val from = ((w.startMs - 150) * rate / 1000 / slot).toInt().coerceIn(0, loud.lastIndex)
                val to = ((w.endMs + 150) * rate / 1000 / slot).toInt().coerceIn(from, loud.lastIndex)
                var most = 0f
                for (s in max(0, from)..min(to, loud.lastIndex)) most = max(most, loud[s] / slot)
                most > SILENT
            }
        }

        /** About -44 dB. */
        private const val SILENT = 4e-5f
    }
}
