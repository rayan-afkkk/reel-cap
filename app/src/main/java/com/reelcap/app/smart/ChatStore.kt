package com.reelcap.app.smart

import android.content.Context
import com.reelcap.app.data.ProjectRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
enum class ChatState { WAITING, RUNNING, DONE, FAILED, STOPPED }

/** One thing the person asked for in the editor chat, and what came of it. */
@Serializable
data class ChatRequest(
    val id: String,
    val text: String,
    val at: Long,
    val state: ChatState = ChatState.WAITING,
    /** The model's raw answer, once done; applied with [ChatPlanner.apply]. */
    val answer: String = "",
    /** What Edio says back, or why it couldn't. */
    val reply: String = "",
    /** Short names of what changed, shown under the reply. */
    val changes: List<String> = emptyList(),
    /** The answer is in the project (applied by the editor if it's open, otherwise straight to the saved project). */
    val applied: Boolean = false,
    /** How long the answer took, shown under it. */
    val tookMs: Long = 0,
    /** A short summary of what the model thought through, shown folded above the reply. */
    val thought: String = "",
    /** Counted against the AI plan's limit; given back if no answer comes. */
    val counted: Boolean = false,
    /** Pictures the person sent with it, by their number in the project. */
    val pictures: List<Int> = emptyList(),
    /** Edits that wait for a picture from the person (see [ChatPlanner.Outcome.needs]); empty again once it came. */
    val needs: List<String> = emptyList(),
)

/** What the chat knows about a project's video: the brief from reading it, or how far the reading is. */
@Serializable
data class ChatMemory(
    /** Which reading of the video the brief belongs to (changes when the captions change). */
    val key: String = "",
    val brief: String = "",
    /** 0..1 while the video is being read; null otherwise. */
    @kotlinx.serialization.Transient val reading: Float? = null,
)

/**
 * How many editors have each project open. Counted, because opening a project again can overlap with its
 * earlier editor still closing: that one leaving must not make the project look closed.
 */
internal class OpenEditors {
    private val count = HashMap<String, Int>()
    fun open(id: String) { count[id] = (count[id] ?: 0) + 1 }
    fun close(id: String) { val left = (count[id] ?: 0) - 1; if (left > 0) count[id] = left else count.remove(id) }
    fun isOpen(id: String) = id in count
}

/**
 * The editor chat for every project, kept in the project's folder so it survives the app closing.
 * Requests are answered one at a time by [ChatRunner], which keeps going when the person leaves
 * the editor.
 */
@Singleton
class ChatStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val flows = ConcurrentHashMap<String, MutableStateFlow<List<ChatRequest>>>()
    private val mutex = Mutex()

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** Request id to how far its answer is (0..1), while it runs. */
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val visible = MutableStateFlow<Set<String>>(emptySet())

    private val memories = ConcurrentHashMap<String, MutableStateFlow<ChatMemory>>()
    private fun memoryFile(projectId: String) = File(repo.dir(projectId), "chat-memory.json")
    private fun memoryFlow(projectId: String) = memories.getOrPut(projectId) {
        MutableStateFlow(runCatching { json.decodeFromString(ChatMemory.serializer(), memoryFile(projectId).readText()) }.getOrDefault(ChatMemory()))
    }

    /** What the chat knows about this project's video. */
    fun memory(projectId: String): StateFlow<ChatMemory> = memoryFlow(projectId).asStateFlow()

    fun setReading(projectId: String, progress: Float?) {
        val f = memoryFlow(projectId)
        f.value = f.value.copy(reading = progress)
    }

    suspend fun setMemory(projectId: String, key: String, brief: String) {
        val m = ChatMemory(key, brief)
        memoryFlow(projectId).value = m
        withContext(Dispatchers.IO) { runCatching { if (repo.dir(projectId).exists()) memoryFile(projectId).writeText(json.encodeToString(ChatMemory.serializer(), m)) } }
    }

    // Projects open in the editor. The editor applies chat answers itself while it's open; otherwise
    // the runner writes them into the saved project. The lock keeps the two from crossing.
    private val editorLock = Mutex()
    private val editors = OpenEditors()

    /** The editor opened [projectId]; call before it loads the project. */
    suspend fun attach(projectId: String) = editorLock.withLock { editors.open(projectId) }

    /** The editor closed [projectId]; call after its last save. */
    suspend fun detach(projectId: String) = editorLock.withLock { editors.close(projectId) }

    /** Runs [block] if no editor has [projectId] open, keeping editors from opening it meanwhile. */
    suspend fun <T> whileClosed(projectId: String, block: suspend () -> T): T? =
        editorLock.withLock { if (editors.isOpen(projectId)) null else block() }

    private fun file(projectId: String) = File(repo.dir(projectId), "chat.json")

    private fun flow(projectId: String) = flows.getOrPut(projectId) {
        MutableStateFlow(runCatching { json.decodeFromString(LIST, file(projectId).readText()) }.getOrDefault(emptyList()))
    }

    fun requests(projectId: String): StateFlow<List<ChatRequest>> = flow(projectId).asStateFlow()

    suspend fun update(projectId: String, transform: (List<ChatRequest>) -> List<ChatRequest>) = mutex.withLock {
        val f = flow(projectId)
        val next = transform(f.value).takeLast(MAX_KEPT)
        if (next == f.value) return@withLock
        f.value = next
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = repo.dir(projectId)
                if (!dir.exists()) return@runCatching
                val tmp = File(dir, "chat.json.tmp")
                tmp.writeText(json.encodeToString(LIST, next))
                if (!tmp.renameTo(file(projectId))) { file(projectId).delete(); tmp.renameTo(file(projectId)) }
            }
        }
    }

    suspend fun updateOne(projectId: String, requestId: String, transform: (ChatRequest) -> ChatRequest) =
        update(projectId) { list -> list.map { if (it.id == requestId) transform(it) else it } }

    /** Queues [text]; [ChatRunner.kick] then answers it. */
    suspend fun send(projectId: String, text: String, counted: Boolean, pictures: List<Int> = emptyList()) {
        val clean = text.trim().take(400)
        if (clean.isEmpty()) return
        update(projectId) { it + ChatRequest(UUID.randomUUID().toString().take(12), clean, System.currentTimeMillis(), counted = counted, pictures = pictures) }
    }

    /**
     * The picture [requestId] asked for is here, as number [picture]. What waited for it is put in the chat as an answer
     * that is ready to be applied: the model isn't asked again.
     */
    suspend fun givePicture(projectId: String, requestId: String, picture: Int, reply: (List<String>) -> String) = update(projectId) { list ->
        val r = list.firstOrNull { it.id == requestId && it.needs.isNotEmpty() } ?: return@update list
        list.map { if (it.id == requestId) it.copy(needs = emptyList()) else it } + ChatRequest(
            UUID.randomUUID().toString().take(12), "", System.currentTimeMillis(), ChatState.DONE,
            answer = ChatPlanner.answered(r.needs, picture), reply = reply(r.needs), pictures = listOf(picture),
        )
    }

    /** Clears the chat (edits already made stay; the video stays read). Stop the runner first. */
    suspend fun clear(projectId: String) = update(projectId) { emptyList() }

    fun setProgress(requestId: String, value: Float?) {
        _progress.value = if (value == null) _progress.value - requestId else _progress.value + (requestId to value)
    }

    /** The editor for [projectId] is on screen, so a finished answer needs no notification. */
    fun setVisible(projectId: String, on: Boolean) {
        visible.value = if (on) visible.value + projectId else visible.value - projectId
    }

    fun isVisible(projectId: String): Boolean = projectId in visible.value

    private companion object {
        const val MAX_KEPT = 60
        val LIST = kotlinx.serialization.builtins.ListSerializer(ChatRequest.serializer())
    }
}
