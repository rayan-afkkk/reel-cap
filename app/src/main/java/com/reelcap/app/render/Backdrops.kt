package com.reelcap.app.render

import android.content.Context
import androidx.media3.common.Effect
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.UserErrors
import com.reelcap.app.data.UserFacingException
import com.reelcap.app.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes a project's video again with [Project.backdrop] behind the person, on the phone, in the background. The video as
 * filmed stays; the new one lies next to it ([ProjectRepository.backdropFile]) and is what the editor, the export and
 * saved pictures use as soon as it is there. When it is missing (the app was closed halfway, a clip was added) it is
 * simply made again.
 */
@Singleton
class Backdrops @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    private val previewCopy: PreviewCopy,
    @AppScope private val scope: CoroutineScope,
) {
    /** How far a project's new background is, or why it couldn't be made. */
    data class Now(val progress: Float, val setup: Boolean = false, val error: String? = null)

    private class Making(val name: String, val job: Deferred<Unit>)

    private val making = ConcurrentHashMap<String, Making>()
    private val oneAtATime = Mutex()
    private val giveWay = GiveWay()
    /** What went wrong, by file: not tried again by itself, or it would go on for ever. */
    private val failed = ConcurrentHashMap<String, Throwable>()

    private val _now = MutableStateFlow<Map<String, Now>>(emptyMap())
    /** By project; one with nothing to do or say isn't in it. */
    val now: StateFlow<Map<String, Now>> = _now.asStateFlow()

    private val _made = MutableStateFlow(0)
    /** Goes up each time a video is finished. */
    val made: StateFlow<Int> = _made.asStateFlow()

    private fun show(id: String, now: Now?) = _now.update { if (now == null) it - id else it + (id to now) }

    /** [p] asks for a background that isn't in its video yet. */
    fun isMissing(p: Project): Boolean = repo.backdropFile(p)?.let { it.length() == 0L } == true

    /** Brings the video in line with what [p] asks for, in the background. Cheap to call after every edit. */
    fun follow(p: Project) {
        if (p.backdrop == null && making[p.id] == null && p.id !in _now.value) return
        val file = repo.backdropFile(p)
        if (file == null || file.length() > 0 || p.durationMs <= 0 || !repo.sourceFile(p.id).exists()) {
            synchronized(making) { making.remove(p.id)?.job?.cancel() }
            show(p.id, null)
            return
        }
        val why = failed[file.path]
        if (why != null) { show(p.id, Now(0f, error = message(why))); return }
        start(p, file, wait = 500)
    }

    fun retry(p: Project) {
        repo.backdropFile(p)?.let { failed.remove(it.path) }
        follow(p)
    }

    /** Waits until the video has the background [p] asks for. Throws when that can't be done. */
    suspend fun ensure(p: Project, onProgress: (Float) -> Unit) {
        val file = repo.backdropFile(p) ?: return
        if (file.length() > 0) return
        failed.remove(file.path)
        val job = start(p, file, wait = 0)
        coroutineScope {
            val watch = launch { _now.collect { all -> all[p.id]?.let { onProgress(it.progress) } } }
            try {
                job.join()
            } finally {
                watch.cancel()
            }
        }
        if (file.length() > 0) return
        val why = failed[file.path]
        throw UserFacingException(message(why), why)
    }

    /** Runs [work] (an export, joining clips) with the phone's video chip to itself. */
    suspend fun <T> pausedFor(work: suspend () -> T): T = giveWay.first { previewCopy.pausedFor(work) }

    private fun start(p: Project, file: File, wait: Long): Deferred<Unit> = synchronized(making) {
        val now = making[p.id]
        if (now != null && now.job.isActive) {
            if (now.name == file.name) return now.job
            now.job.cancel()
        }
        show(p.id, Now(0f, setup = !PersonModel.isReady(context)))
        // Lazy, so that it is written down before it can be finished.
        val job = scope.async(start = CoroutineStart.LAZY) {
            // Trying one colour after the other shouldn't start each of them.
            delay(wait)
            oneAtATime.withLock { giveWay.run { make(p, file) } }
        }
        making[p.id] = Making(file.name, job)
        job.start()
        job
    }

    private suspend fun make(p: Project, file: File) {
        val part = File(file.parentFile, file.name.removeSuffix(".mp4") + PART)
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            if (file.length() == 0L) {
                var from = 0f
                if (!PersonModel.isReady(context)) {
                    from = 0.1f
                    PersonModel.ensure(context) { show(p.id, Now(it * from, setup = true)) }
                }
                withContext(Dispatchers.IO) { tidy(p, keep = 1) }
                val space = p.durationMs * BITS / 8 / 1000 + 200L * 1024 * 1024
                if ((file.parentFile?.usableSpace ?: 0L) in 1 until space) {
                    throw UserFacingException("Your phone needs about ${com.reelcap.app.util.Format.bytes(space)} free to change the background. Free up some space and try again.")
                }
                show(p.id, Now(from))
                previewCopy.pausedFor { encode(p, part) { show(p.id, Now(from + it * (1 - from))) } }
                withContext(Dispatchers.IO) {
                    checkLength(part, p.durationMs)
                    if (!repo.dir(p.id).exists()) return@withContext
                    if (!part.renameTo(file)) throw IOException("Couldn't keep the new video")
                }
                val took = android.os.SystemClock.elapsedRealtime() - started
                android.util.Log.i("EdioBackdrop", "${p.backdrop?.kind} for ${p.durationMs / 1000} s ready in $took ms, ${file.length() / 1024} KB")
                Analytics.timing("Background change", took)
                Analytics.event("background_made", p.backdrop?.kind?.name?.lowercase().orEmpty())
            }
            show(p.id, null)
            _made.value++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("EdioBackdrop", "No new background", e)
            Analytics.error(e, "background")
            failed[file.path] = e
            show(p.id, Now(0f, error = message(e)))
        } finally {
            part.delete()
        }
    }

    private suspend fun encode(p: Project, out: File, onProgress: (Float) -> Unit) {
        val backdrop = p.backdrop ?: return
        val source = repo.sourceFile(p.id)
        val fps = withContext(Dispatchers.IO) { frameRateOf(source) }
        val scale = minOf(1f, SHORT_SIDE.toFloat() / minOf(p.displayWidth, p.displayHeight))
        val (w, h) = EncoderSize.of(((p.displayWidth * scale).toInt() / 2 * 2).coerceAtLeast(2), ((p.displayHeight * scale).toInt() / 2 * 2).coerceAtLeast(2))
        val count = PersonCount()
        val video = buildList<Effect> {
            add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT))
            if (fps > FPS + 10) add(FrameDropEffect.createSimpleFrameDropEffect(fps, FPS))
            add(PersonEffect(PersonModel.file(context), backdrop, backdrop.file.takeIf { it.isNotEmpty() }?.let { repo.pictureFile(p.id, it) }, count))
        }
        val bits = (BITS * w * h / (SHORT_SIDE * SHORT_SIDE * 16L / 9)).toInt().coerceIn(3_000_000, BITS.toInt())
        rewriteVideo(context, source, out, video, bits, KEY_FRAME_EVERY_S, onProgress)
        // Only a wall with the new background over it would be left of a video with nobody in it.
        if (count.withPerson * 10 < count.frames) throw UserFacingException("Edio couldn't find a person in this video, so there's nobody to put in front of a new background.")
    }

    /** Drops the videos made with other backgrounds, but for the last [keep]: going back to those is then done at once. */
    fun tidy(p: Project, keep: Int = 0) {
        val current = repo.backdropFile(p)?.name
        val part = current?.removeSuffix(".mp4") + PART
        val busy = making[p.id]?.job?.isActive == true
        repo.dir(p.id).listFiles { f -> f.name.startsWith(ProjectRepository.BACKDROP) }.orEmpty()
            .filter { it.name != current && !(busy && it.name == part) }
            .sortedByDescending { it.lastModified() }
            .drop(keep)
            .forEach { it.delete() }
    }

    private fun message(e: Throwable?): String = when {
        e == null -> "The background couldn't be changed."
        e is java.net.UnknownHostException || e is java.net.SocketException || e is java.net.SocketTimeoutException -> "Changing the background needs the internet once, for a small setup. Connect and try again."
        else -> UserErrors.message(e, "The background couldn't be changed on this phone.")
    }

    private companion object {
        const val PART = ".part"
        const val SHORT_SIDE = 1080
        const val FPS = 30f
        const val KEY_FRAME_EVERY_S = 1f
        /** Bits a second at 1080 x 1920: enough that the reel made from it looks as good as one from the video itself. */
        const val BITS = 14_000_000L
    }
}
