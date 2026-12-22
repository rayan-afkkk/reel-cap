package com.reelcap.app.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** How far the curve runs along the sides: 0 is a plain rounded corner, 0.6 is the iOS look. */
private const val SMOOTHING = 0.6f

/**
 * A rounded corner that eases into its sides instead of starting abruptly, like the corners of
 * iOS icons and cards. Pill shapes stay real pills, which are also the cheapest to draw.
 */
class SmoothCornerShape(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) :
    CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) =
        SmoothCornerShape(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(size: Size, topStart: Float, topEnd: Float, bottomEnd: Float, bottomStart: Float, layoutDirection: LayoutDirection): Outline {
        if (topStart + topEnd + bottomEnd + bottomStart == 0f) return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        val ltr = layoutDirection == LayoutDirection.Ltr
        val tl = if (ltr) topStart else topEnd
        val tr = if (ltr) topEnd else topStart
        val br = if (ltr) bottomEnd else bottomStart
        val bl = if (ltr) bottomStart else bottomEnd
        val half = min(size.width, size.height) / 2f
        // No room left to ease in: a pill or a circle.
        if (min(min(tl, tr), min(bl, br)) >= half * 0.92f) {
            fun r(v: Float) = CornerRadius(min(v, half))
            return Outline.Rounded(RoundRect(Rect(0f, 0f, size.width, size.height), r(tl), r(tr), r(br), r(bl)))
        }
        return Outline.Generic(smoothPath(size.width, size.height, tl, tr, br, bl))
    }

    override fun equals(other: Any?) = other is SmoothCornerShape &&
        topStart == other.topStart && topEnd == other.topEnd && bottomEnd == other.bottomEnd && bottomStart == other.bottomStart

    override fun hashCode() = 31 * (31 * (31 * topStart.hashCode() + topEnd.hashCode()) + bottomEnd.hashCode()) + bottomStart.hashCode()
}

fun SmoothCorners(radius: Dp) = CornerSize(radius).let { SmoothCornerShape(it, it, it, it) }

fun SmoothCorners(topStart: Dp = 0.dp, topEnd: Dp = 0.dp, bottomEnd: Dp = 0.dp, bottomStart: Dp = 0.dp) =
    SmoothCornerShape(CornerSize(topStart), CornerSize(topEnd), CornerSize(bottomEnd), CornerSize(bottomStart))

/** Distances along one corner. [p] is where the curve leaves the side, measured from the corner. */
internal class SmoothCorner(radius: Float, room: Float) {
    val r = min(radius, room)
    private val s = if (r <= 0f) 0f else min(SMOOTHING, room / r - 1f).coerceAtLeast(0f)
    val p = r * (1f + s)
    /** Angle the easing curve takes at each end of the arc, in degrees. */
    val ease = 45f * s
    val sweep = 90f - 2f * ease
    private val rad = (ease * PI / 180.0).toFloat()
    private val arc = sin((sweep / 2f) * PI / 180.0).toFloat() * r * sqrt(2f)
    val c = r * tan(rad / 2f) * cos(rad)
    val d = c * tan(rad)
    val b = (p - arc - c - d) / 3f
    val a = 2f * b
}

private fun smoothPath(w: Float, h: Float, tl: Float, tr: Float, br: Float, bl: Float): Path {
    val room = min(w, h) / 2f
    val cTr = SmoothCorner(tr, room)
    val cBr = SmoothCorner(br, room)
    val cBl = SmoothCorner(bl, room)
    val cTl = SmoothCorner(tl, room)
    return Path().apply {
        moveTo(cTl.p, 0f)
        lineTo(w - cTr.p, 0f)
        with(cTr) {
            if (r > 0f) {
                relativeCubicTo(a, 0f, a + b, 0f, a + b + c, d)
                arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f + ease, sweep, false)
                relativeCubicTo(d, c, d, b + c, d, a + b + c)
            }
        }
        lineTo(w, h - cBr.p)
        with(cBr) {
            if (r > 0f) {
                relativeCubicTo(0f, a, 0f, a + b, -d, a + b + c)
                arcTo(Rect(w - 2 * r, h - 2 * r, w, h), ease, sweep, false)
                relativeCubicTo(-c, d, -(b + c), d, -(a + b + c), d)
            }
        }
        lineTo(cBl.p, h)
        with(cBl) {
            if (r > 0f) {
                relativeCubicTo(-a, 0f, -(a + b), 0f, -(a + b + c), -d)
                arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f + ease, sweep, false)
                relativeCubicTo(-d, -c, -d, -(b + c), -d, -(a + b + c))
            }
        }
        lineTo(0f, cTl.p)
        with(cTl) {
            if (r > 0f) {
                relativeCubicTo(0f, -a, 0f, -(a + b), d, -(a + b + c))
                arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f + ease, sweep, false)
                relativeCubicTo(c, -d, b + c, -d, a + b + c, -d)
            }
        }
        close()
    }
}
