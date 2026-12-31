package com.reelcap.app.render

import android.content.ContentValues
import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.common.Effect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import com.reelcap.app.caption.CaptionFonts
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.TimeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Frames a second in a video file, or 0 when it doesn't say. */
internal fun frameRateOf(file: File): Float {
    val ex = android.media.MediaExtractor()
    return try {
        ex.setDataSource(file.absolutePath)
        (0 until ex.trackCount).map { ex.getTrackFormat(it) }
            .firstOrNull { it.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?.let { f ->
                if (!f.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)) 0f
                else try { f.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toFloat() } catch (_: ClassCastException) { f.getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }
            } ?: 0f
    } catch (_: Exception) {
        0f
    } finally {
        ex.release()
    }
}

class ExportFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The finished reel in the gallery. [resolution] is lower than asked when the phone couldn't make that. */
data class Exported(val uri: Uri, val resolution: Resolution)

@Singleton
class ExportPipeline @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    private val fonts: CaptionFonts,
    private val backdrops: Backdrops,
    private val repair: VideoRepair,
) {

    /** Output frame size for a project at [resolution]. Always even. */
    fun outputSize(p: Project, resolution: Resolution): Pair<Int, Int> {
        val short = resolution.shortSide
        // A video of 1088 x 1920 (how some phones save 1080) is a normal upright one too.
        val own = p.frameShape == com.reelcap.app.data.FrameMode.ORIGINAL
        val a = if (own && EncoderSize.sameShape(p.displayWidth, p.displayHeight, 9, 16)) 9f / 16f else p.frameAspect
        val (w, h) = if (a <= 1f) short to (short / a).roundToInt() else (short * a).roundToInt() to short
        return (w / 2 * 2) to (h / 2 * 2)
    }

    fun bitrate(resolution: Resolution, fps: Int): Int {
        val base = when (resolution) { Resolution.P720 -> 6_000_000; Resolution.P1080 -> 12_000_000; Resolution.P2160 -> 35_000_000 }
        return if (fps >= 60) (base * 1.5f).toInt() else base
    }

    fun estimateBytes(p: Project, resolution: Resolution, fps: Int, withAudio: Boolean): Long {
        val bits = bitrate(resolution, fps).toLong() + if (withAudio) 128_000 else 0
        return bits * p.editedDurationMs / 8 / 1000
    }

    /**
     * Renders [p] to an MP4 and saves it to Movies/Edio. What a phone can't do gets another try in a way it can: a video
     * that won't open is read another way or repaired, and a size its encoder refuses becomes the next smaller one.
     */
    suspend fun export(p: Project, onProgress: (Float) -> Unit): Exported {
        // A new background that is still being made comes first, as the longer half of the wait.
        val before = if (backdrops.isMissing(p)) 0.6f else 0f
        if (before > 0f) try {
            backdrops.ensure(p) { onProgress(it * before) }
        } catch (e: com.reelcap.app.data.UserFacingException) {
            throw ExportFailure("${e.message} You can also ${if (backdrops.hasRoom(p)) "turn off \"You in front\" for the scene" else "set Background back to Original"} in the editor.", e)
        }
        return backdrops.pausedFor { exportNow(p) { onProgress(before + it * (1 - before)) } }
    }

    /** The speaker for the scenes of [p] they stand in front of. */
    internal fun cutoutsOf(p: Project, map: com.reelcap.app.data.TimeMap): CutoutFrames? =
        if (com.reelcap.app.caption.Scenes.cutouts(p, map).isEmpty()) null else CutoutFrames(p, map, repo.cutouts(p.id))

    private suspend fun exportNow(p: Project, onProgress: (Float) -> Unit): Exported {
        // The reel is written to the cache, then copied to the gallery: it needs room twice.
        val need = estimateBytes(p, p.export.resolution, p.export.fps, p.audio.keepOriginal) * 2 + 64L * 1024 * 1024
        val free = runCatching { context.cacheDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (free in 1 until need) {
            throw ExportFailure("Not enough storage. This export needs about ${need / (1024 * 1024)} MB free. Free up some space and try again.")
        }
        val out = File(context.cacheDir, "export/${p.id}.mp4").apply { parentFile?.mkdirs(); delete() }
        try {
            var now = p
            var size = p.export.resolution
            var repaired = false
            while (true) {
                try {
                    openAnyWay(context, repo.videoFile(now)) { way ->
                        out.delete()
                        render(now, size, way, out, onProgress)
                    }
                    break
                } catch (e: ExportException) {
                    android.util.Log.w("ReelCapExport", "${size.label}: ${e.errorCodeName}", e)
                    val smaller = if (e.errorCode in ENCODER_ERRORS) Resolution.entries.lastOrNull { it.shortSide < size.shortSide } else null
                    when {
                        smaller != null -> size = smaller
                        !repaired && !e.isAboutWriting && repair.fix(p.id) -> {
                            repaired = true
                            repo.load(p.id)?.let { now = p.copy(width = it.width, height = it.height, rotation = it.rotation, sizeBytes = it.sizeBytes) }
                        }
                        else -> throw e
                    }
                }
            }
            onProgress(1f)
            return Exported(withContext(Dispatchers.IO) { publish(out, p.name) }, size)
        } catch (e: com.reelcap.app.data.UserFacingException) {
            throw ExportFailure(e.message ?: "Export failed.", e)
        } catch (e: ExportException) {
            android.util.Log.e("ReelCapExport", "Export failed: ${e.errorCodeName}", e)
            var root: Throwable = e
            while (root.cause != null && root.cause !== root) root = root.cause!!
            val detail = if (com.reelcap.app.BuildConfig.TEST_TOOLS) "\n\n[debug] ${root.javaClass.simpleName}: ${root.message}" else ""
            // The number says which step stopped, for when someone sends a picture of this.
            throw ExportFailure("${friendly(e)} (Code ${e.errorCode})$detail", e)
        } finally {
            out.delete()
            sfxFile(p).delete()
        }
    }

    /** The source video with the sound effects mixed into its sound, made just for this export. */
    private fun sfxFile(p: Project) = File(context.cacheDir, "export/${p.id}.sfx.mp4")

    /**
     * Mixes the project's sound effects into the voice (or into silence when the voice is off) and
     * writes a copy of the source video with that sound. Effects sit at source times, so cuts and
     * speed changes carry them along with the voice.
     */
    private suspend fun mixSounds(p: Project): File = withContext(Dispatchers.Default) {
        val src = repo.videoFile(p)
        // Long videos use a lower rate, so the whole sound fits in memory.
        val rate = if (p.durationMs > 180_000) 24_000 else 44_100
        val voiceOn = p.audio.keepOriginal && hasAudio(src)
        val base = if (voiceOn) com.reelcap.app.audio.AudioDecoder.decode(src, rate) else FloatArray(0)
        val mix = FloatArray(maxOf(base.size, (p.durationMs * rate / 1000).toInt()))
        System.arraycopy(base, 0, mix, 0, base.size)
        // The voice gets its volume here, clip by clip, so the effects stay at the level picked for them.
        if (voiceOn) {
            val block = rate / 100
            var i = 0
            while (i < base.size) {
                val gain = p.volumeAt(i * 1000L / rate)
                val end = minOf(i + block, base.size)
                if (gain != 1f) for (k in i until end) mix[k] *= gain
                i = end
            }
        }
        val decoded = HashMap<String, FloatArray>()
        for (c in p.sfx) {
            val fx = decoded.getOrPut(c.kind) { decodeSound(c.kind, rate) }
            val at = (c.atMs * rate / 1000).toInt()
            val gain = c.volume * 0.8f
            for (k in fx.indices) {
                val i = at + k
                if (i < 0) continue
                if (i >= mix.size) break
                mix[i] += fx[k] * gain
            }
        }
        // A soft ceiling, so an effect on top of a loud word never clips.
        for (i in mix.indices) {
            val x = mix[i]
            val a = kotlin.math.abs(x)
            if (a > 0.9f) mix[i] = kotlin.math.sign(x) * (0.9f + 0.1f * kotlin.math.tanh((a - 0.9f) / 0.1f))
        }
        val out = sfxFile(p).apply { parentFile?.mkdirs(); delete() }
        AudioReplacer.replace(src, mix, rate, out) {}
        out
    }

    private suspend fun decodeSound(kind: String, rate: Int): FloatArray {
        val file = File(context.cacheDir, "sfx/$kind.m4a")
        if (!file.exists()) withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            context.assets.open(com.reelcap.app.data.SoundEffects.asset(kind)).use { input -> file.outputStream().use { input.copyTo(it) } }
        }
        return runCatching { com.reelcap.app.audio.AudioDecoder.decode(file, rate) }.getOrDefault(FloatArray(0))
    }

    private suspend fun render(p: Project, resolution: Resolution, way: Opening, out: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        // Sound effects are mixed into a copy of the source first; without any, the source is used as is.
        val sourceFile = if (p.sfx.isNotEmpty()) mixSounds(p) else repo.videoFile(p)
        val source = Uri.fromFile(sourceFile)
        val segments = p.keepSegments.ifEmpty { listOf(com.reelcap.app.data.Segment(0, p.durationMs)) }
        val map = TimeMap(segments, p.leadMs, p.tailMs)
        val timeline = CaptionTimeline.of(p, map)

        // With sound effects the voice already has its volume (see mixSounds).
        fun loudness(seg: com.reelcap.app.data.Segment): List<AudioProcessor> {
            val volume = if (p.sfx.isNotEmpty() || !p.audio.keepOriginal) 1f else p.volumeAt((seg.startMs + seg.endMs) / 2)
            return if (kotlin.math.abs(volume - 1f) <= 0.01f) emptyList() else listOf(ChannelMixingAudioProcessor().apply {
                for (ch in 1..2) putChannelMixingMatrix(ChannelMixingMatrix.create(ch, ch).scaleBy(volume))
            })
        }

        val withSound = (p.audio.keepOriginal || p.sfx.isNotEmpty()) && hasAudio(sourceFile)
        val items = segments.map { seg ->
            val mi = MediaItem.Builder()
                .setUri(source)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(seg.startMs).setEndPositionMs(seg.endMs).build(),
                )
                .build()
            // A sped-up or slowed clip: picture and sound change speed together (the voice keeps its pitch).
            val audioProcessors = loudness(seg)
            val (audio, videoFx) = when {
                seg.speed == 1f -> audioProcessors to emptyList<Effect>()
                withSound -> (listOf(SteadySpeed(seg.speed)) + audioProcessors) to listOf<Effect>(androidx.media3.effect.SpeedChangeEffect(seg.speed))
                else -> audioProcessors to listOf<Effect>(androidx.media3.effect.SpeedChangeEffect(seg.speed))
            }
            EditedMediaItem.Builder(mi)
                .setRemoveAudio(!withSound)
                .setEffects(androidx.media3.transformer.Effects(audio, videoFx))
                .build()
        }

        val asked = outputSize(p, resolution)
        val (w, h) = EncoderSize.of(asked.first, asked.second)
        android.util.Log.i("ReelCapExport", "Drawing at ${w}x$h for ${asked.first}x${asked.second}")
        val video = mutableListOf<Effect>()
        val plan = com.reelcap.app.caption.FramePlan(p)
        val follow = plan.follow
        if (plan.plain) {
            // Camera follow works on the whole picture, before it's cropped to the frame, so a wide video can pan.
            // NDC: x right, y up, the picture spans -1..1.
            if (follow != null) {
                val pan = com.reelcap.app.caption.Pan()
                video += MatrixTransformation { us ->
                    follow.at(map.toSource(us / 1000), pan)
                    Matrix().apply {
                        postTranslate(-(2f * pan.cx - 1f), 2f * pan.cy - 1f)
                        if (pan.zoom != 1f) postScale(pan.zoom, pan.zoom)
                    }
                }
            }
            video += Presentation.createForWidthAndHeight(
                w, h,
                if (p.frameShape != com.reelcap.app.data.FrameMode.ORIGINAL || EncoderSize.sameShape(p.displayWidth, p.displayHeight, w, h)) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
            )
        } else {
            // Moved, resized, turned or shown whole: straight from the video's pixels to the frame, so nothing is scaled twice.
            val pose = com.reelcap.app.data.VideoPose()
            val frameAspect = w.toFloat() / h
            val (cw, ch) = com.reelcap.app.data.Framing.cover(plan.videoAspect, frameAspect)
            video += FrameFit(w, h) { us ->
                plan.pose(map.toSource(us / 1000), pose)
                Matrix().apply {
                    postScale(cw * pose.scale * (if (pose.flip) -1f else 1f), ch * pose.scale)
                    if (pose.rotation != 0f) {
                        postScale(frameAspect, 1f)
                        postRotate(-pose.rotation)
                        postScale(1f / frameAspect, 1f)
                    }
                    postTranslate(pose.x * 2f, -pose.y * 2f)
                }
            }
        }
        // Only drop frames when the source is actually faster than the target. The adaptive
        // dropper fails on some GPUs (GL 0x506), so use the fixed-ratio one after Presentation.
        val sourceFps = frameRateOf(repo.videoFile(p))
        if (sourceFps > 0f && p.export.fps < sourceFps - 1f) {
            video += FrameDropEffect.createSimpleFrameDropEffect(sourceFps, p.export.fps.toFloat())
        }
        if (timeline.hasCamera) {
            val cam = com.reelcap.app.caption.Camera()
            val aspect = w.toFloat() / h
            video += MatrixTransformation { us ->
                timeline.camera(us / 1000, cam)
                Matrix().apply {
                    // Matches the preview's TransformOrigin(0.5, 0.4): NDC y is up, 0.4 from top = +0.2.
                    if (cam.scale != 1f) postScale(cam.scale, cam.scale, 0f, 0.2f)
                    if (cam.rotation != 0f) {
                        // Rotate in square units so the tilt doesn't shear a tall frame; NDC turns the other way from the screen.
                        postScale(aspect, 1f)
                        postRotate(-cam.rotation, 0f, 0.2f)
                        postScale(1f / aspect, 1f)
                    }
                    // NDC spans 2 units across, and its y points up.
                    if (cam.dx != 0f || cam.dy != 0f) postTranslate(cam.dx * 2f, -cam.dy * 2f)
                }
            }
        }
        if (!p.grade.isIdentity) {
            // Grade the speaker video only: B-roll, captions and graphics are drawn on top, untouched.
            val m = ColorMath.forMedia3(ColorMath.matrix(p.grade))
            video += androidx.media3.effect.RgbMatrix { _, _ -> m }
        }
        val brolls = com.reelcap.app.data.buildBRolls(p.broll, map)
        val background = if (!plan.mayLeaveGaps) null else {
            val poster = withContext(Dispatchers.IO) { runCatching { android.graphics.BitmapFactory.decodeFile(repo.thumbFile(p.id).absolutePath) }.getOrNull() }
            FrameBackground(p, plan, map, timeline, com.reelcap.app.caption.CanvasPainter(poster))
        }
        val overlay = CaptionOverlay(CaptionRenderer(fonts), timeline, p.style, com.reelcap.app.caption.FramePlan.effects(p), brolls, background, { g -> repo.pictureFile(p.id, g.file) }, { b -> repo.brollFile(p.id, b) }, cutoutsOf(p, map))
        video += OverlayEffect(ImmutableList.of<androidx.media3.effect.TextureOverlay>(overlay))

        // Title cards add time before and after the video: a still black frame for their length (silent),
        // with the card itself drawn on top by the overlay, exactly as in the preview.
        val cards = p.leadMs > 0 || p.tailMs > 0
        val sequence = if (!cards) items else {
            val frame = blackFrame(w, h)
            val rate = maxOf(p.export.fps, sourceFps.roundToInt())
            fun card(ms: Long) = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(Uri.fromFile(frame)).setMimeType(MimeTypes.IMAGE_PNG).setImageDurationMs(ms).build(),
            ).setFrameRate(rate).build()
            buildList {
                if (p.leadMs > 0) add(card(p.leadMs))
                addAll(items)
                if (p.tailMs > 0) add(card(p.tailMs))
            }
        }
        val composition = Composition.Builder(EditedMediaItemSequence(sequence))
            .setEffects(androidx.media3.transformer.Effects(emptyList(), video))
            // An HDR video becomes a normal one: captions and colours can't be drawn onto HDR, and the export stopped there.
            .setHdrMode(way.hdr)
            .apply { if (cards && withSound) experimentalSetForceAudioTrack(true) }
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate(resolution, p.export.fps)).build())
            .setEnableFallback(true)
            .build()

        val done = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .withAnyDecoder(context, way.software)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
            .setMaxDelayBetweenMuxerSamplesMs(MAX_WAIT_MS)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    done.complete(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(exportException)
                }
            })
            .build()
        transformer.start(composition, out.absolutePath)
        coroutineScope {
            val poller = launch {
                val holder = ProgressHolder()
                while (isActive) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f * 0.97f)
                    delay(200)
                }
            }
            try {
                done.await()
            } catch (c: CancellationException) {
                transformer.cancel()
                throw c
            } finally {
                poller.cancel()
            }
        }
    }

    /** A black still the size of the frame, for the time a title card is on screen. */
    private fun blackFrame(w: Int, h: Int): File {
        val f = File(context.cacheDir, "export/card_${w}x$h.png")
        if (f.length() > 0) return f
        f.parentFile?.mkdirs()
        val bmp = android.graphics.Bitmap.createBitmap((w / 2).coerceAtLeast(2), (h / 2).coerceAtLeast(2), android.graphics.Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.BLACK)
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return f
    }

    /** Puts the video into a frame of [w] x [h] the way [at] says, for each moment. */
    private class FrameFit(private val w: Int, private val h: Int, private val at: (Long) -> Matrix) : MatrixTransformation {
        override fun configure(inputWidth: Int, inputHeight: Int) = androidx.media3.common.util.Size(w, h)
        override fun getMatrix(presentationTimeUs: Long): Matrix = at(presentationTimeUs)
    }

    /**
     * One clip's sound at its own [speed], with the voice at its natural pitch, as the preview plays it.
     *
     * Media3's own linked speed effect isn't used: it counts the speed from the start of the whole video, not of the
     * clip, so any clip but the first got times from the past and the export stopped dead. It also raised the pitch.
     */
    private class SteadySpeed(
        private val speed: Float,
        private val sonic: SonicAudioProcessor = SonicAudioProcessor().apply { setSpeed(speed) },
    ) : AudioProcessor by sonic {
        // Always the same answer, so the picture and the sound of the next clip start together.
        override fun getDurationAfterProcessorApplied(durationUs: Long): Long = (durationUs / speed.toDouble()).toLong()
    }

    private fun hasAudio(file: File): Boolean {
        val ex = android.media.MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        } catch (_: Exception) {
            true
        } finally {
            ex.release()
        }
    }

    private fun publish(file: File, name: String): Uri {
        val resolver = context.contentResolver
        val display = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "Edio" }.take(60) + " " + System.currentTimeMillis() / 1000 + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, display)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Edio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Edio").apply { mkdirs() }
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, File(dir, display).absolutePath)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw ExportFailure("Couldn't save to your gallery.")
        try {
            resolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 16) } }
                ?: throw ExportFailure("Couldn't save to your gallery.")
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
        return uri
    }

    private fun friendly(e: ExportException): String = if (com.reelcap.app.data.UserErrors.isNoSpace(e)) {
        "Your phone ran out of storage while exporting. Free up some space and try again."
    } else when (e.errorCode) {
        in ENCODER_ERRORS -> "Your phone's video encoder couldn't handle these settings. Try 1080p or 30 fps."
        ExportException.ERROR_CODE_DECODER_INIT_FAILED, ExportException.ERROR_CODE_DECODING_FAILED,
        ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "This video's format couldn't be decoded on this phone."
        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND, ExportException.ERROR_CODE_IO_NO_PERMISSION -> "The source video is missing. Re-import it and try again."
        ExportException.ERROR_CODE_MUXING_TIMEOUT -> "Your phone got stuck while exporting. Close other apps and try again, or choose a lower resolution."
        else -> "Export failed. Try again, or choose a lower resolution."
    }

    internal companion object {
        /** How long the export may go without writing anything before it gives up: a busy phone can need a while. */
        const val MAX_WAIT_MS = 60_000L

        val ENCODER_ERRORS = setOf(
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
            ExportException.ERROR_CODE_ENCODING_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
        )
    }
}
