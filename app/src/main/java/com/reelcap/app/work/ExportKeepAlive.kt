package com.reelcap.app.work

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.reelcap.app.MainActivity
import com.reelcap.app.ReelCapApp
import com.reelcap.app.notify.branded
import com.reelcap.app.notify.notificationThumb
import com.reelcap.app.update.LiveWords
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/** The export that is running, if any. The export screen writes it; [ExportKeepAlive] shows it. */
object ExportStatus {
    class Now(val projectId: String, val name: String) {
        @Volatile var progress = 0f
    }

    val now = MutableStateFlow<Now?>(null)

    fun end(which: Now) = now.compareAndSet(which, null)
}

/**
 * Keeps an export going while the person uses other apps: Android puts an app that is out of sight to sleep unless it
 * shows what it is busy with. The export itself runs elsewhere; this only holds the notification with its progress.
 */
class ExportKeepAlive(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(ExportStatus.now.value)

    override suspend fun doWork(): Result {
        val mine = ExportStatus.now.value ?: return Result.success()
        var shown = -1
        while (ExportStatus.now.value === mine) {
            val percent = (mine.progress * 100).toInt()
            if (percent != shown) {
                shown = percent
                runCatching { setForeground(foreground(mine)) }
            }
            delay(700)
        }
        return Result.success()
    }

    private fun foreground(now: ExportStatus.Now?): ForegroundInfo {
        val percent = ((now?.progress ?: 0f) * 100).toInt()
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_PROCESSING)
            .branded(applicationContext)
            .setContentTitle(LiveWords.of("Exporting your reel"))
            .setContentText(now?.name.orEmpty())
            .setProgress(100, percent, percent == 0)
            .setContentIntent(open(applicationContext))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(PROGRESS_ID, n, ForegroundTypes.mediaProcessing) else ForegroundInfo(PROGRESS_ID, n)
    }

    companion object {
        private const val NAME = "export-keep-alive"
        private const val PROGRESS_ID = 7001
        private const val RESULT_ID = 7002

        fun start(context: Context) {
            NotificationManagerCompat.from(context).cancel(RESULT_ID)
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    NAME, ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<ExportKeepAlive>().setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
                )
            }
        }

        /** Says how the export ended, unless its screen is there to say so. */
        fun announce(context: Context, name: String, thumb: File, done: Boolean) {
            if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
            val picture = if (done) notificationThumb(thumb) else null
            val n = NotificationCompat.Builder(context, ReelCapApp.CHANNEL_READY)
                .branded(context)
                .setContentTitle(LiveWords.of(if (done) "Your reel is in your gallery" else "The export didn't finish"))
                .setContentText(if (done) LiveWords.of("$name is ready to post. Tap to share it.") else LiveWords.of("Tap to see what happened and try again."))
                .setContentIntent(open(context))
                .setAutoCancel(true)
                .apply { if (picture != null) setLargeIcon(picture) }
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(RESULT_ID, n) }
        }

        /** Back to the app as it was left: naming the project would open the editor over the export and stop it. */
        private fun open(context: Context) = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
