package com.reelcap.app.render

import androidx.media3.common.MimeTypes
import androidx.media3.transformer.EncoderUtil
import kotlin.math.abs

/**
 * The size this phone's video encoder will really write. Many only take sizes in steps of 16, so 1080 becomes 1088, and
 * Media3 fills the difference with thin black edges: a video drawn at the encoder's own size has none.
 */
object EncoderSize {
    fun of(width: Int, height: Int): Pair<Int, Int> = runCatching {
        // Upright videos are encoded lying down, with a note to turn them.
        val long = maxOf(width, height)
        val short = minOf(width, height)
        val sizes = EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H264)
            .mapNotNull { EncoderUtil.getSupportedResolution(it, MimeTypes.VIDEO_H264, long, short) }
            .map { it.width to it.height }
        val (l, s) = nearest(long, short, sizes)
        if (width >= height) l to s else s to l
    }.getOrDefault(width to height)

    /** The closest of [sizes]. One far off means the phone can't do this size at all: that is Media3's to sort out. */
    fun nearest(long: Int, short: Int, sizes: List<Pair<Int, Int>>): Pair<Int, Int> =
        sizes.filter { (l, s) -> abs(l - long) < 32 && abs(s - short) < 32 }
            .minByOrNull { (l, s) -> abs(l - long) + abs(s - short) } ?: (long to short)

    /** Nearly the same shape: filling the frame loses a few pixels at the edge, where fitting would leave a black line. */
    fun sameShape(w: Int, h: Int, frameW: Int, frameH: Int): Boolean =
        w > 0 && h > 0 && abs(w.toFloat() / h / (frameW.toFloat() / frameH) - 1f) < 0.02f
}
