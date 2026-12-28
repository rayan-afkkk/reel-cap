package com.reelcap.app.smart

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.reelcap.app.MainActivity
import com.reelcap.app.ReelCapApp
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.di.AppScope
import com.reelcap.app.notify.branded
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Answers the editor chat, one request at a time per project, in the app's own scope so it carries
 * on when the person leaves the editor. Each video is read once (a short brief), then each message
 * builds on it. With the editor closed, the edit goes straight into the saved project.
 */
@Singleton
class ChatRunner @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
    private val projects: ProjectRepository,
    private val store: ChatStore,
    private val engine: GeminiEngine,
    private val quota: AiQuota,
    private val backdrops: com.reelcap.app.render.Backdrops,
) {
    private val jobs = ConcurrentHashMap<String, Job>()

    /** Brings the month's use in line with the subscription's other phones. */
    suspend fun refreshUsage() = engine.refreshUsage()

    /** Starts answering whatever is waiting for [projectId], unless that's already happening. */
    fun kick(projectId: String) {
        synchronized(jobs) {
            if (jobs[projectId]?.isActive == true) return
            val job = scope.launch {
                while (true) {
                    val req = next(projectId) ?: break
                    answer(projectId, req)
                }
            }
            jobs[projectId] = job
            // A message sent in the moment this was finishing would otherwise wait for the next one.
            job.invokeOnCompletion { e -> if (e == null && next(projectId) != null) kick(projectId) }
        }
    }

    private fun next(projectId: String): ChatRequest? =
        store.requests(projectId).value.firstOrNull { it.state == ChatState.WAITING || it.state == ChatState.RUNNING }

    /** Stops the answer in progress and everything waiting; prompts that got no answer are given back. */
    suspend fun stop(projectId: String) {
        jobs.remove(projectId)?.cancel()
        store.update(projectId) { list ->
            list.map {
                if (it.state == ChatState.WAITING || it.state == ChatState.RUNNING) {
                    if (it.counted) quota.giveBack(projectId)
                    it.copy(state = ChatState.STOPPED, reply = "Stopped.", counted = false)
                } else it
            }
        }
    }

    /** The video's brief, read now if the captions changed since the last reading (or never read). */
    private suspend fun brief(projectId: String, lines: List<SmartPlanner.Line>): String {
        val transcript = ChatPlanner.transcript(lines)
        val key = transcript.hashCode().toString(16) + ":" + transcript.length
        val known = store.memory(projectId).value
        if (known.key == key && known.brief.isNotEmpty()) return known.brief
        store.setReading(projectId, 0.5f)
        try {
            val brief = ChatPlanner.brief(engine.generate(ChatPlanner.memory(lines), maxTokens = 200, thinking = "low"))
            store.setMemory(projectId, key, brief)
            return brief
        } finally {
            store.setReading(projectId, null)
        }
    }

    /** [answer] with every new screen it asks for drawn. When that was all it did and none could be, it fails. */
    private suspend fun draw(projectId: String, req: ChatRequest, answer: String, project: com.reelcap.app.data.Project, lines: List<SmartPlanner.Line>): String {
        val wanted = ChatPlanner.drawings(answer, project, lines)
        if (wanted.isEmpty()) return answer
        val limit = Live.current.ai.scenes
        val spent = "You've used all $limit drawn scenes this month. They come back on the 1st."
        val got = if (Live.current.flags.drawnScenes) quota.takeScenes(projectId, wanted.size) else 0
        store.setProgress(req.id, DRAWING)
        var drawn = 0
        val arts = try {
            coroutineScope {
                wanted.mapIndexed { i, d ->
                    async {
                        if (i >= got) return@async null
                        try {
                            engine.draw(d).takeIf { com.reelcap.app.caption.SceneArt.of(it) != null }
                        } catch (e: ChatException) {
                            android.util.Log.w("EdioChat", "Drawing failed: ${e.message}")
                            null
                        }
                    }
                }.awaitAll()
            }.also { all -> drawn = all.count { it != null } }
        } finally {
            // Only what was really drawn counts, also when it was stopped halfway.
            quota.giveBackScenes(projectId, got - drawn)
        }
        val over = Live.current.flags.drawnScenes && got < wanted.size
        Analytics.event("scene_drawn", "$drawn of ${wanted.size}")
        val others = answer.lines().count { l -> '|' in l && l.trim().substringBefore('|') !in setOf("say", "brief") } - wanted.size
        if (others <= 0 && arts.all { it == null }) throw ChatException(if (over && got == 0) spent else "I couldn't draw that screen just now, so it didn't use up a request. Try again in a minute.")
        return wanted.zip(arts).fold(answer) { a, (d, art) -> if (over) ChatPlanner.drawn(a, d, art, spent) else ChatPlanner.drawn(a, d, art) }
    }

    private suspend fun answer(projectId: String, req: ChatRequest) {
        val started = SystemClock.elapsedRealtime()
        store.updateOne(projectId, req.id) { it.copy(state = ChatState.RUNNING) }
        store.setProgress(req.id, 0f)
        try {
            val project = projects.load(projectId) ?: throw ChatException("This project is gone.")
            val lines = SmartPlanner.lines(project.groups.flatMap { it.words })
            val brief = brief(projectId, lines)
            store.setProgress(req.id, 0.5f)
            val history = store.requests(projectId).value
                .takeWhile { it.id != req.id }
                .filter { it.state == ChatState.DONE && it.reply.isNotEmpty() }
                .map { ChatPlanner.Turn(it.text.ifEmpty { "Here is the picture." }, it.reply) }
            val reply = engine.reply(ChatPlanner.memory(lines) + ChatPlanner.turn(req.text, project, history, brief, req.pictures.toSet()), video = projectId)
            val answer = draw(projectId, req, ChatPlanner.withSent(reply.text, req.pictures), project, lines)
            val took = SystemClock.elapsedRealtime() - started
            val outcome = ChatPlanner.apply(answer, project, lines)
            // Nothing it tried could be done: the request is given back.
            val refund = outcome.failed && req.counted
            if (refund) quota.giveBack(projectId)
            store.updateOne(projectId, req.id) { it.copy(state = ChatState.DONE, counted = it.counted && !refund, answer = answer, reply = outcome.say, changes = outcome.changes, needs = outcome.needs, tookMs = took, thought = reply.thought.take(2000)) }
            // With the editor closed, the edit goes straight into the saved project.
            store.whileClosed(projectId) {
                if (store.requests(projectId).value.firstOrNull { it.id == req.id }?.applied == false) {
                    var changes = outcome.changes
                    projects.update(projectId) { p -> ChatPlanner.apply(answer, p, SmartPlanner.lines(p.groups.flatMap { it.words })).also { changes = it.changes }.project }
                    store.updateOne(projectId, req.id) { it.copy(applied = true, changes = changes) }
                    // A new background is made right away, also with the editor closed.
                    projects.load(projectId)?.let(backdrops::follow)
                }
            }
            Analytics.event("chat_edit", if (outcome.failed) "failed" else if (outcome.changes.isEmpty()) "talk" else "edit")
            Analytics.timing("Chat edit", took)
            if (!store.isVisible(projectId)) notifyDone(projectId, outcome.say)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e !is ChatException) {
                android.util.Log.w("EdioChat", "Chat failed", e)
                Analytics.error(e, "chat edit")
            }
            Analytics.event("chat_failed")
            val why = (e as? ChatException)?.message ?: "${Live.current.ai.safeName} couldn't finish. Try again."
            store.updateOne(projectId, req.id) {
                if (it.counted) quota.giveBack(projectId)
                it.copy(state = ChatState.FAILED, reply = why, counted = false)
            }
        } finally {
            store.setProgress(req.id, null)
        }
    }

    private fun openIntent(projectId: String): PendingIntent = PendingIntent.getActivity(
        context, 7000 + (projectId.hashCode() and 0xFFF),
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_PROJECT_ID, projectId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private suspend fun notifyDone(projectId: String, say: String) {
        val name = projects.load(projectId)?.name ?: "Your reel"
        val n = NotificationCompat.Builder(context, ReelCapApp.CHANNEL_READY)
            .branded(context)
            .setContentTitle(com.reelcap.app.update.LiveWords.of("Your edit is ready"))
            .setContentText(com.reelcap.app.update.LiveWords.of("$name: $say"))
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name: $say"))
            .setContentIntent(openIntent(projectId))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(7001 + (projectId.hashCode() and 0xFFF), n) }
    }

    companion object {
        /** The progress of an answer whose new screens are being drawn. */
        const val DRAWING = 0.8f
    }
}
