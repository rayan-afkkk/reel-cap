package com.reelcap.app.render

import android.content.Context
import androidx.media3.common.Effect
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.caption.Scenes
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
import kotlin.math.roundToInt

/**
 * Cuts the person out of the video, on the phone, in the background. For [Project.backdropSpans] the video is made again
 * with something else behind them: the one as filmed stays, the new one lies next to it ([ProjectRepository.backdropFile])
 * and is what the editor, the export and saved pictures use as soon as it is there. For scenes the person stands in front
 * of they are kept on their own ([ProjectRepository.cutouts]). What is missing (the app was closed halfway, a clip was
 * added) is simply made again.
 */
@Singleton
class Backdrops @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    private val previewCopy: PreviewCopy,
    @AppScope private val scope: CoroutineScope,
) {
    /** How far the work on a project is, or why it couldn't be done. [cutting]: for a scene, not for a background. */
    data class Now(val progress: Float, val setup: Boolean = false, val error: String? = null, val cutting: Boolean = false)

    /** One file to make: the video with new backgrounds, or the person alone in [range] (SOURCE ms). */
    private class Step(val file: File, val range: LongRange? = null, val weight: Float)

    private class Making(@Volatile var project: Project) {
        @Volatile var step: Step? = null
        lateinit var job: Deferred<Unit>
    }

    private val making = ConcurrentHashMap<String, Making>()
    private val oneAtATime = Mutex()
    private val giveWay = GiveWay()
    /** What went wrong, by file: not tried again by itself, or it would go on for ever. */
    private val failed = ConcurrentHashMap<String, Throwable>()

    private val _now = MutableStateFlow<Map<String, Now>>(emptyMap())
    /** By project; one with nothing to do or say isn't in it. */
    val now: StateFlow<Map<String, Now>> = _now.asStateFlow()

    private val _made = MutableStateFlow(0)
    /** Goes up each time a file is finished. */
    val made: StateFlow<Int> = _made.asStateFlow()

    private fun show(id: String, now: Now?) = _now.update { if (now == null) it - id else it + (id to now) }

    /** What [p] asks for and isn't there yet. The person for scenes first: that is the shorter work. */
    private fun steps(p: Project): List<Step> {
        if (p.durationMs <= 0) return emptyList()
        val need = Scenes.cutouts(p)
        val room = repo.backdropFile(p)?.takeIf { it.length() == 0L }
        if (need.isEmpty() && room == null) return emptyList()
        val source = repo.sourceFile(p.id)
        if (!source.exists()) return emptyList()
        val have = if (need.isEmpty()) emptyList() else repo.cutouts(p.id)
        return need.filter { n -> have.none { (r, _) -> n.first >= r.first && n.last <= r.last } }.map { n ->
            val range = CutoutFiles.padded(n, p.durationMs)
            Step(File(repo.dir(p.id), CutoutFiles.name(source.length(), range)), range, (range.last - range.first).toFloat())
        } + listOfNotNull(room?.let { f -> Step(f, weight = p.durationMs * 0.3f + p.backdropSpans().sumOf { it.toMs - it.fromMs }) })
    }

    /** [p] asks for a background or a cut-out that isn't there yet. */
    fun isMissing(p: Project): Boolean = steps(p).isNotEmpty()

    /** The video of [p] is there with the backgrounds it asks for, or it asks for none. */
    fun hasRoom(p: Project): Boolean = repo.backdropFile(p)?.let { it.length() > 0 } != false

    /** Brings the files in line with what [p] asks for, in the background. Cheap to call after every edit. */
    fun follow(p: Project) {
        val idle = making[p.id] == null && p.id !in _now.value
        if (idle && p.backdropSpans().isEmpty() && p.graphics.none { it.front }) return
        val steps = steps(p)
        if (steps.isEmpty()) {
            synchronized(making) { making.remove(p.id)?.job?.cancel() }
            show(p.id, null)
            return
        }
        if (steps.all { failed.containsKey(it.file.path) }) {
            synchronized(making) { making.remove(p.id)?.job?.cancel() }
            show(p.id, broken(steps.first()))
            return
        }
        start(p, steps, wait = 500)
    }

    fun retry(p: Project) {
        steps(p).forEach { failed.remove(it.file.path) }
        follow(p)
    }

    /** Waits until everything [p] asks for is there. Throws when that can't be done. */
    suspend fun ensure(p: Project, onProgress: (Float) -> Unit) {
        steps(p).forEach { failed.remove(it.file.path) }
        repeat(3) {
            val steps = steps(p)
            if (steps.isEmpty()) return
            steps.firstOrNull { failed.containsKey(it.file.path) }?.let { throw UserFacingException(message(it), failed[it.file.path]) }
            val job = start(p, steps, wait = 0)
            coroutineScope {
                val watch = launch { _now.collect { all -> all[p.id]?.let { onProgress(it.progress) } } }
                try {
                    job.join()
                } finally {
                    watch.cancel()
                }
            }
        }
        val left = steps(p).firstOrNull() ?: return
        throw UserFacingException(message(left), failed[left.file.path])
    }

    /** Runs [work] (an export, joining clips) with the phone's video chip to itself. */
    suspend fun <T> pausedFor(work: suspend () -> T): T = giveWay.first { previewCopy.pausedFor(work) }

    private fun start(p: Project, steps: List<Step>, wait: Long): Deferred<Unit> = synchronized(making) {
        val now = making[p.id]
        if (now != null && now.job.isActive) {
            val at = now.step
            // It goes on with whatever is left when it is done with this one.
            if (at == null || steps.any { it.file == at.file }) { now.project = p; return now.job }
            now.job.cancel()
        }
        show(p.id, Now(0f, setup = !PersonModel.isReady(context), cutting = steps.first().range != null))
        val m = Making(p)
        // Lazy, so that it is written down before it can be finished.
        m.job = scope.async(start = CoroutineStart.LAZY) {
            // Trying one colour after the other shouldn't start each of them.
            delay(wait)
            oneAtATime.withLock { work(p.id, m) }
        }
        making[p.id] = m
        m.job.start()
        m.job
    }

    /** Makes one file after the other until nothing is left. */
    private suspend fun work(id: String, m: Making) {
        var done = 0f
        while (true) {
            val (p, step, share) = synchronized(making) {
                val left = steps(m.project)
                val next = left.firstOrNull { !failed.containsKey(it.file.path) }
                if (next == null) {
                    if (making[id] === m) making.remove(id)
                    show(id, left.firstOrNull()?.let(::broken))
                    return
                }
                m.step = next
                Triple(m.project, next, next.weight / (done + left.sumOf { it.weight.toDouble() }.toFloat()))
            }
            val before = if (done == 0f) 0f else (done * share / step.weight).coerceIn(0f, 1f)
            giveWay.run { make(p, step) { f, setup -> show(id, Now(before + share * f, setup, cutting = step.range != null)) } }
            done += step.weight
        }
    }

    private fun broken(step: Step) = Now(0f, error = message(step), cutting = step.range != null)

    private suspend fun make(p: Project, step: Step, onProgress: (Float, Boolean) -> Unit) {
        val file = step.file
        val part = File(file.path.substringBeforeLast('.') + PART)
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            if (file.length() > 0) return
            var from = 0f
            if (!PersonModel.isReady(context)) {
                from = 0.2f
                PersonModel.ensure(context) { onProgress(it * from, true) }
            }
            withContext(Dispatchers.IO) { tidy(p, keep = 1) }
            val space = (step.range?.let { (it.last - it.first) * CUT_BITS / 8 / 1000 } ?: (p.durationMs * BITS / 8 / 1000)) + 200L * 1024 * 1024
            if ((file.parentFile?.usableSpace ?: 0L) in 1 until space) {
                throw UserFacingException("Your phone needs about ${com.reelcap.app.util.Format.bytes(space)} free for this. Free up some space and try again.")
            }
            onProgress(from, false)
            previewCopy.pausedFor {
                val finder = withContext(Dispatchers.IO) { PersonFinder(PersonModel.file(context)) }
                try {
                    val show = { f: Float -> onProgress(from + f * (1 - from), false) }
                    if (step.range != null) cutOut(p, step.range, finder, part, show) else encode(p, finder, part, show)
                } finally {
                    finder.close()
                }
            }
            withContext(Dispatchers.IO) {
                if (step.range == null) checkLength(part, p.durationMs)
                if (!repo.dir(p.id).exists()) return@withContext
                if (!part.renameTo(file)) throw IOException("Couldn't keep the new video")
            }
            val took = android.os.SystemClock.elapsedRealtime() - started
            val what = if (step.range != null) "scene" else p.backdropSpans().joinToString("+") { it.backdrop.kind.name.lowercase() }
            android.util.Log.i("EdioBackdrop", "$what for ${(step.range?.let { it.last - it.first } ?: p.durationMs) / 100 / 10f} s ready in $took ms, ${file.length() / 1024} KB")
            Analytics.timing(if (step.range != null) "Cut out for a scene" else "Background change", took)
            Analytics.event(if (step.range != null) "cutout_made" else "background_made", what.take(40))
            _made.value++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("EdioBackdrop", "No ${if (step.range != null) "cut-out" else "new background"}", e)
            Analytics.error(e, if (step.range != null) "cut-out" else "background")
            failed[file.path] = e
        } finally {
            part.delete()
        }
    }

    /** The size the video is worked on at, with the shorter side no longer than [short], and the steps that bring it there. */
    private suspend fun sized(p: Project, short: Int): Pair<Pair<Int, Int>, List<Effect>> {
        val fps = withContext(Dispatchers.IO) { frameRateOf(repo.sourceFile(p.id)) }
        val scale = minOf(1f, short.toFloat() / minOf(p.displayWidth, p.displayHeight))
        val size = EncoderSize.of(((p.displayWidth * scale).toInt() / 2 * 2).coerceAtLeast(2), ((p.displayHeight * scale).toInt() / 2 * 2).coerceAtLeast(2))
        return size to buildList {
            add(Presentation.createForWidthAndHeight(size.first, size.second, Presentation.LAYOUT_STRETCH_TO_FIT))
            if (fps > FPS + 10) add(FrameDropEffect.createSimpleFrameDropEffect(fps, FPS))
        }
    }

    /**
     * Looks at some moments of each of [ranges] before the work starts, to know what stands still there and whether it
     * goes with the person. Helps against flicker; when it doesn't work out, the work is done without.
     */
    private suspend fun lookOver(p: Project, finder: PersonFinder, ranges: List<LongRange>, part: File): List<StillParts?> {
        val each = (40 / ranges.size).coerceIn(5, 10)
        val seen = ranges.map { java.util.Collections.synchronizedList(mutableListOf<PersonLook>()) }
        val scratch = File(part.path + "0")
        try {
            val (size, _) = sized(p, CUT_SIDE)
            val aspect = p.displayWidth.toFloat() / p.displayHeight.coerceAtLeast(1)
            val small = small(size)
            val stretches = ranges.flatMapIndexed { i, r ->
                val long = r.last - r.first
                if (long < 700) emptyList() else List(each) { k ->
                    val at = r.first + ((k + 0.5f) / each * long).toLong()
                    Stretch(at, minOf(at + 130, r.last), listOf(Presentation.createForWidthAndHeight(size.first, size.second, Presentation.LAYOUT_STRETCH_TO_FIT), LookEffect(finder, aspect, seen[i]), small))
                }
            }
            if (stretches.isEmpty()) return ranges.map { null }
            runThrough(context, repo.sourceFile(p.id), scratch, stretches) {}
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("EdioBackdrop", "Couldn't look the video over", e)
        } finally {
            scratch.delete()
        }
        val (w, h) = PersonMask.blocks(p.displayWidth.toFloat() / p.displayHeight.coerceAtLeast(1))
        return withContext(Dispatchers.Default) { seen.map { s -> StillParts.of(w, h, synchronized(s) { s.toList() }.filter { it.person.size == w * h }) } }
    }

    /** What is written along the way when only the looks count: as little as a phone's encoder takes. */
    private fun small(size: Pair<Int, Int>): Effect {
        val k = 240f / minOf(size.first, size.second)
        return Presentation.createForWidthAndHeight((size.first * k / 16).roundToInt() * 16, (size.second * k / 16).roundToInt() * 16, Presentation.LAYOUT_STRETCH_TO_FIT)
    }

    private suspend fun cutOut(p: Project, range: LongRange, finder: PersonFinder, out: File, onProgress: (Float) -> Unit) {
        val still = lookOver(p, finder, listOf(range), out).first()
        onProgress(0.15f)
        val (size, steps) = sized(p, CUT_SIDE)
        val count = PersonCount()
        val writer = CutoutWriter(out, range.first)
        val scratch = File(out.path + "0")
        try {
            runThrough(context, repo.sourceFile(p.id), scratch, listOf(Stretch(range.first, range.last, steps + CutoutEffect(finder, still, count, writer) + small(size)))) { onProgress(0.15f + it * 0.85f) }
            withContext(Dispatchers.IO) { writer.finish() }
            android.util.Log.i("EdioCutout", "${writer.frames} frames from ${writer.firstMs} to ${writer.lastMs} ms for ${range.first} to ${range.last}")
        } finally {
            writer.release()
            scratch.delete()
        }
        if (count.nobody) throw UserFacingException("Edio couldn't find a person in the part of the video under that scene, so there's nobody to put in front of it.")
    }

    private suspend fun encode(p: Project, finder: PersonFinder, out: File, onProgress: (Float) -> Unit) {
        val spans = p.backdropSpans()
        if (spans.isEmpty()) return
        val still = lookOver(p, finder, spans.map { it.fromMs..it.toMs }, out)
        onProgress(0.08f)
        val (size, steps) = sized(p, SHORT_SIDE)
        val (w, h) = size
        val count = PersonCount()
        val room = PersonEffect(finder, spans.mapIndexed { i, s -> PersonPart(s, still[i]) }, { b -> b.file.takeIf { it.isNotEmpty() }?.let { repo.pictureFile(p.id, it) } }, count)
        val bits = (BITS * w * h / (SHORT_SIDE * SHORT_SIDE * 16L / 9)).toInt().coerceIn(3_000_000, BITS.toInt())
        rewriteVideo(context, repo.sourceFile(p.id), out, steps + room, bits, KEY_FRAME_EVERY_S) { onProgress(0.08f + it * 0.92f) }
        // Only a wall with the new background over it would be left of a video with nobody in it.
        if (count.nobody) throw UserFacingException("Edio couldn't find a person in this ${if (spans.first().let { it.fromMs <= 0 && it.toMs >= p.durationMs }) "video" else "part of the video"}, so there's nobody to put in front of a new background.")
    }

    /** Drops the files made for other backgrounds and scenes, but for the last [keep]: going back to those is then done at once. */
    fun tidy(p: Project, keep: Int = 0) {
        val current = repo.backdropFile(p)?.name
        val busy = making[p.id]?.takeIf { it.job.isActive }?.step?.file?.name?.substringBeforeLast('.')
        fun old(prefix: String, used: (File) -> Boolean, keep: Int) = repo.dir(p.id).listFiles { f -> f.name.startsWith(prefix) }.orEmpty()
            .filter { !used(it) && !(busy != null && it.name.startsWith(busy)) }
            .sortedByDescending { it.lastModified() }
            .drop(keep)
            .forEach { it.delete() }
        old(ProjectRepository.BACKDROP, { it.name == current }, keep)
        val need = Scenes.cutouts(p)
        val bytes = repo.sourceFile(p.id).length()
        old(CutoutFiles.PREFIX, { f -> CutoutFiles.range(f.name, bytes)?.let { r -> need.any { it.first >= r.first && it.last <= r.last } } == true }, keep * 4)
    }

    private fun message(step: Step): String {
        val e = failed[step.file.path]
        val scene = step.range != null
        return when {
            e == null -> if (scene) "You couldn't be put in front of the scene." else "The background couldn't be changed."
            e is java.net.UnknownHostException || e is java.net.SocketException || e is java.net.SocketTimeoutException -> "Cutting you out needs the internet once, for a small setup. Connect and try again."
            else -> UserErrors.message(e, if (scene) "Cutting you out for a scene didn't work on this phone." else "The background couldn't be changed on this phone.")
        }
    }

    private companion object {
        const val PART = ".part"
        const val SHORT_SIDE = 1080
        /** Somebody in front of a scene is smaller than the video. */
        const val CUT_SIDE = 720
        const val FPS = 30f
        const val KEY_FRAME_EVERY_S = 1f
        /** Bits a second at 1080 x 1920: enough that the reel made from it looks as good as one from the video itself. */
        const val BITS = 14_000_000L
        const val CUT_BITS = 24_000_000L
    }
}
