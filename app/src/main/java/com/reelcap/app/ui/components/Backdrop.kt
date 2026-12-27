package com.reelcap.app.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** A page as it was just drawn, so glass lying on top of it can draw it again, blurred. */
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

/** Null before Android 12, which can't blur: glass is nearly solid there. */
@Composable
fun rememberBackdrop(): Backdrop? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** Marks the page that glass elsewhere on this screen lies on. The glass itself must not be inside it. */
fun Modifier.backdropSource(backdrop: Backdrop?): Modifier =
    if (backdrop == null) this
    else onPlaced { backdrop.origin = it.positionInRoot() }.drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/** A pill of frosted glass: the page behind it blurred, under a light veil with a bright edge and a soft shadow. */
fun Modifier.frostedPill(backdrop: Backdrop?): Modifier = composed {
    val veil = if (com.reelcap.app.ui.theme.RC.dark) Color(0xFF1C1916) else Color.White
    val edge = if (com.reelcap.app.ui.theme.RC.dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.75f)
    // A white bar on a white page needs a line of its own around it.
    val rim = if (com.reelcap.app.ui.theme.RC.dark) Color.Transparent else Color(0xFF110D0A).copy(alpha = 0.06f)
    val dark = com.reelcap.app.ui.theme.RC.dark
    val blurred = if (backdrop != null) rememberGraphicsLayer() else null
    var origin by remember { mutableStateOf(Offset.Zero) }
    val pill = remember { Path() }
    onPlaced { origin = it.positionInRoot() }.drawBehind {
        val r = CornerRadius(size.height / 2)
        pill.rewind()
        pill.addRoundRect(RoundRect(Rect(Offset.Zero, size), r))
        pillShadow(pill, 28.dp, 12.dp, Color(0xFF110D0A).copy(alpha = if (dark) 0.5f else 0.22f))
        clipPath(pill) {
            if (backdrop != null && blurred != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurOf(backdrop, blurred, origin - backdrop.origin)
                drawRect(veil, alpha = 0.64f)
            } else drawRect(veil, alpha = 0.95f)
        }
        val line = 1.dp.toPx()
        drawPath(pill, rim, style = androidx.compose.ui.graphics.drawscope.Stroke(line))
        val inner = Rect(Offset.Zero, size).deflate(line / 2)
        drawRoundRect(edge, inner.topLeft, inner.size, r, style = androidx.compose.ui.graphics.drawscope.Stroke(line))
    }
}

/**
 * Draws the part of the page under this node, [at] its place on the page, blurred and a little richer. It's
 * drawn at a third of the size first: nobody can see that under this much blur, and slow phones can keep up.
 */
@RequiresApi(Build.VERSION_CODES.S)
private fun DrawScope.blurOf(backdrop: Backdrop, into: GraphicsLayer, at: Offset) {
    val k = 3f
    val spread = 36.dp.toPx()
    // The page around the glass bleeds into it as well.
    val area = IntSize(ceil((size.width + 2 * spread) / k).toInt(), ceil((size.height + 2 * spread) / k).toInt())
    into.renderEffect = blurEffect(spread / k)
    into.record(this, layoutDirection, area) {
        scale(1 / k, Offset.Zero) { translate(spread - at.x, spread - at.y) { drawLayer(backdrop.layer) } }
    }
    translate(-spread, -spread) { scale(k, Offset.Zero) { drawLayer(into) } }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun blurEffect(radius: Float): androidx.compose.ui.graphics.RenderEffect {
    last?.let { if (it.first == radius) return it.second }
    val richer = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.6f) })
    return RenderEffect.createColorFilterEffect(richer, RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        .asComposeRenderEffect().also { last = radius to it }
}

private var last: Pair<Float, androidx.compose.ui.graphics.RenderEffect>? = null

/** A soft shadow around [shape] only: Android's own would show through glass. */
internal fun DrawScope.pillShadow(shape: Path, blur: Dp, down: Dp, color: Color) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return // phones before this can't draw one here
    clipPath(shape, ClipOp.Difference) {
        drawIntoCanvas { canvas ->
            val paint = Paint().asFrameworkPaint()
            paint.isAntiAlias = true
            paint.color = Color.Black.toArgb()
            paint.setShadowLayer(blur.toPx(), 0f, down.toPx(), color.toArgb())
            val b = shape.getBounds()
            canvas.nativeCanvas.drawRoundRect(b.left, b.top, b.right, b.bottom, b.height / 2, b.height / 2, paint)
        }
    }
}
