package com.reelcap.app.render

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A stretch of a video, and what its picture is put through. */
internal class Stretch(val fromMs: Long, val toMs: Long, val effects: List<Effect>)

/**
 * Writes all of [source] again into [out], its picture put through [effects] and its sound as it is. Times stay the
 * same, so every cut of the project fits the new file too.
 */
internal suspend fun rewriteVideo(
    context: Context, source: File, out: File, effects: List<Effect>, bitrate: Int, keyFrameEveryS: Float, onProgress: (Float) -> Unit,
) = openAnyWay(context, source) { way ->
    out.delete()
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
        .setEffects(androidx.media3.transformer.Effects(emptyList(), effects))
        .build()
    rewriteVideo(context, listOf(item), out, bitrate, keyFrameEveryS, way, onProgress)
}

/**
 * Puts only the picture of the [stretches] of [source] through their effects, one stretch after the other. In each of
 * them time starts at 0. What is written to [out] on the way is of no use to anybody.
 */
internal suspend fun runThrough(context: Context, source: File, out: File, stretches: List<Stretch>, onProgress: (Float) -> Unit) = openAnyWay(context, source) { way ->
    out.delete()
    val items = stretches.map { s ->
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.fromMs).setEndPositionMs(s.toMs).build()
        EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(source)).setClippingConfiguration(clip).build())
            .setRemoveAudio(true)
            .setEffects(androidx.media3.transformer.Effects(emptyList(), s.effects))
            .build()
    }
    rewriteVideo(context, items, out, 400_000, 2f, way, onProgress)
}

private suspend fun rewriteVideo(
    context: Context, items: List<EditedMediaItem>, out: File, bitrate: Int, keyFrameEveryS: Float, way: Opening, onProgress: (Float) -> Unit,
) = withContext(Dispatchers.Main) {
    val composition = Composition.Builder(EditedMediaItemSequence(items))
        .setHdrMode(way.hdr)
        .build()
    val encoders = DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).setiFrameIntervalSeconds(keyFrameEveryS).build())
        .setEnableFallback(true)
        .build()
    val done = CompletableDeferred<Unit>()
    val transformer = Transformer.Builder(context)
        .withAnyDecoder(context, way.software)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .setEncoderFactory(encoders)
        .setMaxDelayBetweenMuxerSamplesMs(ExportPipeline.MAX_WAIT_MS)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { done.completeExceptionally(exportException) }
        })
        .build()
    transformer.start(composition, out.absolutePath)
    coroutineScope {
        val poller = launch {
            val holder = ProgressHolder()
            while (isActive) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                delay(300)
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

/** Throws unless [file] is about as long as the video it was made from: one that is cut short would lose the end of the reel. */
internal fun checkLength(file: File, durationMs: Long) {
    val r = MediaMetadataRetriever()
    val ms = try {
        r.setDataSource(file.absolutePath)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } finally {
        runCatching { r.release() }
    }
    if (kotlin.math.abs(ms - durationMs) > 700 + durationMs / 100) throw IllegalStateException("the new file is $ms ms, the video $durationMs ms")
}
