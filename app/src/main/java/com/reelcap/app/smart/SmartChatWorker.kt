package com.reelcap.app.smart

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.reelcap.app.MainActivity
import com.reelcap.app.ReelCapApp
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.notify.branded
import com.reelcap.app.work.ForegroundTypes
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Answers the editor chat on the phone, one request at a time, as foreground work so it carries on
 * while the person uses other apps. Answers are stored in [ChatStore]; the editor applies them (now
 * if it is open, otherwise the next time the project opens), and a notification says when one is
 * ready if the editor isn't on screen.
 */
@HiltWorker
class SmartChatWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val projects: ProjectRepository,
    private val store: ChatStore,
    private val engine: SmartEditEngine,
) : CoroutineWorker(context, params) {

    private val projectId = inputData.getString(KEY_PROJECT)!!
    private val notificationId = 7000 + (projectId.hashCode() and 0xFFF)
    private var lastPublished = 0L

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground("Getting ready…", 0)

    private fun openIntent(code: Int): PendingIntent = PendingIntent.getActivity(
        applicationContext, code,
        Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_PROJECT_ID, projectId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun foreground(text: String, percent: Int): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_PROCESSING)
            .branded(applicationContext)
            .setContentTitle("Smart edit is working")
            .setContentText(text)
            .setProgress(100, percent, percent <= 0)
            .setContentIntent(openIntent(2))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId, n, ForegroundTypes.mediaProcessing)
        else ForegroundInfo(notificationId, n)
    }

    override suspend fun doWork(): Result {
        runCatching { setForeground(foreground("Getting ready…", 0)) }
        // First the video: read once, then every message builds on that reading.
        try {
            readVideo()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("EdioSmart", "Chat couldn't read the video", e)
            val why = (e as? SmartEditException)?.message ?: "Smart edit couldn't read this video. Try again."
            store.update(projectId) { list -> list.map { if (it.state == ChatState.WAITING || it.state == ChatState.RUNNING) it.copy(state = ChatState.FAILED, reply = why) else it } }
            return Result.success()
        } finally {
            store.setReading(projectId, null)
        }
        while (true) {
            val req = store.requests(projectId).value.firstOrNull { it.state == ChatState.WAITING || it.state == ChatState.RUNNING } ?: break
            answer(req)
        }
        return Result.success()
    }

    /** The video's memory prompt as the project is now. */
    private suspend fun memoryPrompt(): String? {
        val project = projects.load(projectId) ?: return null
        return ChatPlanner.memoryPrompt(SmartPlanner.lines(project.groups.flatMap { it.words }))
    }

    private suspend fun readVideo() {
        val prompt = memoryPrompt() ?: return
        val started = SystemClock.elapsedRealtime()
        var read = false
        val brief = engine.chatMemory(prompt) { p ->
            read = true
            store.setReading(projectId, p)
            publishProgress("Watching your video…", p)
        }
        val key = engine.memoryKey(prompt)
        if (store.memory(projectId).value.key != key || store.memory(projectId).value.brief != brief) store.setMemory(projectId, key, brief)
        if (read) Analytics.timing("Chat reading", SystemClock.elapsedRealtime() - started)
    }

    private fun publishProgress(text: String, p: Float) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPublished < 400) return
        lastPublished = now
        runCatching { setForegroundAsync(foreground(text, (p * 100).toInt())) }
    }

    private suspend fun answer(req: ChatRequest) {
        val started = SystemClock.elapsedRealtime()
        store.updateOne(projectId, req.id) { it.copy(state = ChatState.RUNNING) }
        store.setProgress(req.id, 0f)
        val label = "“" + req.text.take(40) + (if (req.text.length > 40) "…”" else "”")
        try {
            val project = projects.load(projectId) ?: run {
                store.updateOne(projectId, req.id) { it.copy(state = ChatState.FAILED, reply = "This project is gone.") }
                return
            }
            val lines = SmartPlanner.lines(project.groups.flatMap { it.words })
            val history = store.requests(projectId).value
                .takeWhile { it.id != req.id }
                .filter { it.state == ChatState.DONE && it.reply.isNotEmpty() }
                .map { ChatPlanner.Turn(it.text, it.reply) }
            // If the captions changed since the video was read, this reads it again first.
            val memory = ChatPlanner.memoryPrompt(lines)
            val answer = engine.chatAnswer(memory, ChatPlanner.turnPrompt(req.text, project, history)) { p ->
                store.setProgress(req.id, p)
                publishProgress(label, p)
            }
            val took = SystemClock.elapsedRealtime() - started
            val outcome = ChatPlanner.apply(answer, project, lines)
            store.updateOne(projectId, req.id) { it.copy(state = ChatState.DONE, answer = answer, reply = outcome.say, changes = outcome.changes, tookMs = took) }
            // With the editor closed, the edit goes straight into the saved project.
            store.whileClosed(projectId) {
                if (store.requests(projectId).value.firstOrNull { it.id == req.id }?.applied == false) {
                    var changes = outcome.changes
                    projects.update(projectId) { p -> ChatPlanner.apply(answer, p, SmartPlanner.lines(p.groups.flatMap { it.words })).also { changes = it.changes }.project }
                    store.updateOne(projectId, req.id) { it.copy(applied = true, changes = changes) }
                }
            }
            Analytics.event("chat_edit", if (outcome.changes.isEmpty()) "talk" else "edit")
            Analytics.timing("Chat edit", took)
            if (!store.isVisible(projectId)) notifyDone(outcome.say)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SmartEditException) {
            store.updateOne(projectId, req.id) { it.copy(state = ChatState.FAILED, reply = e.message ?: "Smart edit couldn't finish. Try again.") }
        } catch (e: Throwable) {
            android.util.Log.w("EdioSmart", "Chat failed", e)
            Analytics.error(e, "chat edit")
            store.updateOne(projectId, req.id) { it.copy(state = ChatState.FAILED, reply = "Smart edit couldn't finish. Try again.") }
        } finally {
            store.setProgress(req.id, null)
        }
    }

    private suspend fun notifyDone(say: String) {
        val name = projects.load(projectId)?.name ?: "Your reel"
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_READY)
            .branded(applicationContext)
            .setContentTitle("Your edit is ready")
            .setContentText("$name: $say")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name: $say"))
            .setContentIntent(openIntent(3))
            .setAutoCancel(true)
            .addAction(0, "See it", openIntent(3))
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(notificationId + 1, n) }
    }

    companion object {
        const val KEY_PROJECT = "project"

        fun workName(projectId: String) = "chat-$projectId"

        /**
         * Starts answering. [prepareOnly] just reads the video ahead of the first message and is
         * skipped while a run is already going; a message is queued behind a running answer.
         */
        fun enqueue(context: Context, projectId: String, prepareOnly: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<SmartChatWorker>()
                .setInputData(workDataOf(KEY_PROJECT to projectId))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(projectId),
                if (prepareOnly) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }
    }
}
