package com.reelcap.app.smart

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.reelcap.app.ReelCapApp
import com.reelcap.app.notify.branded
import com.reelcap.app.whisper.ModelState
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Downloads the Smart edit pack with HTTP Range resume and a progress notification. */
@HiltWorker
class SmartPackWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val pack: SmartPackManager,
) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, true)

    private fun foreground(percent: Int, indeterminate: Boolean): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_DOWNLOADS)
            .branded(applicationContext)
            .setContentTitle("Setting up Smart edit")
            .setContentText(SmartPack.sizeLabel)
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, n)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runCatching { setForeground(foreground(0, true)) }
        val target = pack.file
        val part = pack.partFile
        try {
            var existing = if (part.exists()) part.length() else 0L
            val conn = (URL(SmartPack.URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            }
            val code = conn.responseCode
            if (code == 416) {
                conn.disconnect()
                part.renameTo(target)
                pack.set(ModelState.Ready(target.length()))
                return@withContext Result.success()
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) throw IOException("HTTP $code")
            if (code == HttpURLConnection.HTTP_OK) existing = 0L
            val total = existing + conn.contentLengthLong.coerceAtLeast(0)
            var downloaded = existing
            var lastReport = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part, existing > 0).use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        coroutineContext.ensureActive()
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        downloaded += r
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 250) {
                            lastReport = now
                            val t = if (total > 0) total else SmartPack.APPROX_BYTES
                            val p = (downloaded.toFloat() / t).coerceIn(0f, 1f)
                            pack.set(ModelState.Downloading(p, downloaded, t))
                            runCatching { setForeground(foreground((p * 100).toInt(), false)) }
                        }
                    }
                }
            }
            if (total > 0 && part.length() < total) throw IOException("Incomplete download")
            if (!part.renameTo(target)) throw IOException("Could not finish setup")
            pack.set(ModelState.Ready(target.length()))
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry()
            else Result.failure(workDataOf(KEY_ERROR to "Download failed. Check your connection and try again."))
        }
    }

    companion object {
        const val KEY_ERROR = "error"
        private const val NOTIFICATION_ID = 2100

        fun request() = OneTimeWorkRequestBuilder<SmartPackWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()
    }
}
