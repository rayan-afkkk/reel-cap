package com.reelcap.app.render

import android.content.Context
import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.util.Clock
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The phone's own decoders in software come first: slower than its video chip, but they take videos that the chip chokes on. */
private val softwareFirst = MediaCodecSelector { mime, secure, tunneling ->
    MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).sortedBy { if (it.softwareOnly) 0 else 1 }
}

/**
 * A player for videos on the phone itself.
 *
 * It reads up to 8 seconds or [megabytes] ahead. The usual choice is 50 seconds, up to 140 MB: meant for the internet, and
 * enough to slow the whole app down with a long video open. And when the phone's first decoder won't take a video (too
 * big, a rare kind, or busy), the next one gets a try: without that, such a video didn't play at all. A decoder that takes
 * a video and then stops in it isn't covered by that: from when [software] is true, the ones in software come first.
 */
internal fun localPlayer(context: Context, megabytes: Int, software: () -> Boolean = { false }): ExoPlayer.Builder =
    ExoPlayer.Builder(
        context,
        DefaultRenderersFactory(context).setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                (if (software()) softwareFirst else MediaCodecSelector.DEFAULT).getDecoderInfos(mime, secure, tunneling)
            },
    ).setLoadControl(
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 8_000, 200, 400)
            .setTargetBufferBytes(megabytes shl 20)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build(),
    )

/** One way to read a video that is written again. [hdr]: how the extra brightness of an HDR one is taken out. */
internal data class Opening(val hdr: Int = Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL, val software: Boolean = false)

/** The same second try for everything that is written: exports, joined clips, the light copy. */
internal fun Transformer.Builder.withAnyDecoder(context: Context, software: Boolean = false): Transformer.Builder = setAssetLoaderFactory(
    DefaultAssetLoaderFactory(
        context,
        DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true)
            .setMediaCodecSelector(if (software) softwareFirst else MediaCodecSelector.DEFAULT)
            .build(),
        Clock.DEFAULT,
    ),
)

/** What went wrong lies in the file that is written (or its encoder): reading the video another way won't help. */
internal val ExportException.isAboutWriting: Boolean
    get() = errorCode in ExportPipeline.ENCODER_ERRORS || errorCode == ExportException.ERROR_CODE_MUXING_FAILED ||
        errorCode == ExportException.ERROR_CODE_MUXING_TIMEOUT || errorCode == ExportException.ERROR_CODE_MUXING_APPEND ||
        com.reelcap.app.data.UserErrors.isNoSpace(this)

private val DECODER_ERRORS = setOf(
    ExportException.ERROR_CODE_DECODER_INIT_FAILED, ExportException.ERROR_CODE_DECODING_FAILED, ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
)

/** The next way to try after [now] failed with [e], or null when there is none left. */
internal fun nextOpening(now: Opening, e: ExportException, hdrVideo: Boolean): Opening? = nextOpening(now, e.isAboutWriting, e.errorCode in DECODER_ERRORS, hdrVideo, Build.VERSION.SDK_INT)

internal fun nextOpening(now: Opening, aboutWriting: Boolean, aboutDecoder: Boolean, hdrVideo: Boolean, sdk: Int): Opening? {
    if (aboutWriting) return null
    if (aboutDecoder && !now.software) return now.copy(software = true)
    if (!hdrVideo) return null
    // Not every phone can do each of these. The last one takes the numbers as they are: paler, but it is a video.
    val ways = listOfNotNull(
        Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL,
        Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC.takeIf { sdk >= 31 },
        Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR.takeIf { sdk >= 29 },
    )
    return ways.getOrNull(ways.indexOf(now.hdr) + 1)?.let { Opening(it) }
}

/** Runs [work] on [video], and again in another way each time the phone couldn't read it, until one works. */
internal suspend fun <T> openAnyWay(context: Context, video: File, work: suspend (Opening) -> T): T {
    var way = Opening()
    var hdr: Boolean? = null
    while (true) {
        try {
            return work(way)
        } catch (e: ExportException) {
            // Something in it already said what to do: reading the video another way won't change that.
            generateSequence<Throwable>(e) { it.cause }.take(8).firstOrNull { it is com.reelcap.app.data.UserFacingException }?.let { throw it }
            val isHdr = hdr ?: withContext(Dispatchers.IO) { isHdr(context, video) }.also { hdr = it }
            val next = nextOpening(way, e, isHdr) ?: throw e
            android.util.Log.w("EdioVideo", "${video.name}: ${e.errorCodeName} with $way (hdr $isHdr), now $next: ${e.cause.toString().lineSequence().first().take(200)}")
            way = next
        }
    }
}

/** Recorded with more brightness and colour than a normal video, as iPhones and many newer Android phones do. */
internal fun isHdr(context: Context, video: File): Boolean {
    val ex = MediaExtractorCompat(context)
    return try {
        ex.setDataSource(video.absolutePath)
        (0 until ex.trackCount).map { ex.getTrackFormat(it) }.any { f ->
            f.containsKey(MediaFormat.KEY_COLOR_TRANSFER) &&
                f.getInteger(MediaFormat.KEY_COLOR_TRANSFER).let { it == MediaFormat.COLOR_TRANSFER_HLG || it == MediaFormat.COLOR_TRANSFER_ST2084 }
        }
    } catch (_: Exception) {
        false
    } finally {
        ex.release()
    }
}
