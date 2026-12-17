package com.reelcap.app.smart

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.Word
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

class SmartEditException(message: String) : Exception(message)

/**
 * Runs Smart edit on the phone: loads the pack, reads the transcript, writes a plan.
 * The model is loaded for each run and freed afterwards so it never sits in memory.
 */
@Singleton
class SmartEditEngine @Inject constructor(private val pack: SmartPackManager) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    // Half the cores is roughly the fast cores on phones; the slow ones only hold the others back.
    private val threads: Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    /**
     * Plans pop-ups for [words]. [taken] graphics stay and are kept clear of.
     * [language] names the language to write in (see [SmartPlanner.languageName]).
     * [onProgress] goes 0..1: reading takes the first 40%, writing the rest.
     */
    suspend fun plan(words: List<Word>, taken: List<Graphic>, language: String?, onProgress: (Float) -> Unit): SmartPlanner.Plan = withContext(dispatcher) {
        if (!pack.isReady) throw SmartEditException("Smart edit isn't downloaded yet.")
        val lines = SmartPlanner.lines(words)
        if (lines.size < 2) throw SmartEditException("There isn't enough speech in this video for Smart edit.")
        // Lines that already show a number graphic, so the plan leaves them free.
        val busy = lines.filter { l -> taken.any { it.atMs in l.startMs..l.endMs } }.map { it.index }.toSet()
        val prompt = SmartPlanner.prompt(lines, busy, skipThinking = true, language = language)
        val promptTokens = (prompt.length / 3.2f).toInt().coerceAtLeast(1) // rough guess, only for progress

        val h = LlamaLib.nativeLoad(pack.file.absolutePath, 4096, threads)
        if (h == 0L) {
            if (!SmartPackManager.looksValid(pack.file)) {
                // A damaged file: remove it so the next try downloads a fresh copy.
                pack.delete()
                throw SmartEditException("Smart edit couldn't start. Tap Smart edit again to set it up again.")
            }
            // A complete file that won't load means the phone is short on memory.
            throw SmartEditException("Your phone ran out of memory for Smart edit. Close other apps and try again.")
        }
        try {
            val reply = suspendCancellableCoroutine<ByteArray?> { cont ->
                cont.invokeOnCancellation { LlamaLib.nativeAbort(h) }
                val out = LlamaLib.nativeGenerate(h, prompt, SmartPlanner.GRAMMAR, MAX_TOKENS) { n ->
                    val p = if (n < 0) 0.4f * (-n).toFloat() / promptTokens else 0.4f + 0.6f * n / EXPECTED_TOKENS
                    onProgress(p.coerceIn(0f, 0.98f))
                    cont.isActive
                }
                if (cont.isActive) cont.resume(out)
            } ?: throw SmartEditException("Smart edit couldn't finish. Try again.")
            onProgress(1f)
            val text = String(reply, Charsets.UTF_8)
            if (com.reelcap.app.BuildConfig.TEST_TOOLS) android.util.Log.i("EdioSmart", "plan:\n$text")
            SmartPlanner.parse(text, lines, taken)
        } finally {
            LlamaLib.nativeFree(h)
        }
    }

    private companion object {
        const val MAX_TOKENS = 420
        /** A typical plan is about this long; used only to pace the progress bar. */
        const val EXPECTED_TOKENS = 220
    }
}
