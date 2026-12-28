package com.reelcap.app.whisper

import com.reelcap.app.data.Language
import com.reelcap.app.data.Word
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

open class TranscriptionException(message: String) : Exception(message)

/** The caption engine file at [file] would not load: it is damaged, or the phone is short on memory. */
class ModelLoadException(val file: java.io.File) : TranscriptionException("Captions couldn't start. Tap Try again.")

/** The language heard in a video. [maybe] is the runner-up, given only when [code] was no more than a guess. */
data class Spoken(val code: String, val maybe: String? = null)

/**
 * Runs whisper.cpp on its own single thread. One model stays loaded between runs.
 * Cancelling the calling coroutine aborts the native computation promptly.
 */
@Singleton
class WhisperEngine @Inject constructor() {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "whisper").apply { priority = Thread.MAX_PRIORITY } }
    @Volatile private var handle = 0L
    private var loadedPath: String? = null

    private val threads: Int = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 8)

    /** The job on the whisper thread right now, so cancelling one that is still waiting can't stop another. */
    private val running = java.util.concurrent.atomic.AtomicReference<Any?>(null)

    private suspend fun <T> onWhisperThread(block: () -> T): T = suspendCancellableCoroutine { cont ->
        val token = Any()
        val future = executor.submit(Runnable {
            if (!cont.isActive) return@Runnable
            running.set(token)
            try {
                val result = block()
                if (cont.isActive) cont.resume(result)
            } catch (t: Throwable) {
                if (cont.isActive) cont.resumeWithException(t)
            } finally {
                running.compareAndSet(token, null)
            }
        })
        cont.invokeOnCancellation {
            val h = handle
            if (h != 0L && running.get() === token) WhisperLib.nativeAbort(h)
            future.cancel(false)
        }
    }

    private fun ensureLoaded(model: File) {
        if (handle != 0L && loadedPath == model.absolutePath) return
        if (handle != 0L) WhisperLib.nativeFree(handle)
        handle = WhisperLib.nativeInit(model.absolutePath)
        loadedPath = if (handle != 0L) model.absolutePath else null
        if (handle == 0L) throw ModelLoadException(model)
    }

    /** Releases the loaded model (e.g. on low memory). */
    fun release() {
        executor.execute {
            if (handle != 0L) WhisperLib.nativeFree(handle)
            handle = 0L
            loadedPath = null
        }
    }

    /** The language spoken in [pcm], found by [model]. */
    suspend fun languageOf(pcm: FloatArray, model: File): Spoken = onWhisperThread {
        ensureLoaded(model)
        val scores = WhisperLib.nativeLanguages(handle, pcm, LanguageEar.spots(pcm), threads) ?: return@onWhisperThread Spoken("en")
        val codes = { i: Int -> WhisperLib.nativeLanguageCode(i) }
        val code = LanguageEar.choose(scores, codes) ?: return@onWhisperThread Spoken("en")
        val known = Language.entries.filter { it != Language.AUTO }.map { it.code }.toSet()
        Spoken(code, if (LanguageEar.share(scores, codes, code) < SURE) LanguageEar.next(scores, codes, code, known) else null)
    }

    /**
     * The words of [pcm] with their times, in the letters [language] is written in. [careful] weighs several versions of
     * each sentence, which takes about twice as long. In a [sung] voice the engine is less sure that it is a voice at all:
     * it is told to write more of it down.
     */
    suspend fun transcribe(
        pcm: FloatArray,
        model: File,
        language: String,
        careful: Boolean = false,
        sung: Boolean = false,
        onProgress: (Float) -> Unit,
    ): List<Word> = onWhisperThread {
        ensureLoaded(model)
        val prompt = when (language) {
            "en" -> "Hey, so here's the thing. It's simple, right? Let's go!"
            // Without an example of its letters the engine drifts into other alphabets half-way.
            "hi" -> "नमस्ते दोस्तों, कैसे हैं आप? आज मैं आपको एक अच्छी बात बताता हूँ।"
            else -> null
        }
        val rc = WhisperLib.nativeTranscribe(handle, pcm, language, threads, prompt, if (careful) 3 else 1, sung) { p -> onProgress(p / 100f) }
        if (rc == -2) throw kotlinx.coroutines.CancellationException("Transcription cancelled")
        if (rc != 0) throw TranscriptionException("Transcription failed ($rc). Please try again.")

        val words = mutableListOf<Word>()
        var open = ""
        val n = WhisperLib.nativeSegmentCount(handle)
        for (i in 0 until n) {
            val text = String(WhisperLib.nativeSegmentText(handle, i), Charsets.UTF_8).trim()
            if (text.isEmpty() || isNonSpeech(text)) continue
            val t0 = WhisperLib.nativeSegmentT0(handle, i)
            val t1 = WhisperLib.nativeSegmentT1(handle, i).coerceAtLeast(t0 + 40)
            val prob = WhisperLib.nativeSegmentProb(handle, i)
            // Punctuation-only segments belong to the previous word.
            if (text.none { it.isLetterOrDigit() }) {
                if (text.first() in OPENING) open = text
                else if (words.isNotEmpty()) {
                    val last = words.removeAt(words.lastIndex)
                    words += last.copy(text = last.text + text, endMs = maxOf(last.endMs, t1))
                }
                continue
            }
            words += Word(text = open + text, startMs = t0, endMs = t1, prob = prob)
            open = ""
        }
        onProgress(1f)
        fixOverlaps(withoutSigns(words))
    }

    private fun isNonSpeech(text: String): Boolean {
        val t = text.trim()
        return (t.startsWith("[") && t.endsWith("]")) || (t.startsWith("(") && t.endsWith(")")) ||
            t.all { it == '♪' || it == '*' || it.isWhitespace() }
    }

    private fun fixOverlaps(words: List<Word>): List<Word> = words.mapIndexed { i, w ->
        val next = words.getOrNull(i + 1)
        if (next != null && w.endMs > next.startMs) w.copy(endMs = maxOf(w.startMs + 40, next.startMs)) else w
    }

    companion object {
        /** Below this share of the vote the language is a guess. */
        private const val SURE = 0.5f
        private const val OPENING = "([{"
        private const val CLOSING = ")]}"
        private const val LONGEST_SIGN = 8

        /**
         * Without what the engine writes about the sound instead of what is said, like "(speaks in foreign language)" or
         * "[music playing]", which comes one word at a time. A bracket that never closes is left alone.
         */
        internal fun withoutSigns(words: List<Word>): List<Word> {
            val out = ArrayList<Word>(words.size)
            var i = 0
            while (i < words.size) {
                val kind = OPENING.indexOf(words[i].text.first())
                val end = if (kind < 0) -1 else (i until minOf(words.size, i + LONGEST_SIGN)).firstOrNull { j ->
                    words[j].text.trimEnd('.', ',', '!', '?', '…', '۔').endsWith(CLOSING[kind])
                } ?: -1
                if (end < 0) out += words[i++] else i = end + 1
            }
            return out
        }
    }
}
