package com.reelcap.app.work

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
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
import com.reelcap.app.audio.AudioDecoder
import com.reelcap.app.audio.OriginalSound
import com.reelcap.app.audio.VoiceIsolator
import com.reelcap.app.audio.VoiceModels
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Stage
import com.reelcap.app.notify.branded
import com.reelcap.app.render.AudioReplacer
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Takes the music out of an imported video, keeping only the voice, then hands the project back to
 * [ProcessingWorker] to caption it. Everything runs on the phone.
 */
@HiltWorker
class MusicRemovalWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val projects: ProjectRepository,
) : CoroutineWorker(context, params) {

    private val projectId = inputData.getString(KEY_PROJECT)!!
    private val notificationId = 5000 + (projectId.hashCode() and 0xFFF)
    private val notice = WorkNotice(this)
    private var lastPublished = 0L
    private var ticker: Job? = null

    @Volatile private var p = 0f

    @Volatile private var status = ""

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground("Removing the music…", 0)

    private fun foreground(text: String, percent: Int): ForegroundInfo {
        val open = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_PROJECT_ID, projectId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_PROCESSING)
            .branded(applicationContext)
            .setContentTitle(com.reelcap.app.update.LiveWords.of("Removing the music"))
            .setContentText(com.reelcap.app.update.LiveWords.of(text))
            .setProgress(100, percent, false)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId, n, ForegroundTypes.mediaProcessing)
        else ForegroundInfo(notificationId, n)
    }

    private suspend fun publish(progress: Float, status: String, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPublished < 250) return
        lastPublished = now
        setProgress(workDataOf(KEY_PROGRESS to progress.coerceIn(0f, 1f), KEY_STATUS to status))
        notice.show(foreground(status, (progress * 100).toInt()))
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        val started = SystemClock.elapsedRealtime()
        val source = projects.sourceFile(projectId)
        val tmp = File(projects.dir(projectId), "source.voice.mp4")
        // Android starts this again after the app was closed on it. If that keeps happening, stop instead of closing the app again.
        if (runAttemptCount >= MAX_TRIES) {
            tmp.delete()
            Analytics.event("music_remove_gave_up")
            return@withContext failure("Couldn't remove the music from this video.")
        }
        try {
            notice.show(foreground("Removing the music…", 0))
            if (!source.exists()) return@withContext failure("The video file is missing.")

            // 1. One-time setup on first use (~30 MB).
            status = if (VoiceModels.isReady(applicationContext)) "Getting ready" else "One-time setup"
            publish(0f, status, force = true)
            ticker = launch {
                while (isActive) {
                    delay(350)
                    publish(p, status, force = true)
                }
            }
            VoiceModels.ensure(applicationContext) { f -> p = f * 0.2f }
            p = 0.2f

            // 2. The sound, at the rate the separation works at.
            status = "Reading the sound"
            val pcm = AudioDecoder.decode(source, VoiceIsolator.SAMPLE_RATE) { f -> p = 0.2f + f * 0.1f }
            p = 0.3f
            val before = projects.originalSoundFile(projectId)
            runCatching { OriginalSound.keep(pcm, VoiceIsolator.SAMPLE_RATE, before) }.onFailure { before.delete() }

            // 3. Keep the voice (it takes the place of [pcm]).
            status = "Removing the music"
            val voice = VoiceIsolator(VoiceModels.file(applicationContext)).use { iso ->
                iso.isolate(pcm) { f -> p = 0.3f + f * 0.55f }
            }

            // 4. Put the clean sound back with the original picture.
            status = "Saving your video"
            p = 0.85f
            AudioReplacer.replace(source, voice, VoiceIsolator.SAMPLE_RATE, tmp) { f -> p = 0.85f + f * 0.15f }
            if (!com.reelcap.app.render.swapFile(tmp, source)) return@withContext failure("Couldn't save the video. Free up some space and try again.")
            // Old sound caches belong to the music version.
            projects.pcmFile(projectId).delete()
            projects.waveformFile(projectId).delete()

            projects.update(projectId) {
                it.copy(stage = Stage.PROCESSING, musicBlocked = false, musicRemoved = true, errorMessage = null)
            }
            ticker?.cancel()
            publish(1f, "Music removed", force = true)
            Analytics.event("music_removed")
            Analytics.timing("Removing music", SystemClock.elapsedRealtime() - started)
            android.util.Log.i("EdioMusic", "Removed music: ${pcm.size / VoiceIsolator.SAMPLE_RATE}s of sound in ${SystemClock.elapsedRealtime() - started} ms")
            ProcessingWorker.enqueue(applicationContext, projectId, restart = true)
            Result.success()
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Throwable) {
            tmp.delete()
            android.util.Log.e("EdioMusic", "Music removal failed", e)
            Analytics.event("music_remove_failed")
            Analytics.error(e, "music removal")
            failure(
                when {
                    com.reelcap.app.data.UserErrors.isNoSpace(e) -> "Your phone is out of storage. Free up some space and try again."
                    e is OutOfMemoryError -> "This video is too long for your phone's memory. Try a shorter clip."
                    // Only the one-time setup needs the internet; anything after it is about the video itself.
                    e is java.io.IOException && !VoiceModels.isReady(applicationContext) -> "Couldn't finish the one-time setup. Check your internet and try again."
                    e is com.reelcap.app.data.UserFacingException -> e.message ?: "Couldn't remove the music from this video."
                    else -> "Couldn't remove the music from this video."
                },
            )
        } finally {
            ticker?.cancel()
        }
    }

    private fun failure(message: String): Result = Result.failure(workDataOf(KEY_ERROR to message))

    companion object {
        private const val MAX_TRIES = 3
        const val KEY_PROJECT = "project"
        const val KEY_PROGRESS = "progress"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"

        fun workName(projectId: String) = "remove-music-$projectId"

        fun enqueue(context: Context, projectId: String) {
            val request = OneTimeWorkRequestBuilder<MusicRemovalWorker>()
                .setInputData(workDataOf(KEY_PROJECT to projectId))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(workName(projectId), ExistingWorkPolicy.REPLACE, request)
        }
    }
}
