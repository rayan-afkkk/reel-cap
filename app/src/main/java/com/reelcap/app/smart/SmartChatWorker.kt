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

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground("Working on your edit…", 0)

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
        runCatching { setForeground(foreground("Working on your edit…", 0)) }
        while (true) {
            val req = store.requests(projectId).value.firstOrNull { it.state == ChatState.WAITING || it.state == ChatState.RUNNING } ?: break
            answer(req)
        }
        return Result.success()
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
            val prompt = ChatPlanner.prompt(req.text, lines, project, history)
            val answer = engine.chat(prompt) { p ->
                store.setProgress(req.id, p)
                val now = SystemClock.elapsedRealtime()
                if (now - lastPublished > 400) {
                    lastPublished = now
                    runCatching { setForegroundAsync(foreground(label, (p * 100).toInt())) }
                }
            }
            // A preview of the outcome for the chat; the editor applies it to the latest edit.
            val outcome = ChatPlanner.apply(answer, project, lines)
            store.updateOne(projectId, req.id) { it.copy(state = ChatState.DONE, answer = answer, reply = outcome.say, changes = outcome.changes) }
            Analytics.event("chat_edit", if (outcome.changes.isEmpty()) "talk" else "edit")
            Analytics.timing("Chat edit", SystemClock.elapsedRealtime() - started)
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

        fun enqueue(context: Context, projectId: String) {
            val request = OneTimeWorkRequestBuilder<SmartChatWorker>()
                .setInputData(workDataOf(KEY_PROJECT to projectId))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            // Queued behind a running answer; it picks up whatever is still waiting.
            WorkManager.getInstance(context).enqueueUniqueWork(workName(projectId), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
