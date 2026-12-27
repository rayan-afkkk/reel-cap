package com.reelcap.app.render

import android.graphics.Canvas
import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.CanvasPainter
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.caption.FramePlan
import com.reelcap.app.data.Project
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.VideoPose

/** What shows around the video at each moment of [p], moving with the camera like the video itself. */
class FrameBackground(
    private val p: Project,
    private val plan: FramePlan,
    private val map: TimeMap,
    private val timeline: CaptionTimeline,
    private val painter: CanvasPainter,
) {
    private val pose = VideoPose()
    private val cam = Camera()

    fun draw(canvas: Canvas, w: Int, h: Int, t: Long) {
        if (map.onCard(t)) return
        plan.pose(map.toSource(t), pose)
        canvas.save()
        timeline.camera(t, cam)
        canvas.follow(cam, w, h)
        painter.draw(canvas, w, h, pose, plan.videoAspect, p.canvas)
        canvas.restore()
    }

    companion object {
        /** Moves everything drawn next the way the camera moves the video (its anchor is a little above the middle). */
        fun Canvas.follow(cam: Camera, w: Int, h: Int) {
            translate(cam.dx * w, cam.dy * h)
            rotate(cam.rotation, w * 0.5f, h * 0.4f)
            scale(cam.scale, cam.scale, w * 0.5f, h * 0.4f)
        }
    }
}
