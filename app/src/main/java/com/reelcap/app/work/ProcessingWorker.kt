package com.reelcap.app.work

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import com.reelcap.app.notify.branded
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
import com.reelcap.app.R
import com.reelcap.app.ReelCapApp
import com.reelcap.app.audio.AudioAnalysis
import com.reelcap.app.audio.AudioDecoder
import com.reelcap.app.audio.PauseFinder
import com.reelcap.app.caption.CaptionGrouper
import com.reelcap.app.caption.EmphasisDetector
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.SettingsRepository
import com.reelcap.app.data.Segment
import com.reelcap.app.data.Stage
import com.reelcap.app.whisper.ModelManager
import com.reelcap.app.whisper.TranscriptionException
import com.reelcap.app.whisper.WhisperEngine
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Turns an imported video into a captioned project. Runs as expedited foreground work so it
 * survives leaving the screen, with a progress notification.
 *
 * Steps (mirrored in the UI): 0 extracting audio, 1 word timings, 2 silences & key words, 3 template.
 */
@HiltWorker
class ProcessingWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val projects: ProjectRepository,
    private val settings: SettingsRepository,
    private val models: ModelManager,
    private val whisper: WhisperEngine,
    private val captioner: com.reelcap.app.whisper.Captioner,
    private val pauses: PauseFinder,
    private val previewCopy: com.reelcap.app.render.PreviewCopy,
    private val repair: com.reelcap.app.render.VideoRepair,
) : CoroutineWorker(context, params) {

    private val projectId = inputData.getString(KEY_PROJECT)!!
    private val notificationId = 3000 + (projectId.hashCode() and 0xFFF)

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground("Preparing your reel…", 0)

    private fun foreground(text: String, percent: Int): ForegroundInfo {
        val open = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_PROJECT_ID, projectId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_PROCESSING)
            .branded(applicationContext)
            .setContentTitle(com.reelcap.app.update.LiveWords.of("Captioning your video"))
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

    private val notice = WorkNotice(this)
    private var lastPublished = 0L

    private suspend fun publish(step: Int, stepProgress: Float, status: String, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPublished < 200) return
        lastPublished = now
        val weights = floatArrayOf(0.15f, 0.65f, 0.12f, 0.08f)
        val overall = weights.take(step).sum() + weights[step] * stepProgress.coerceIn(0f, 1f)
        setProgress(workDataOf(KEY_STEP to step, KEY_PROGRESS to overall, KEY_STATUS to status))
        notice.show(foreground(status, (overall * 100).toInt()))
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.Default) {
        val started = android.os.SystemClock.elapsedRealtime()
        // Android starts this again after the app was closed on it. If that keeps happening, stop instead of closing the app again.
        if (runAttemptCount >= MAX_TRIES) {
            com.reelcap.app.analytics.Analytics.event("captions_gave_up")
            return@withContext fail("Edio kept stopping on this video. Try a shorter clip, or pick Fast caption quality in Settings.")
        }
        try {
            notice.show(foreground("Preparing your reel…", 0))
            val s = settings.current()

            // 0. Import + extract audio
            publish(0, 0f, "Listening to your video", force = true)
            currentStep = 0
            currentStatus = "Listening to your video"
            ticker = launch {
                while (isActive) {
                    delay(350)
                    publish(currentStep, lastProgress, currentStatus, force = true)
                }
            }
            var project = projects.importMedia(projectId) { p -> lastProgress = p * 0.4f }
            // Before any of the work: a video that can't be played would be captioned for nothing.
            repair.fix(projectId, onStart = { currentStatus = "Getting your video ready"; lastProgress = 0f }) { p -> lastProgress = p * 0.4f }
            currentStatus = "Listening to your video"
            project = projects.update(projectId) { it.copy(stage = Stage.PROCESSING, errorMessage = null) } ?: return@withContext Result.failure()
            if (project.removeMusic && !project.musicRemoved) {
                // "Remove music" from the + menu: the music comes out first, then this worker runs again.
                MusicRemovalWorker.enqueue(applicationContext, projectId)
                projects.update(projectId) { it.copy(stage = Stage.FAILED, musicBlocked = true, errorMessage = MUSIC_MESSAGE) }
                return@withContext Result.failure(workDataOf(KEY_ERROR to MUSIC_MESSAGE))
            }
            val pcmFile = projects.pcmFile(projectId)
            val pcm = AudioAnalysis.readFloats(pcmFile)?.takeIf { it.isNotEmpty() } ?: run {
                val decoded = AudioDecoder.decode(projects.sourceFile(projectId)) { p -> lastProgress = 0.4f + p * 0.6f }
                AudioAnalysis.writeFloats(pcmFile, decoded)
                AudioAnalysis.writeFloats(projects.waveformFile(projectId), AudioAnalysis.waveform(decoded))
                decoded
            }
            lastProgress = 1f

            // Music check: Edio only edits voice videos, so a video with music stops here.
            currentStatus = "Checking the sound"
            val musicStart = android.os.SystemClock.elapsedRealtime()
            // Once Edio took the music out, a singing voice alone still sounds like music to the check: it isn't asked again.
            val music = if (project.musicRemoved) null else com.reelcap.app.audio.MusicDetector.analyze(applicationContext, pcm)
            com.reelcap.app.analytics.Analytics.timing("Music check", android.os.SystemClock.elapsedRealtime() - musicStart)
            android.util.Log.i("EdioMusic", "Music check skipped=${project.musicRemoved}: $music")
            if (music?.hasMusic == true) {
                com.reelcap.app.analytics.Analytics.event("music_blocked")
                projects.update(projectId) {
                    it.copy(stage = Stage.FAILED, musicBlocked = true, errorMessage = MUSIC_MESSAGE)
                }
                return@withContext Result.failure(workDataOf(KEY_ERROR to MUSIC_MESSAGE))
            }

            // The light copy the editor plays is made while the captions are written.
            previewCopy.start(project)

            // 1. Word timings
            project = projects.load(projectId) ?: return@withContext Result.failure()
            val words = if (pcm.size < AudioDecoder.SAMPLE_RATE / 2) {
                emptyList()
            } else {
                currentStep = 1
                lastProgress = 0f
                val transcript = captioner.write(pcm, project.language, project.script, s.model, project.musicRemoved, { currentStatus = it }) { p -> lastProgress = p }
                project = project.copy(detectedLanguage = transcript.language)
                transcript.words
            }
            ticker?.cancel()
            publish(1, 1f, "Writing your captions", force = true)

            // 2. Silences + key words
            publish(2, 0f, "Finding pauses and key words", force = true)
            // Where the talking is. The word times come from the caption engine, which stretches them over the pauses.
            val speech = pauses.listen(projectId, pcm, cleaned = project.musicRemoved)
            val annotated = AudioAnalysis.annotateRms(pcm, speech.fit(words))
            // Deleted while it was being captioned: nothing left to finish.
            project = projects.load(projectId)?.copy(detectedLanguage = project.detectedLanguage) ?: return@withContext Result.failure()
            fun edited(p: Project): Project {
                val groups = EmphasisDetector.markKeys(CaptionGrouper.group(annotated, p.style.wordsPerLine))
                val keyed = groups.flatMap { it.words }
                return p.copy(
                    words = keyed, groups = groups,
                    zooms = if (p.autoZoom) EmphasisDetector.autoZooms(groups, p.titlesOn) else emptyList(),
                    graphics = com.reelcap.app.data.PopupDesigns.dress(com.reelcap.app.caption.GraphicDetector.forProject(p, keyed), projectId),
                )
            }
            val made = edited(project)
            val strength = PauseFinder.strength(s.silenceThresholdDb)
            val map = pauses.listen(projectId, pcm, strength, project.musicRemoved)
            val silences = map.pauses(project.tightPacing, strength, made.words, PauseFinder.pacing(), project.durationMs)
            android.util.Log.i("EdioPauses", "${silences.size} pauses, ${silences.sumOf { it.durationMs }} ms of ${project.durationMs}")
            // Most of it is done by now. A long video on a slow phone goes on without it: the editor changes over when it's ready.
            previewCopy.await(projectId, (project.durationMs / 2).coerceIn(8_000, 45_000)) { f -> publish(2, f, "Getting the preview ready") }
            // Where the speaker's face is, so pop-ups stay off it. Nice to have: never fails the video.
            var looked = true
            val head = try {
                com.reelcap.app.render.SubjectTracker.head(previewCopy.best(project), project.durationMs, project.displayWidth, project.displayHeight)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                looked = false
                null
            }
            // A game or a match isn't cut down to its talking, unless the person said so.
            val action = silences.isNotEmpty() &&
                (words.isEmpty() || PauseFinder.keepsAction(map, silences, project.durationMs, project.musicRemoved, face = head != null || !looked))
            android.util.Log.i("EdioPauses", "action=$action, ${map.lively(silences)} ms of the pauses can be heard, face=${head != null}")
            publish(2, 1f, "Finding pauses and key words", force = true)

            // 3. Template
            publish(3, 0.5f, "Adding the finishing touches", force = true)
            val spoken = project.detectedLanguage
            projects.update(projectId) { latest ->
                // The editing style can be changed while this runs: what was made for the old one is made again.
                val same = latest.titlesOn == made.titlesOn && latest.autoZoom == made.autoZoom && latest.style.wordsPerLine == made.style.wordsPerLine
                val fresh = if (same) made else edited(latest)
                val keep = action && !latest.cutsChosen
                latest.copy(
                    detectedLanguage = spoken,
                    words = fresh.words,
                    groups = fresh.groups,
                    silences = silences,
                    cutSilences = latest.cutSilences && !keep,
                    action = if (keep) listOf(Segment(0, latest.durationMs)) else emptyList(),
                    zooms = fresh.zooms,
                    graphics = fresh.graphics,
                    effects = latest.effects.copy(headTop = head?.first ?: -1f, headBottom = head?.second ?: -1f),
                    graphicsDetected = true,
                    topicsDetected = true,
                    stage = Stage.READY,
                    errorMessage = if (words.isEmpty()) "No speech found. You can still add captions by hand." else null,
                ).withDerived()
            }
            publish(3, 1f, "Your reel is ready", force = true)
            com.reelcap.app.analytics.Analytics.timing("Captioning a video", android.os.SystemClock.elapsedRealtime() - started)
            if (action) com.reelcap.app.analytics.Analytics.event("action_kept")
            com.reelcap.app.analytics.Analytics.event("captions_made", "${project.detectedLanguage ?: project.language.name} · ${project.script.name}")
            notifyDone(project.name)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: com.reelcap.app.whisper.ModelLoadException) {
            com.reelcap.app.analytics.Analytics.error(e, "captioning")
            val model = com.reelcap.app.whisper.WhisperModel.entries.firstOrNull { models.file(it) == e.file }
            if (model != null && models.damaged(model)) {
                // The engine file is damaged: remove it so Try again downloads a fresh copy.
                runCatching { models.delete(model) }
                fail("Captions couldn't start. Tap Try again to set them up again.")
            } else {
                // A complete file that won't load means the phone is short on memory.
                whisper.release()
                fail("Your phone ran out of memory for captions. Close other apps, or pick Fast caption quality in Settings, then try again.")
            }
        } catch (e: TranscriptionException) {
            com.reelcap.app.analytics.Analytics.error(e, "captioning")
            fail(e.message ?: "Something went wrong")
        } catch (e: OutOfMemoryError) {
            whisper.release()
            com.reelcap.app.analytics.Analytics.error(e, "captioning")
            fail("This video is too long for your phone's memory. Try a shorter clip or Fast caption quality.")
        } catch (e: Exception) {
            com.reelcap.app.analytics.Analytics.error(e, "captioning")
            fail(com.reelcap.app.data.UserErrors.message(e, "We couldn't process this video. Try again, or pick a different video."))
        } finally {
            ticker?.cancel()
        }
    }

    private var ticker: Job? = null

    @Volatile
    private var lastProgress = 0f

    @Volatile
    private var currentStep = 0

    @Volatile
    private var currentStatus = ""

    private suspend fun fail(message: String): Result {
        runCatching { projects.update(projectId) { it.copy(stage = Stage.FAILED, errorMessage = message) } }
        return Result.failure(workDataOf(KEY_ERROR to message))
    }

    private fun notifyDone(name: String) {
        if (com.reelcap.app.notify.OnScreen.making == projectId) return
        val open = PendingIntent.getActivity(
            applicationContext, 1,
            Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_PROJECT_ID, projectId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val thumb = com.reelcap.app.notify.notificationThumb(projects.thumbFile(projectId))
        val n = NotificationCompat.Builder(applicationContext, ReelCapApp.CHANNEL_READY)
            .branded(applicationContext)
            .setContentTitle(com.reelcap.app.update.LiveWords.of("Your reel is ready to edit"))
            .setContentText(com.reelcap.app.update.LiveWords.of("$name is captioned, cut and ready. Tap to open."))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply {
                if (thumb != null) {
                    setLargeIcon(thumb)
                    setStyle(NotificationCompat.BigPictureStyle().bigPicture(thumb).bigLargeIcon(null as android.graphics.Bitmap?))
                }
            }
            .addAction(0, "Open editor", open)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(notificationId + 1, n) }
    }

    companion object {
        private const val MAX_TRIES = 3
        const val KEY_PROJECT = "project"
        const val KEY_STEP = "step"
        const val KEY_PROGRESS = "progress"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"
        const val MUSIC_MESSAGE = "This video has music. Edio only edits voice videos."

        fun workName(projectId: String) = "process-$projectId"

        fun enqueue(context: Context, projectId: String, restart: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<ProcessingWorker>()
                .setInputData(workDataOf(KEY_PROJECT to projectId))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(projectId),
                if (restart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
