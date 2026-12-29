package com.reelcap.app.render

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.reelcap.app.data.SubjectTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Finds the speaker through the video for camera follow: samples a small frame every [STEP_MS] and
 * records where the biggest face is. Runs on the device.
 */
object SubjectTracker {
    const val STEP_MS = 250L
    private const val SMALL_SIDE = 320

    suspend fun track(
        source: File,
        durationMs: Long,
        displayWidth: Int,
        displayHeight: Int,
        onProgress: (Float) -> Unit,
    ): SubjectTrack = withContext(Dispatchers.Default) {
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.08f)
                .build(),
        )
        val frames = try {
            VideoFrames(source)
        } catch (e: Exception) {
            detector.close()
            throw e
        }
        try {
            val landscape = displayWidth > displayHeight
            val (tw, th) = if (landscape) (SMALL_SIDE * displayWidth / displayHeight.coerceAtLeast(1)) to SMALL_SIDE
            else SMALL_SIDE to (SMALL_SIDE * displayHeight / displayWidth.coerceAtLeast(1))
            val n = (durationMs / STEP_MS + 1).toInt().coerceAtLeast(1)
            val xs = ArrayList<Float>(n)
            val ys = ArrayList<Float>(n)
            for (i in 0 until n) {
                coroutineContext.ensureActive()
                val us = i * STEP_MS * 1000
                val frame = grab(frames, us, tw, th)
                // Half a track would send the camera to the wrong place.
                if (VideoFrames.stuck) throw com.reelcap.app.data.UserFacingException(com.reelcap.app.data.PhoneMedia.STUCK)
                val upright = frame?.let { upright(it, landscape) }
                if (upright == null) {
                    xs += -1f; ys += -1f
                } else {
                    val faces = runCatching { Tasks.await(detector.process(InputImage.fromBitmap(upright, 0))) }.getOrNull().orEmpty()
                    val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    if (face == null) {
                        xs += -1f; ys += -1f
                    } else {
                        xs += (face.boundingBox.exactCenterX() / upright.width).coerceIn(0f, 1f)
                        ys += (face.boundingBox.exactCenterY() / upright.height).coerceIn(0f, 1f)
                    }
                    if (upright !== frame) upright.recycle()
                    frame.recycle()
                }
                onProgress((i + 1f) / n)
            }
            SubjectTrack(STEP_MS, xs, ys)
        } finally {
            frames.close()
            detector.close()
        }
    }

    /** Where the speaker's head usually is, top to bottom as fractions of the height, from a few frames. Null when no face shows. */
    suspend fun head(source: File, durationMs: Long, displayWidth: Int, displayHeight: Int): Pair<Float, Float>? = withContext(Dispatchers.Default) {
        if (durationMs <= 0 || displayWidth <= 0 || displayHeight <= 0) return@withContext null
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(0.08f).build(),
        )
        val frames = try {
            VideoFrames(source)
        } catch (e: Exception) {
            detector.close()
            throw e
        }
        try {
            val landscape = displayWidth > displayHeight
            val (tw, th) = if (landscape) (SMALL_SIDE * displayWidth / displayHeight) to SMALL_SIDE else SMALL_SIDE to (SMALL_SIDE * displayHeight / displayWidth)
            val tops = ArrayList<Float>()
            val bottoms = ArrayList<Float>()
            for (at in listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)) {
                coroutineContext.ensureActive()
                val frame = grab(frames, (durationMs * at).toLong() * 1000, tw, th) ?: continue
                val up = upright(frame, landscape)
                val face = runCatching { Tasks.await(detector.process(InputImage.fromBitmap(up, 0))) }.getOrNull().orEmpty()
                    .maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
                if (face != null) {
                    // The box stops at the forehead: leave room for the hair.
                    tops += ((face.top - face.height() * 0.3f) / up.height).coerceIn(0f, 1f)
                    bottoms += (face.bottom.toFloat() / up.height).coerceIn(0f, 1f)
                }
                if (up !== frame) up.recycle()
                frame.recycle()
            }
            // One stray detection isn't a speaker.
            if (tops.size < 2) null else tops.sorted()[tops.size / 2] to bottoms.sorted()[bottoms.size / 2]
        } finally {
            frames.close()
            detector.close()
        }
    }

    private fun grab(frames: VideoFrames, us: Long, w: Int, h: Int): Bitmap? = runCatching {
        val b = frames.at(us, w = w, h = h) ?: return@runCatching null
        // Older phones can't make it small by themselves.
        if (b.width <= w * 2 && b.height <= h * 2) b
        else Bitmap.createScaledBitmap(b, w.coerceAtLeast(1), h.coerceAtLeast(1), true).also { if (it !== b) b.recycle() }
    }.getOrNull()

    /** Frames normally come out upright; if one comes out sideways, turn it to match the video's shape. */
    private fun upright(b: Bitmap, landscape: Boolean): Bitmap =
        if ((b.width > b.height) == landscape || b.width == b.height) b
        else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(90f) }, true)
}
