package com.reelcap.app.ui.icons

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.reelcap.app.ui.theme.RC
import java.util.concurrent.ConcurrentHashMap

/** A Lucide outline icon (24x24 viewport) stored as SVG path data. */
@Immutable
class LucideIcon(val name: String, val paths: List<String>) {
    private val cache = ConcurrentHashMap<Float, ImageVector>()

    fun vector(strokeWidth: Float = 1.7f): ImageVector = cache.getOrPut(strokeWidth) {
        val builder = ImageVector.Builder(
            name = "lucide.$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        paths.forEach { d ->
            builder.addPath(
                // addPathNodes returns a fresh list (PathParser.toNodes() exposes its internal buffer).
                pathData = addPathNodes(d),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        builder.build()
    }
}

@Composable
fun LIcon(
    icon: LucideIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = RC.TextPrimary,
    size: Dp = 22.dp,
    strokeWidth: Float = 1.7f,
) {
    val vector = remember(icon, strokeWidth) { icon.vector(strokeWidth) }
    Icon(imageVector = vector, contentDescription = contentDescription, modifier = modifier.size(size), tint = tint)
}
