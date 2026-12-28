package com.reelcap.app.work

import android.annotation.SuppressLint
import android.app.Notification
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo

/**
 * The notification of a job that goes on with the app closed. Only the first one starts the service behind it; from then
 * on its text and number are changed in place. Starting the service anew for each percent makes Android close the app
 * when the phone is too busy to answer one of those starts in time.
 */
class WorkNotice(private val worker: CoroutineWorker) {
    @Volatile private var up = false
    @Volatile private var shown: Pair<Int, String>? = null

    @SuppressLint("MissingPermission") // Without the permission Android just doesn't show it.
    suspend fun show(info: ForegroundInfo) {
        val now = info.notification.extras.run { getInt(Notification.EXTRA_PROGRESS) to getCharSequence(Notification.EXTRA_TEXT).toString() }
        if (up && now == shown) return
        if (!up) {
            // Not allowed just now (the app isn't open): the next one tries again.
            up = runCatching { worker.setForeground(info) }.isSuccess
        } else if (!worker.isStopped) {
            runCatching { NotificationManagerCompat.from(worker.applicationContext).notify(info.notificationId, info.notification) }
        }
        shown = now
    }
}
