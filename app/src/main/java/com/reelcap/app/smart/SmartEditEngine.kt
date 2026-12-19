package com.reelcap.app.smart

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.Word
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

class SmartEditException(message: String) : Exception(message)

/**
 * Runs Smart edit on the phone: loads the pack, reads the transcript, writes a plan.
 * For Smart edit the model is loaded for each run and freed afterwards. The chat keeps it loaded
 * with the video already read (and saves that reading), so each message only reads itself; it is
 * freed after a few idle minutes.
 */
@Singleton
class SmartEditEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pack: SmartPackManager,
) {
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
        closeChat() // one copy of the model in memory at a time
        val lines = SmartPlanner.lines(words)
        if (lines.size < 2) throw SmartEditException("There isn't enough speech in this video for Smart edit.")
        // Lines that already show a number graphic, so the plan leaves them free.
        val busy = lines.filter { l -> taken.any { it.atMs in l.startMs..l.endMs } }.map { it.index }.toSet()
        val prompt = SmartPlanner.prompt(lines, busy, skipThinking = true, language = language)
        val text = generate(prompt, SmartPlanner.GRAMMAR, MAX_TOKENS, EXPECTED_TOKENS, onProgress)
        if (com.reelcap.app.BuildConfig.TEST_TOOLS) android.util.Log.i("EdioSmart", "plan:\n$text")
        SmartPlanner.parse(text, lines, taken)
    }

    // ---------------------------------------------------------------- chat

    /** The model kept loaded for one video's chat: [keep] tokens of memory hold the video and its brief. */
    private class Session(val handle: Long, val key: String, val keep: Int, val brief: String)

    private var session: Session? = null
    private var idle: Job? = null
    private val idleScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val memoryDir get() = File(context.cacheDir, "smart").apply { mkdirs() }
    private val memoryFile get() = File(memoryDir, "chat-memory.bin")
    private val memoryInfo get() = File(memoryDir, "chat-memory.json")

    /** Identifies one reading of one video: the prompt that holds it and the model that read it. */
    fun memoryKey(memoryPrompt: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-1")
        md.update(memoryPrompt.toByteArray(Charsets.UTF_8))
        md.update(pack.file.length().toString().toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Reads the video for the chat, once: [memoryPrompt] from [ChatPlanner.memoryPrompt]. Returns the
     * model's brief. Quick when this video was read before (kept in memory or saved on the phone).
     */
    suspend fun chatMemory(memoryPrompt: String, onProgress: (Float) -> Unit): String = withContext(dispatcher) {
        session(memoryPrompt, onProgress).brief
    }

    /** Answers one chat request ([turn] from [ChatPlanner.turnPrompt]) on top of the video's memory. */
    suspend fun chatAnswer(memoryPrompt: String, turn: String, onProgress: (Float) -> Unit): String = withContext(dispatcher) {
        // Reading the video (only when needed) is the first 70%, the answer the rest.
        var reading = false
        val s = session(memoryPrompt) { p -> reading = true; onProgress(0.7f * p) }
        val base = if (reading) 0.7f else 0f
        val turnTokens = (turn.length / 3.2f).toInt().coerceAtLeast(1)
        val reply = run(s.handle) { listener ->
            LlamaLib.nativeContinue(s.handle, s.keep, turn, ChatPlanner.GRAMMAR, CHAT_MAX_TOKENS) { n ->
                val p = if (n < 0) 0.25f * (-n).toFloat() / turnTokens else 0.25f + 0.75f * n / CHAT_EXPECTED_TOKENS
                onProgress(base + (1f - base) * p.coerceIn(0f, 0.98f))
                listener()
            }
        }
        onProgress(1f)
        releaseLater()
        String(reply, Charsets.UTF_8).also { if (com.reelcap.app.BuildConfig.TEST_TOOLS) android.util.Log.i("EdioSmart", "chat:\n$it") }
    }

    /** Frees the chat's model now (it reloads, from the saved reading, on the next message). */
    suspend fun releaseChat() = withContext(dispatcher) { closeChat() }

    private fun closeChat() {
        idle?.cancel(); idle = null
        session?.let { LlamaLib.nativeFree(it.handle) }
        session = null
    }

    private fun releaseLater() {
        idle?.cancel()
        idle = idleScope.launch { delay(IDLE_MS); closeChat() }
    }

    /** The session for [memoryPrompt]: the one loaded, the saved reading, or a fresh read of the video. */
    private suspend fun session(memoryPrompt: String, onProgress: (Float) -> Unit): Session {
        if (!pack.isReady) throw SmartEditException("Smart edit isn't downloaded yet.")
        idle?.cancel()
        val key = memoryKey(memoryPrompt)
        session?.let { if (it.key == key) return it }
        closeChat()
        val h = load(CHAT_CONTEXT, compact = true)
        try {
            // Read before, on this phone: restore it instead of reading again.
            val info = runCatching { JSONObject(memoryInfo.readText()) }.getOrNull()
            if (info != null && info.optString("key") == key && memoryFile.exists()) {
                val n = LlamaLib.nativeRestore(h, memoryFile.absolutePath)
                if (n > 0 && n == info.optInt("tokens")) {
                    android.util.Log.i("EdioSmart", "chat memory restored: $n tokens")
                    return Session(h, key, n, info.optString("brief")).also { session = it }
                }
            }
            val t0 = android.os.SystemClock.elapsedRealtime()
            val promptTokens = (memoryPrompt.length / 3.2f).toInt().coerceAtLeast(1)
            val out = run(h) { listener ->
                LlamaLib.nativeContinue(h, 0, memoryPrompt, ChatPlanner.BRIEF_GRAMMAR, BRIEF_MAX_TOKENS) { n ->
                    val p = if (n < 0) 0.85f * (-n).toFloat() / promptTokens else 0.85f + 0.15f * n / BRIEF_EXPECTED_TOKENS
                    onProgress(p.coerceIn(0f, 0.99f))
                    listener()
                }
            }
            val brief = ChatPlanner.brief(String(out, Charsets.UTF_8))
            val n = LlamaLib.nativeTokens(h)
            android.util.Log.i("EdioSmart", "chat memory read: $n tokens in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            // Saved so a later message (or the next time the app opens) skips the reading.
            runCatching {
                memoryInfo.delete()
                val tmp = File(memoryDir, "chat-memory.tmp")
                if (LlamaLib.nativeSave(h, tmp.absolutePath, n) && (tmp.renameTo(memoryFile) || (memoryFile.delete() && tmp.renameTo(memoryFile)))) {
                    memoryInfo.writeText(JSONObject().put("key", key).put("tokens", n).put("brief", brief).toString())
                } else tmp.delete()
            }
            onProgress(1f)
            return Session(h, key, n, brief).also { session = it }
        } catch (e: Throwable) {
            if (session?.handle != h) LlamaLib.nativeFree(h)
            throw e
        }
    }

    /** Runs one native call that can be stopped: [call] gets a check that says whether to keep going. */
    private suspend fun run(h: Long, call: (keepGoing: () -> Boolean) -> ByteArray?): ByteArray =
        suspendCancellableCoroutine<ByteArray?> { cont ->
            cont.invokeOnCancellation { LlamaLib.nativeAbort(h) }
            val out = call { cont.isActive }
            if (cont.isActive) cont.resume(out)
        } ?: throw SmartEditException("Smart edit couldn't finish. Try again.")

    /** Loads the pack, or explains why it couldn't. */
    private fun load(contextSize: Int, compact: Boolean): Long {
        val h = LlamaLib.nativeLoad(pack.file.absolutePath, contextSize, threads, compact)
        if (h != 0L) return h
        if (!SmartPackManager.looksValid(pack.file)) {
            // A damaged file: remove it so the next try downloads a fresh copy.
            pack.delete()
            throw SmartEditException("Smart edit couldn't start. Tap Smart edit again to set it up again.")
        }
        // A complete file that won't load means the phone is short on memory.
        throw SmartEditException("Your phone ran out of memory for Smart edit. Close other apps and try again.")
    }

    /** Loads the pack, writes one reply under [grammar] and frees the model again. */
    private suspend fun generate(prompt: String, grammar: String, maxTokens: Int, expected: Int, onProgress: (Float) -> Unit): String {
        val promptTokens = (prompt.length / 3.2f).toInt().coerceAtLeast(1) // rough guess, only for progress
        val h = load(CONTEXT, compact = false)
        try {
            val reply = run(h) { listener ->
                LlamaLib.nativeGenerate(h, prompt, grammar, maxTokens) { n ->
                    val p = if (n < 0) 0.4f * (-n).toFloat() / promptTokens else 0.4f + 0.6f * n / expected
                    onProgress(p.coerceIn(0f, 0.98f))
                    listener()
                }
            }
            onProgress(1f)
            return String(reply, Charsets.UTF_8)
        } finally {
            LlamaLib.nativeFree(h)
        }
    }

    private companion object {
        const val CONTEXT = 4096
        const val MAX_TOKENS = 420
        /** Room for the video's memory, a few turns of chat and the answer. */
        const val CHAT_CONTEXT = 6144
        const val CHAT_MAX_TOKENS = 320
        const val CHAT_EXPECTED_TOKENS = 90
        const val BRIEF_MAX_TOKENS = 120
        const val BRIEF_EXPECTED_TOKENS = 50
        /** The chat's model is freed after this long without a message. */
        const val IDLE_MS = 4 * 60_000L
        /** A typical plan is about this long; used only to pace the progress bar. */
        const val EXPECTED_TOKENS = 220
    }
}
