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

/**
 * AI use this month: how many prompts each video has used, and how many scenes were drawn for it, on
 * this phone. [shared] is what the subscription has used on all its phones, as the endpoint last told;
 * the totals are whichever is higher, so a second phone carries on where the first one stopped.
 */
@Serializable
data class AiUsage(
    val month: String = "",
    val videos: Map<String, Int> = emptyMap(),
    val drawn: Map<String, Int> = emptyMap(),
    val shared: Shared? = null,
) {
    @Serializable
    data class Shared(val month: String = "", val requests: Int = 0, val scenes: Int = 0, val videos: Int = 0)

    /** This month's usage: a new month starts empty. */
    fun on(month: String): AiUsage {
        val s = shared?.takeIf { it.month == month }
        return if (this.month == month) copy(shared = s) else AiUsage(month, shared = s)
    }

    fun videosUsed(): Int = maxOf(videos.count { it.value > 0 }, shared?.videos ?: 0)
    fun promptsUsed(projectId: String): Int = videos[projectId] ?: 0

    fun requestsUsed(): Int = maxOf(videos.values.sum(), shared?.requests ?: 0)
    fun scenesUsed(): Int = maxOf(drawn.values.sum(), shared?.scenes ?: 0)

    /** [n] more scenes drawn for [projectId], or given back when it is negative. */
    fun draw(projectId: String, n: Int): AiUsage {
        val now = ((drawn[projectId] ?: 0) + n).coerceAtLeast(0)
        return copy(drawn = if (now == 0) drawn - projectId else drawn + (projectId to now))
    }

    /** Can [projectId] take one more prompt under these limits? */
    fun check(projectId: String, videoLimit: Int, promptLimit: Int): AiQuota.Check {
        val used = promptsUsed(projectId)
        val videosLeft = (videoLimit - videosUsed()).coerceAtLeast(0)
        val left = videoLimit * promptLimit - requestsUsed()
        return when {
            left <= 0 -> AiQuota.Check(false, videosLeft, 0, "You've used all ${videoLimit * promptLimit} AI requests this month. They come back on the 1st.")
            used >= promptLimit -> AiQuota.Check(false, videosLeft, 0, "You've used all $promptLimit requests on this video this month.")
            used == 0 && videosLeft == 0 -> AiQuota.Check(false, 0, 0, "You've edited $videoLimit videos this month. It resets on the 1st.")
            else -> AiQuota.Check(true, videosLeft, minOf(promptLimit - used, left), null)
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
 * prompts on each. A prompt counts when sent and is given back if no answer came. Scenes Spark draws
 * come out of one pool of [LiveConfig.Ai.scenesPerMonth], spent on any video the person likes.
 */
@Singleton
class AiQuota @Inject constructor(@ApplicationContext context: Context) {
    data class Check(val allowed: Boolean, val videosLeft: Int, val promptsLeft: Int, val why: String?)

    private val file = File(context.filesDir, "ai-usage.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _usage = MutableStateFlow(load())
    val usage: StateFlow<AiUsage> = _usage.asStateFlow()

    private fun month(): String = LocalDate.now().toString().take(7)

    /** This month's use, empty when nothing was used since the month began. */
    fun thisMonth(u: AiUsage = _usage.value): AiUsage = u.on(month())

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

    fun scenesLeft(u: AiUsage = _usage.value): Int = (Live.current.ai.scenes - thisMonth(u).scenesUsed()).coerceAtLeast(0)

    /** Takes up to [n] drawn scenes for [projectId] and returns how many it got. */
    @Synchronized
    fun takeScenes(projectId: String, n: Int): Int {
        val got = n.coerceAtMost(scenesLeft())
        if (got > 0) save(thisMonth().draw(projectId, got))
        return got.coerceAtLeast(0)
    }

    @Synchronized
    fun giveBackScenes(projectId: String, n: Int) { if (n > 0) save(thisMonth().draw(projectId, -n)) }

    /** What the subscription has used on all its phones, from the endpoint. */
    @Synchronized
    fun share(s: AiUsage.Shared) {
        val now = _usage.value
        if (now.shared != s) save(now.copy(shared = s))
    }

    private fun save(u: AiUsage) {
        _usage.value = u
        runCatching {
            val tmp = File(file.parentFile, "ai-usage.json.tmp")
            tmp.writeText(json.encodeToString(AiUsage.serializer(), u))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
