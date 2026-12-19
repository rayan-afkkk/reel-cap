package com.reelcap.app.smart

import android.content.Context
import androidx.work.WorkManager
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
    /** The answer is in the project (the editor applies it, so it lands on the latest edit). */
    val applied: Boolean = false,
)

/**
 * The editor chat for every project, kept in the project's folder so it survives the app closing.
 * Requests are answered one at a time by [SmartChatWorker], which keeps running when the person
 * leaves the editor or the app.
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

    /** Queues [text] and starts answering it in the background. */
    suspend fun send(projectId: String, text: String) {
        val clean = text.trim().take(400)
        if (clean.isEmpty()) return
        update(projectId) { it + ChatRequest(UUID.randomUUID().toString().take(12), clean, System.currentTimeMillis()) }
        SmartChatWorker.enqueue(context, projectId)
    }

    /** Stops whatever is running or waiting for this project. */
    suspend fun stop(projectId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(SmartChatWorker.workName(projectId))
        update(projectId) { list ->
            list.map { if (it.state == ChatState.WAITING || it.state == ChatState.RUNNING) it.copy(state = ChatState.STOPPED, reply = "Stopped.") else it }
        }
    }

    /** Clears the chat (edits already made stay). */
    suspend fun clear(projectId: String) {
        stop(projectId)
        update(projectId) { emptyList() }
    }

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
