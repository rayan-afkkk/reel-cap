package com.reelcap.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCDimens
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import java.io.File

sealed interface RowTrailing {
    data object Chevron : RowTrailing
    data class Value(val text: String) : RowTrailing
    data class Toggle(val checked: Boolean, val onChange: (Boolean) -> Unit) : RowTrailing
    data object None : RowTrailing
}

/** Settings-style row: icon, title (+ subtitle), trailing chevron/value/switch, bottom divider. */
@Composable
fun ListRow(
    icon: LucideIcon?,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: RowTrailing = RowTrailing.Chevron,
    danger: Boolean = false,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val titleColor = if (danger) RC.Danger else RC.TextPrimary
    val click: (() -> Unit)? = onClick ?: (trailing as? RowTrailing.Toggle)?.let { t -> { t.onChange(!t.checked) } }
    Row(
        modifier
            .fillMaxWidth()
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
            .padding(horizontal = RCDimens.ScreenPadding)
            .then(if (divider) Modifier.bottomLine(RC.Border) else Modifier)
            .padding(vertical = if (subtitle != null) 13.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) LIcon(icon, null, tint = if (danger) RC.Danger else RC.TextOnCard, size = 22.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = RCType.BodyRow, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = RCType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when (trailing) {
            RowTrailing.Chevron -> LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 18.dp)
            is RowTrailing.Value -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(trailing.text, style = RCType.Body, color = RC.TextSecondary, maxLines = 1)
                HSpacer(6.dp)
                LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 18.dp)
            }
            is RowTrailing.Toggle -> RCSwitch(trailing.checked, trailing.onChange, description = title)
            RowTrailing.None -> Unit
        }
    }
}

/** Dashed "get started" card with an accent + circle. */
@Composable
fun DashedActionCard(title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RCShapes.BigCard)
            .dashedBorder(RC.DashedBorder, 22.dp, 1.5.dp)
            .pressScale(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(RC.AccentCircle), contentAlignment = Alignment.Center) {
            LIcon(Lucide.Plus, null, tint = RC.Accent, size = 26.dp, strokeWidth = 2.2f)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = RCType.CardTitle)
            Text(subtitle, style = RCType.Body)
        }
    }
}

fun Modifier.dashedBorder(color: Color, radius: Dp, width: Dp) = drawBehind {
    val stroke = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 7.dp.toPx()))),
    )
}

/** Shimmering placeholder. */
@Composable
fun Shimmer(modifier: Modifier = Modifier, shape: Shape = RCShapes.Tile) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "x")
    Box(
        modifier
            .clip(shape)
            .drawBehind {
                drawRect(RC.Surface)
                val w = size.width
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, RC.SurfaceRaised.copy(alpha = 0.9f), Color.Transparent),
                        start = Offset(w * x - w * 0.6f, 0f),
                        end = Offset(w * x, size.height),
                    )
                )
            },
    )
}

/** Thumbnail from a local file with shimmer while loading. */
@Composable
fun Thumbnail(file: File?, modifier: Modifier = Modifier, shape: Shape = RCShapes.Tile, contentDescription: String? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val version = remember(file) { file?.lastModified() ?: 0L }
    val painter = rememberAsyncImagePainter(
        ImageRequest.Builder(context).data(file).memoryCacheKey("${file?.path}:$version").crossfade(true).build()
    )
    val state = painter.state
    Box(modifier.clip(shape).background(RC.SurfaceRaised)) {
        if (file == null || state is AsyncImagePainter.State.Error) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LIcon(Lucide.Film, null, tint = RC.TextTertiary, size = 22.dp) }
        } else {
            Image(painter, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (state is AsyncImagePainter.State.Loading || state is AsyncImagePainter.State.Empty) Shimmer(Modifier.fillMaxSize(), shape)
        }
    }
}

@Composable
fun EmptyState(icon: LucideIcon, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).border(1.dp, RC.Border, CircleShape), contentAlignment = Alignment.Center) {
            LIcon(icon, null, tint = RC.TextSecondary, size = 30.dp, strokeWidth = 1.5f)
        }
        VSpacer(18.dp)
        Text(title, style = RCType.CardTitle, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        VSpacer(6.dp)
        Text(text, style = RCType.Body, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) { VSpacer(20.dp); action() }
    }
}
