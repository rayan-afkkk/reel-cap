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

class ExportFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

@Singleton
class ExportPipeline @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    private val fonts: CaptionFonts,
) {

    /** Output frame size for a project at [resolution]. Always even. */
    fun outputSize(p: Project, resolution: Resolution): Pair<Int, Int> {
        val short = resolution.shortSide
        val (w, h) = if (p.fillsVertical) {
            short to (short * 16f / 9f).roundToInt()
        } else {
            val vw = p.displayWidth.coerceAtLeast(1).toFloat()
            val vh = p.displayHeight.coerceAtLeast(1).toFloat()
            if (vw <= vh) short to (short * vh / vw).roundToInt() else (short * vw / vh).roundToInt() to short
        }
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
     * Renders [p] to an MP4 and saves it to Movies/ReelCap. Returns the MediaStore uri.
     * Falls back to 1080p once if the device encoder refuses the requested size.
     */
    suspend fun export(p: Project, onProgress: (Float) -> Unit): Uri {
        // The reel is written to the cache, then copied to the gallery: it needs room twice.
        val need = estimateBytes(p, p.export.resolution, p.export.fps, p.audio.keepOriginal) * 2 + 64L * 1024 * 1024
        val free = runCatching { context.cacheDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (free in 1 until need) {
            throw ExportFailure("Not enough storage. This export needs about ${need / (1024 * 1024)} MB free. Free up some space and try again.")
        }
        val out = File(context.cacheDir, "export/${p.id}.mp4").apply { parentFile?.mkdirs(); delete() }
        try {
            try {
                render(p, p.export.resolution, out, onProgress)
            } catch (e: ExportException) {
                if (p.export.resolution == Resolution.P2160 && e.errorCode in ENCODER_ERRORS) {
                    out.delete()
                    render(p, Resolution.P1080, out, onProgress)
                } else throw e
            }
            onProgress(1f)
            return withContext(Dispatchers.IO) { publish(out, p.name) }
        } catch (e: ExportException) {
            android.util.Log.e("ReelCapExport", "Export failed: ${e.errorCodeName}", e)
            var root: Throwable = e
            while (root.cause != null && root.cause !== root) root = root.cause!!
            val detail = if (com.reelcap.app.BuildConfig.TEST_TOOLS) "\n\n[debug] ${root.javaClass.simpleName}: ${root.message}" else ""
            throw ExportFailure(friendly(e) + detail, e)
        } finally {
            out.delete()
        }
    }

    private suspend fun render(p: Project, resolution: Resolution, out: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        val source = Uri.fromFile(repo.sourceFile(p.id))
        val segments = p.keepSegments.ifEmpty { listOf(com.reelcap.app.data.Segment(0, p.durationMs)) }
        val map = TimeMap(segments, p.leadMs, p.tailMs)
        val timeline = CaptionTimeline.build(p.groups, p.zooms, map, p.style.uppercase, romanize = false, graphics = p.graphics, punchCuts = p.effects.punchCuts, viral = p.effects.viral, intro = p.intro, outro = p.outro)

        val audioProcessors = mutableListOf<AudioProcessor>()
        val volume = p.audio.volume
        if (p.audio.keepOriginal && kotlin.math.abs(volume - 1f) > 0.01f) {
            audioProcessors += ChannelMixingAudioProcessor().apply {
                for (ch in 1..2) putChannelMixingMatrix(ChannelMixingMatrix.create(ch, ch).scaleBy(volume))
            }
        }

        val withSound = p.audio.keepOriginal && hasAudio(repo.sourceFile(p.id))
        val items = segments.map { seg ->
            val mi = MediaItem.Builder()
                .setUri(source)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(seg.startMs).setEndPositionMs(seg.endMs).build(),
                )
                .build()
            // A sped-up or slowed clip: picture and sound change speed together (the voice keeps its pitch).
            val (audio, videoFx) = when {
                seg.speed == 1f -> audioProcessors.toList() to emptyList<Effect>()
                withSound -> {
                    val linked = androidx.media3.transformer.Effects.createExperimentalSpeedChangingEffect(ConstantSpeed(seg.speed))
                    (listOf(linked.first) + audioProcessors) to listOf(linked.second)
                }
                else -> audioProcessors.toList() to listOf<Effect>(androidx.media3.effect.SpeedChangeEffect(seg.speed))
            }
            EditedMediaItem.Builder(mi)
                .setRemoveAudio(!withSound)
                .setEffects(androidx.media3.transformer.Effects(audio, videoFx))
                .build()
        }

        val (w, h) = outputSize(p, resolution)
        val video = mutableListOf<Effect>()
        // Camera follow works on the whole picture, before it's cropped to the frame, so a wide video can pan.
        val follow = com.reelcap.app.caption.followPathFor(p)
        if (follow != null) {
            val pan = com.reelcap.app.caption.Pan()
            video += MatrixTransformation { us ->
                follow.at(map.toSource(us / 1000), pan)
                Matrix().apply {
                    // NDC: x right, y up, the frame spans -1..1.
                    postTranslate(-(2f * pan.cx - 1f), 2f * pan.cy - 1f)
                    if (pan.zoom != 1f) postScale(pan.zoom, pan.zoom)
                }
            }
        }
        video += Presentation.createForWidthAndHeight(
            w, h, if (p.fillsVertical) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT,
        )
        // Only drop frames when the source is actually faster than the target. The adaptive
        // dropper fails on some GPUs (GL 0x506), so use the fixed-ratio one after Presentation.
        val sourceFps = sourceFrameRate(repo.sourceFile(p.id))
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
        val overlay = CaptionOverlay(CaptionRenderer(fonts), timeline, p.style, p.effects, brolls) { b -> repo.brollFile(p.id, b) }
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
            .apply { if (cards && withSound) experimentalSetForceAudioTrack(true) }
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate(resolution, p.export.fps)).build())
            .setEnableFallback(true)
            .build()

        val done = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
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

    private class ConstantSpeed(private val speed: Float) : androidx.media3.common.audio.SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = androidx.media3.common.C.TIME_UNSET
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

    private fun sourceFrameRate(file: File): Float {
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
        else -> "Export failed (${e.errorCodeName}). Try again, or lower the resolution."
    }

    private companion object {
        val ENCODER_ERRORS = setOf(
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
            ExportException.ERROR_CODE_ENCODING_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
        )
    }
}
