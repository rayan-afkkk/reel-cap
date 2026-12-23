package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.reelcap.app.caption.CaptionRenderer.Companion.withAlpha
import java.util.WeakHashMap

/** Draws a [SceneArt] at a moment. A pure function of time, like all drawing here. Not thread-safe (one per [SceneRenderer]). */
class ArtRenderer(private val fonts: CaptionFonts) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val rect = RectF()
    private val measure = PathMeasure()
    private val part = Path()
    // One per depth, since a group's pose is needed until its children are drawn.
    private val poses = Array(12) { SceneArt.Pose() }

    /** What is worked out once for an element: its outline, transform, gradient, and how wide its words are. */
    private class Made(val path: Path?, val matrix: Matrix?, val shader: Shader?, val dash: DashPathEffect?) {
        var wordsFor: String? = null
        var width = 0f
    }
    private val made = WeakHashMap<SceneArt.Node, Made>()

    /**
     * Draws [art] with one of its units being one canvas unit. [behind] picks the elements under the
     * speaker's window (true) or over it (false); null draws them all.
     */
    fun draw(c: Canvas, art: SceneArt, t: Float, alpha: Float, behind: Boolean? = null) {
        for (n in art.items) node(c, art, n, t, alpha, behind, 0)
    }

    private fun node(c: Canvas, art: SceneArt, n: SceneArt.Node, t: Float, up: Float, behind: Boolean?, depth: Int) {
        if (n.tag == "you" || depth >= poses.size) return
        val you = art.you
        if (behind != null && you != null && n.tag != "g" && (n.order < you.order) != behind) return
        val p = poses[depth]
        if (!art.pose(n, t, p)) return
        val alpha = up * p.alpha
        if (alpha <= 0.004f) return
        val m = made.getOrPut(n) { make(n) }
        val b = n.box
        c.save()
        m.matrix?.let { c.concat(it) }
        if (p.dx != 0f || p.dy != 0f) c.translate(p.dx, p.dy)
        if (p.sx != 1f) c.scale(p.sx.coerceAtLeast(0.001f), 1f, b[0], 0f)
        if (p.sy != 1f) c.scale(1f, p.sy.coerceAtLeast(0.001f), 0f, b[3])
        if (p.turn != 0f || p.scale != 1f) {
            val ox = if (n.originX.isNaN()) (b[0] + b[2]) / 2 else n.originX
            val oy = if (n.originY.isNaN()) (b[1] + b[3]) / 2 else n.originY
            if (p.turn != 0f) c.rotate(p.turn, ox, oy)
            if (p.scale != 1f) p.scale.coerceAtLeast(0.001f).let { c.scale(it, it, ox, oy) }
        }
        when (n.tag) {
            "g" -> for (k in n.kids) node(c, art, k, t, alpha, behind, depth + 1)
            "text" -> words(c, n, m, t, p, alpha)
            "icon" -> {
                line.strokeCap = Paint.Cap.ROUND; line.strokeWidth = n.strokeWidth
                line.shader = null; line.pathEffect = null
                line.color = see(tint(n, n.stroke ?: Color.WHITE, p), alpha)
                val size = b[2] - b[0]
                TopicIcons.drawPart(c, n.icon.takeIf { TopicIcons.has(it) } ?: "sparkles", (b[0] + b[2]) / 2, (b[1] + b[3]) / 2, size, line, p.drawn)
            }
            else -> shape(c, n, m, p, alpha)
        }
        c.restore()
    }

    private fun shape(c: Canvas, n: SceneArt.Node, m: Made, p: SceneArt.Pose, alpha: Float) {
        val path = m.path ?: return
        n.fill?.let { f ->
            // Inside a drawn outline, the colour comes in as the line closes.
            val a = if (p.drawn < 1f && n.stroke != null) alpha * ((p.drawn - 0.6f) / 0.4f).coerceIn(0f, 1f) else alpha
            if (a > 0.004f) {
                fill.shader = null
                fill.color = see(tint(n, f, p), a)
                if (m.shader != null && !(n.recolor != null && p.glide > 0f)) { fill.shader = m.shader; fill.color = Color.BLACK; fill.alpha = (a * 255).toInt() }
                if (n.shadow > 0f) fill.setShadowLayer(n.shadow, 0f, n.shadow * 0.35f, withAlpha(Color.BLACK, 0.32f * a))
                if (p.drawn < 1f && n.stroke == null) c.drawPath(partOf(path, p.drawn), fill) else c.drawPath(path, fill)
                fill.clearShadowLayer()
            }
        }
        n.stroke?.let { s ->
            if (n.strokeWidth <= 0f) return@let
            line.shader = null
            line.color = see(if (n.fill == null) tint(n, s, p) else s, alpha)
            line.strokeWidth = n.strokeWidth
            line.strokeCap = if (n.butt || m.dash != null && n.strokeWidth > 8f) Paint.Cap.BUTT else Paint.Cap.ROUND
            line.pathEffect = m.dash
            c.drawPath(if (p.drawn < 1f) partOf(path, p.drawn) else path, line)
            line.pathEffect = null
        }
    }

    private fun words(c: Canvas, n: SceneArt.Node, m: Made, t: Float, p: SceneArt.Pose, alpha: Float) {
        val s = n.words(t)
        if (s.isEmpty()) return
        text.typeface = face(n.font, s)
        text.textSize = 100f
        // A counting number is sized for its end, so it doesn't jump about.
        val full = if (n.countFrom != null) n.words(Float.MAX_VALUE) else s
        if (m.wordsFor != full) { m.wordsFor = full; m.width = text.measureText(full) / 100f }
        val size = if (m.width * n.size > n.room) n.room / m.width else n.size
        text.textSize = size
        val now = if (full === s) m.width * size else text.measureText(s)
        val x = when (n.anchor) { "middle" -> n.x - now / 2; "end" -> n.x - now; else -> n.x }
        // Smaller words stay in the middle of where the big ones would have been.
        val y = n.y - (n.size - size) * 0.35f
        text.shader = null
        text.color = see(tint(n, n.fill ?: Color.WHITE, p), alpha)
        if (n.shadow > 0f) text.setShadowLayer(n.shadow, 0f, n.shadow * 0.35f, withAlpha(Color.BLACK, 0.32f * alpha))
        val shown = if (p.drawn < 1f) s.take((s.length * p.drawn).toInt().coerceAtLeast(1)) else s
        val rtl = Transliterator.hasArabicScript(s)
        c.drawText(shown, if (rtl && shown.length < s.length) x + now - text.measureText(shown) else x, y, text)
        text.clearShadowLayer()
    }

    private fun partOf(path: Path, k: Float): Path {
        part.rewind()
        // Every line of it draws itself at the same time.
        measure.setPath(path, false)
        do { measure.getSegment(0f, measure.length * k, part, true) } while (measure.nextContour())
        return part
    }

    /** The fill, on its way to the colour it turns into. */
    private fun tint(n: SceneArt.Node, color: Int, p: SceneArt.Pose): Int {
        val to = n.recolor ?: return color
        val k = p.glide
        if (k <= 0f) return color
        fun mix(s: Int) = ((color ushr s and 255) + ((to ushr s and 255) - (color ushr s and 255)) * k).toInt() shl s
        return mix(24) or mix(16) or mix(8) or mix(0)
    }

    private fun see(color: Int, a: Float) = withAlpha(color, a * Color.alpha(color) / 255f)

    private fun make(n: SceneArt.Node): Made {
        val b = n.box
        val path = when (n.tag) {
            "rect" -> Path().apply { rect.set(b[0], b[1], b[2], b[3]); addRoundRect(rect, n.radius, n.radius, Path.Direction.CW) }
            "circle", "ellipse" -> Path().apply { rect.set(b[0], b[1], b[2], b[3]); addOval(rect, Path.Direction.CW) }
            else -> n.path?.let { s ->
                Path().apply {
                    var i = 0
                    val v = s.pts
                    for (o in s.ops) when (o) {
                        'M' -> { moveTo(v[i], v[i + 1]); i += 2 }
                        'L' -> { lineTo(v[i], v[i + 1]); i += 2 }
                        'C' -> { cubicTo(v[i], v[i + 1], v[i + 2], v[i + 3], v[i + 4], v[i + 5]); i += 6 }
                        else -> close()
                    }
                }
            }
        }
        val f = n.fill; val f2 = n.fill2
        return Made(
            path,
            n.matrix?.let { m -> Matrix().apply { setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f)) } },
            if (f != null && f2 != null && b[3] > b[1]) LinearGradient(0f, b[1], 0f, b[3], f, f2, Shader.TileMode.CLAMP) else null,
            n.dash?.let { DashPathEffect(it, 0f) },
        )
    }

    private fun face(font: String, s: String): Typeface = when {
        Transliterator.hasArabicScript(s) -> fonts.urdu
        Transliterator.hasDevanagari(s) -> fonts.devanagari
        font == "medium" -> fonts.label
        font == "light" -> fonts.body
        font == "tall" -> fonts.display
        else -> fonts.hook
    }
}
