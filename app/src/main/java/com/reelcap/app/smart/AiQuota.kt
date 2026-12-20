package com.reelcap.app.smart

import android.content.Context
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Chat use this month: how many prompts each video has used. */
@Serializable
data class AiUsage(val month: String = "", val videos: Map<String, Int> = emptyMap()) {
    /** This month's usage: a new month starts empty. */
    fun on(month: String): AiUsage = if (this.month == month) this else AiUsage(month)

    fun videosUsed(): Int = videos.count { it.value > 0 }
    fun promptsUsed(projectId: String): Int = videos[projectId] ?: 0

    /** Can [projectId] take one more prompt under these limits? */
    fun check(projectId: String, videoLimit: Int, promptLimit: Int): AiQuota.Check {
        val used = promptsUsed(projectId)
        val videosLeft = (videoLimit - videosUsed()).coerceAtLeast(0)
        return when {
            used >= promptLimit -> AiQuota.Check(false, videosLeft, 0, "You've used all $promptLimit requests on this video this month.")
            used == 0 && videosLeft == 0 -> AiQuota.Check(false, 0, 0, "You've edited $videoLimit videos this month. It resets on the 1st.")
            else -> AiQuota.Check(true, videosLeft, promptLimit - used, null)
        }
    }

    fun take(projectId: String): AiUsage = copy(videos = videos + (projectId to promptsUsed(projectId) + 1))

    fun giveBack(projectId: String): AiUsage {
        val n = promptsUsed(projectId) - 1
        return copy(videos = if (n <= 0) videos - projectId else videos + (projectId to n))
    }
}

/**
 * The AI plan's limits: [LiveConfig.Ai.videosPerMonth] videos a month, [LiveConfig.Ai.promptsPerVideo]
 * prompts on each. A prompt counts when sent and is given back if no answer came.
 */
@Singleton
class AiQuota @Inject constructor(@ApplicationContext context: Context) {
    data class Check(val allowed: Boolean, val videosLeft: Int, val promptsLeft: Int, val why: String?)

    private val file = File(context.filesDir, "ai-usage.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _usage = MutableStateFlow(load())
    val usage: StateFlow<AiUsage> = _usage.asStateFlow()

    private fun month(): String = LocalDate.now().toString().take(7)

    private fun load(): AiUsage = runCatching { json.decodeFromString(AiUsage.serializer(), file.readText()) }.getOrDefault(AiUsage())

    fun check(projectId: String): Check {
        val ai = Live.current.ai
        return _usage.value.on(month()).check(projectId, ai.videos, ai.prompts)
    }

    /** Takes one prompt for [projectId]; false if the limit is reached. */
    @Synchronized
    fun take(projectId: String): Boolean {
        if (!check(projectId).allowed) return false
        save(_usage.value.on(month()).take(projectId))
        return true
    }

    @Synchronized
    fun giveBack(projectId: String) = save(_usage.value.on(month()).giveBack(projectId))

    private fun save(u: AiUsage) {
        _usage.value = u
        runCatching {
            val tmp = File(file.parentFile, "ai-usage.json.tmp")
            tmp.writeText(json.encodeToString(AiUsage.serializer(), u))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
