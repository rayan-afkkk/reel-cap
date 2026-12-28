package com.reelcap.app.whisper

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import com.reelcap.app.notify.branded
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.reelcap.app.R
import com.reelcap.app.ReelCapApp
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

/** Downloads a Whisper model from Hugging Face with HTTP Range resume and a progress notification. */
@HiltWorker
class ModelDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val models: ModelManager,
) : CoroutineWorker(context, params) {

    private val model = WhisperModel.valueOf(inputData.getString(KEY_MODEL) ?: WhisperModel.BASE.name)
    private val notificationId = 2000 + model.ordinal
    private val notice = com.reelcap.app.work.WorkNotice(this)

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, true)

    private fun foreground(percent: Int, indeterminate: Boolean): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_DOWNLOADS)
            .branded(applicationContext)
            .setContentTitle(com.reelcap.app.update.LiveWords.of("Setting up Edio"))
            .setContentText(com.reelcap.app.update.LiveWords.of("Caption quality: ${model.label} · ${model.sizeLabel}"))
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(notificationId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, n)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        notice.show(foreground(0, true))
        val target = models.target(model)
        val part = models.partFile(model)
        try {
            var existing = if (part.exists()) part.length() else 0L
            val free = runCatching { models.dir.usableSpace }.getOrDefault(Long.MAX_VALUE)
            if (free < model.approxBytes - existing + 32L * 1024 * 1024) {
                return@withContext Result.failure(workDataOf(KEY_ERROR to noSpaceMessage()))
            }
            val conn = (URL(com.reelcap.app.update.Live.current.links.safeCaptionSetup?.let { "$it/${model.fileName}" } ?: model.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            }
            val code = conn.responseCode
            if (code == 416) {
                // Range not satisfiable: the part file is already complete (or bad, then start over).
                conn.disconnect()
                if (!ModelManager.looksValid(part, model)) { part.delete(); throw IOException("Bad partial download") }
                if (!part.renameTo(target)) throw IOException("Could not finish setup")
                models.setState(model, ModelState.Ready(target.length()))
                return@withContext Result.success()
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) throw IOException("HTTP $code")
            if (code == HttpURLConnection.HTTP_OK) existing = 0L // server ignored Range: start over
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
                            val t = if (total > 0) total else model.approxBytes
                            val p = (downloaded.toFloat() / t).coerceIn(0f, 1f)
                            models.setState(model, ModelState.Downloading(p, downloaded, t))
                            notice.show(foreground((p * 100).toInt(), false))
                        }
                    }
                }
            }
            if (total > 0 && part.length() < total) throw IOException("Incomplete download")
            if (!ModelManager.looksValid(part, model)) {
                // Not the engine file (a Wi-Fi sign-in page, a cut-off file): throw it away and retry.
                part.delete()
                throw IOException("Downloaded file is not valid")
            }
            if (!part.renameTo(target)) throw IOException("Could not finish setup")
            models.setState(model, ModelState.Ready(target.length()))
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val noSpace = com.reelcap.app.data.UserErrors.isNoSpace(e)
            if (noSpace) part.delete()
            if (runAttemptCount < 3 && !noSpace) Result.retry()
            else Result.failure(
                workDataOf(KEY_ERROR to if (noSpace) noSpaceMessage() else "Setup failed. Check your connection and try again."),
            )
        }
    }

    private fun noSpaceMessage() =
        "Your phone is full. Captions need ${model.sizeLabel} of free space to set up. Free some up and try again."

    companion object {
        const val KEY_MODEL = "model"
        const val KEY_ERROR = "error"

        fun request(model: WhisperModel) = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(KEY_MODEL to model.name))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()
    }
}
