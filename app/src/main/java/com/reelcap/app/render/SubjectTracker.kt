package com.reelcap.app.render

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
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
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.absolutePath)
            val landscape = displayWidth > displayHeight
            val (tw, th) = if (landscape) (SMALL_SIDE * displayWidth / displayHeight.coerceAtLeast(1)) to SMALL_SIDE
            else SMALL_SIDE to (SMALL_SIDE * displayHeight / displayWidth.coerceAtLeast(1))
            val n = (durationMs / STEP_MS + 1).toInt().coerceAtLeast(1)
            val xs = ArrayList<Float>(n)
            val ys = ArrayList<Float>(n)
            for (i in 0 until n) {
                coroutineContext.ensureActive()
                val us = i * STEP_MS * 1000
                val frame = grab(retriever, us, tw, th)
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
            runCatching { retriever.release() }
            detector.close()
        }
    }

    private fun grab(r: MediaMetadataRetriever, us: Long, w: Int, h: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 27) {
            r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
        } else {
            r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)?.let { full ->
                val s = Bitmap.createScaledBitmap(full, w.coerceAtLeast(1), h.coerceAtLeast(1), true)
                if (s !== full) full.recycle()
                s
            }
        }
    }.getOrNull()

    /** Frames normally come out upright; if one comes out sideways, turn it to match the video's shape. */
    private fun upright(b: Bitmap, landscape: Boolean): Bitmap =
        if ((b.width > b.height) == landscape || b.width == b.height) b
        else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(90f) }, true)
}
