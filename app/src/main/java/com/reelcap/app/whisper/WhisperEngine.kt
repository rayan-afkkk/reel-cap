package com.reelcap.app.whisper

import com.reelcap.app.caption.Transliterator
import com.reelcap.app.data.Language
import com.reelcap.app.data.ScriptMode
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

data class Transcript(val words: List<Word>, val language: String)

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

    suspend fun transcribe(
        pcm: FloatArray,
        model: File,
        language: Language,
        script: ScriptMode,
        onProgress: (Float) -> Unit,
    ): Transcript = onWhisperThread {
        ensureLoaded(model)
        val detected = if (language == Language.AUTO) {
            WhisperLib.nativeDetectLanguage(handle, pcm, threads) ?: "en"
        } else language.code

        // Roman captions for Urdu/Hindi: decode as Hindi (explicit vowels) and transliterate.
        val decodeLang = when {
            detected == "ur" && script == ScriptMode.ROMAN -> "hi"
            else -> detected
        }
        val prompt = when (decodeLang) {
            "en" -> "Hey, so here's the thing. It's simple, right? Let's go!"
            else -> null
        }
        val rc = WhisperLib.nativeTranscribe(handle, pcm, decodeLang, threads, prompt) { p -> onProgress(p / 100f) }
        if (rc == -2) throw kotlinx.coroutines.CancellationException("Transcription cancelled")
        if (rc != 0) throw TranscriptionException("Transcription failed ($rc). Please try again.")

        val romanize = script == ScriptMode.ROMAN && decodeLang == "hi"
        val words = mutableListOf<Word>()
        val n = WhisperLib.nativeSegmentCount(handle)
        for (i in 0 until n) {
            var text = String(WhisperLib.nativeSegmentText(handle, i), Charsets.UTF_8).trim()
            if (text.isEmpty() || isNonSpeech(text)) continue
            if (romanize) text = Transliterator.romanize(text)
            val t0 = WhisperLib.nativeSegmentT0(handle, i)
            val t1 = WhisperLib.nativeSegmentT1(handle, i).coerceAtLeast(t0 + 40)
            val prob = WhisperLib.nativeSegmentProb(handle, i)
            // Punctuation-only segments belong to the previous word.
            if (text.none { it.isLetterOrDigit() }) {
                if (words.isNotEmpty()) {
                    val last = words.removeAt(words.lastIndex)
                    words += last.copy(text = last.text + text, endMs = maxOf(last.endMs, t1))
                }
                continue
            }
            words += Word(text = text, startMs = t0, endMs = t1, prob = prob)
        }
        onProgress(1f)
        Transcript(fixOverlaps(words), detected)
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
}
