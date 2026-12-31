package com.reelcap.app.render

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.util.Size
import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.CanvasPainter
import com.reelcap.app.caption.CaptionFonts
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.caption.FramePlan
import com.reelcap.app.data.Framing
import com.reelcap.app.data.PhoneMedia
import com.reelcap.app.data.Project
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.VideoPose
import com.reelcap.app.data.buildBRolls
import com.reelcap.app.render.FrameBackground.Companion.follow
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Saves one moment of the reel as a picture, drawn the way the export draws it: for a cover or a thumbnail. */
@Singleton
class FrameSaver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ProjectRepository,
    private val fonts: CaptionFonts,
    private val pipeline: ExportPipeline,
    private val backdrops: Backdrops,
    private val copies: PreviewCopy,
) {
    /** Draws the reel at edited time [t] and puts it in the gallery. */
    suspend fun save(p: Project, t: Long): Uri = withContext(Dispatchers.Default) {
        backdrops.ensure(p) {}
        val frame = draw(p, t, Resolution.P1080, sharpest(p))
        try {
            withContext(Dispatchers.IO) { publish(frame, p.name) }
        } finally {
            frame.recycle()
        }
    }

    /** The moment that shows best what was made of the video: a title or a caption on screen. */
    suspend fun cover(p: Project): Bitmap = withContext(Dispatchers.Default) { draw(p, coverMoment(p), Resolution.P720, copies.best(p)) }

    /** The video itself, or its light copy when it is HDR: out of that one not every moment can be had (see [VideoFrames.at]). */
    private fun sharpest(p: Project): File = repo.videoFile(p).let { if (isHdr(context, it)) copies.best(p) else it }

    private fun coverMoment(p: Project): Long {
        val map = p.timeMap()
        val moments = p.graphics.filter { it.isTitle }.map { it.atMs + it.durationMs * 6 / 10 } +
            p.groups.map { (it.startMs + it.endMs) / 2 }
        return moments.firstOrNull { map.isKept(it, it + 1) }?.let { map.toEdited(it) } ?: (map.editedDurationMs / 4)
    }

    private fun draw(p: Project, t: Long, size: Resolution, file: File): Bitmap {
        val (w, h) = pipeline.outputSize(p, size)
        val map = p.timeMap()
        val timeline = CaptionTimeline.of(p, map)
        val plan = FramePlan(p)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        if (!map.onCard(t)) video(canvas, file, p, plan, timeline, map.toSource(t), t, w, h)
        val background = if (!plan.mayLeaveGaps) null else FrameBackground(
            p, plan, map, timeline,
            CanvasPainter(runCatching { android.graphics.BitmapFactory.decodeFile(repo.thumbFile(p.id).absolutePath) }.getOrNull()),
        )
        val overlay = CaptionOverlay(CaptionRenderer(fonts), timeline, p.style, FramePlan.effects(p), buildBRolls(p.broll, map), background, { g -> repo.pictureFile(p.id, g.file) }, { b -> repo.brollFile(p.id, b) }, pipeline.cutoutsOf(p, map))
        try {
            overlay.configure(Size(w, h))
            canvas.drawBitmap(overlay.getBitmap(t * 1000), 0f, 0f, null)
        } finally {
            overlay.release()
        }
        return out
    }

    private fun video(canvas: Canvas, file: File, p: Project, plan: FramePlan, timeline: CaptionTimeline, sourceMs: Long, t: Long, w: Int, h: Int) {
        val still = VideoFrames(file).use { it.at(sourceMs * 1000) ?: it.at(sourceMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }
            ?: throw ExportFailure(if (VideoFrames.stuck) PhoneMedia.STUCK else "Couldn't read this moment of the video. Try a little earlier or later.")
        val pose = VideoPose().also { plan.pose(sourceMs, it) }
        val (cw, ch) = Framing.cover(plan.videoAspect, w.toFloat() / h)
        val m = Matrix().apply {
            postTranslate(-still.width / 2f, -still.height / 2f)
            postScale(cw * w * pose.scale * (if (pose.flip) -1f else 1f) / still.width, ch * h * pose.scale / still.height)
            postRotate(pose.rotation)
            postTranslate(w / 2f + pose.x * w, h / 2f + pose.y * h)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (!p.grade.isIdentity) paint.colorFilter = ColorMatrixColorFilter(ColorMatrix(ColorMath.forAndroid(ColorMath.matrix(p.grade))))
        canvas.save()
        canvas.follow(Camera().also { timeline.camera(t, it) }, w, h)
        canvas.drawBitmap(still, m, paint)
        canvas.restore()
        still.recycle()
    }

    private fun publish(frame: Bitmap, name: String): Uri {
        val resolver = context.contentResolver
        val display = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "Edio" }.take(60) + " " + System.currentTimeMillis() / 1000 + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, display)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Edio")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Edio").apply { mkdirs() }
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA, File(dir, display).absolutePath)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw ExportFailure("Couldn't save to your gallery.")
        try {
            resolver.openOutputStream(uri)?.use { frame.compress(Bitmap.CompressFormat.JPEG, 95, it) } ?: throw ExportFailure("Couldn't save to your gallery.")
            if (Build.VERSION.SDK_INT >= 29) resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
        return uri
    }
}
