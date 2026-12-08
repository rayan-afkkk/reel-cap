package com.reelcap.app.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.data.CaptionAnimation
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.CaptionStyleType
import com.reelcap.app.ui.components.PhoneFrame
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.Geist
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import kotlin.math.PI
import kotlin.math.sin

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun easeInOut(x: Float) = CaptionTimeline.easeInOut(x)

/** Soft silhouette so mockups read as "a talking video". */
@Composable
private fun Speaker(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Color(0xFF6B4A38).copy(alpha = 0.55f)
        val w = size.width
        val h = size.height
        drawCircle(c, radius = w * 0.17f, center = Offset(w / 2, h * 0.36f))
        drawRoundRect(c, topLeft = Offset(w * 0.18f, h * 0.56f), size = Size(w * 0.64f, h * 0.6f), cornerRadius = CornerRadius(w * 0.3f))
    }
}

// ---------------------------------------------------------------- Page 1

@Composable
fun CaptionsHero(active: Boolean) {
    val words = listOf("THIS", "IS", "HOW", "YOU", "GO", "VIRAL")
    val step = 430L
    val t by rememberLoopClock(words.size * step + 1500, active)
    val current = (t / step).toInt().coerceAtMost(words.lastIndex)
    val bounds = remember { mutableStateMapOf<Int, Rect>() }
    val origin = remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current

    PhoneFrame(Modifier.fillMaxHeight(0.94f)) {
        Speaker(Modifier.fillMaxSize().padding(top = 40.dp))
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).onGloballyPositioned { origin.value = it.positionInRoot() }) {
            val target = bounds[current]
            val left by animateFloatAsState(target?.left ?: 0f, spring(0.72f, 420f), label = "l")
            val top by animateFloatAsState(target?.top ?: 0f, spring(0.72f, 420f), label = "t")
            val width by animateFloatAsState(target?.width ?: 0f, spring(0.72f, 420f), label = "w")
            val height by animateFloatAsState(target?.height ?: 0f, spring(0.72f, 420f), label = "h")
            if (target != null && t >= current * step) {
                val pad = with(density) { 5.dp.toPx() }
                Box(
                    Modifier
                        .offset { IntOffset((left - pad).toInt(), (top - pad * 0.4f).toInt()) }
                        .size(with(density) { (width + pad * 2).toDp() }, with(density) { (height + pad * 0.8f).toDp() })
                        .clip(RoundedCornerShape(8.dp))
                        .background(RC.Accent),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                listOf(0..2, 3..5).forEach { range ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        range.forEach { i ->
                            val local = t - i * step
                            val s = if (local < 0) 0f else CaptionRenderer.popCurve(local)
                            Text(
                                words[i],
                                style = TextStyle(
                                    fontFamily = Geist, fontWeight = FontWeight.Black, fontSize = 23.sp, color = Color.White,
                                    shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 3f), 8f),
                                ),
                                modifier = Modifier
                                    .onGloballyPositioned { c ->
                                        val pos = c.positionInRoot() - origin.value
                                        bounds[i] = Rect(pos, Size(c.size.width.toFloat(), c.size.height.toFloat()))
                                    }
                                    .graphicsLayer { scaleX = s; scaleY = s; alpha = if (local < 0) 0f else 1f },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Page 2

@Composable
fun AutoEditHero(active: Boolean) {
    val t by rememberLoopClock(4800, active)
    val tf = t.toFloat()
    val red = clamp01((tf - 700f) / 400f)
    val cut = easeInOut(clamp01((tf - 1500f) / 650f))
    val scissors = if (tf in 1150f..2150f) clamp01((tf - 1150f) / 180f) * (1f - clamp01((tf - 1950f) / 200f)) else 0f
    val zoom = if (tf in 2500f..3600f) 1f + 0.15f * sin(PI * (tf - 2500f) / 1100f).toFloat() else 1f
    val chunks = listOf(1.25f to false, 0.65f to true, 1.0f to false, 0.8f to true, 1.3f to false)

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PhoneFrame(Modifier.weight(1f).graphicsLayer { scaleX = zoom; scaleY = zoom }) {
            Speaker(Modifier.fillMaxSize().padding(top = 30.dp))
            if (zoom > 1.01f) {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RCShapes.Pill).background(RC.Accent).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text("ZOOM", style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = Color.White)
                }
            }
        }
        Box(Modifier.height(28.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().height(78.dp)) {
            val density = LocalDensity.current
            val totalW = with(density) { maxWidth.toPx() }
            val gap = with(density) { 4.dp.toPx() }
            val widths = chunks.map { (w, silent) -> if (silent) w * (1f - cut) else w }
            val unit = (totalW - gap * (chunks.size - 1)) / chunks.sumOf { it.first.toDouble() }.toFloat()
            val used = widths.sumOf { it.toDouble() }.toFloat() * unit + gap * (chunks.size - 1 - 2 * cut)
            val startX = (totalW - used) / 2f
            val xs = mutableListOf<Float>()
            var x = startX
            widths.forEach { w -> xs += x; x += w * unit + gap * (if (w <= 0.001f) 0f else 1f) }
            Canvas(Modifier.fillMaxSize()) {
                val h = size.height
                chunks.forEachIndexed { i, (_, silent) ->
                    val w = widths[i] * unit
                    if (w < 1f) return@forEachIndexed
                    val base = if (silent) lerpColor(Color(0xFF8A8A93), RC.Danger.copy(alpha = 0.85f), red) else RC.TextPrimary.copy(alpha = 0.85f)
                    val alpha = if (silent) 1f - cut else 1f
                    drawRoundRect(base.copy(alpha = base.alpha * alpha), Offset(xs[i], 0f), Size(w, h), CornerRadius(12.dp.toPx()))
                    // waveform bars
                    val barW = 3.dp.toPx()
                    var bx = xs[i] + 6.dp.toPx()
                    var k = 0
                    while (bx < xs[i] + w - 6.dp.toPx()) {
                        val amp = if (silent) 0.08f else (0.25f + 0.7f * kotlin.math.abs(sin(k * 0.9f + i * 2.1f) * sin(k * 0.37f + i)))
                        val bh = h * 0.8f * amp
                        drawRoundRect(
                            (if (silent) RC.TextTertiary else RC.Accent).copy(alpha = alpha),
                            Offset(bx, (h - bh) / 2), Size(barW, bh), CornerRadius(barW / 2),
                        )
                        bx += barW * 2.1f
                        k++
                    }
                }
            }
            if (scissors > 0f) {
                chunks.forEachIndexed { i, (_, silent) ->
                    if (!silent) return@forEachIndexed
                    val cx = xs[i] + widths[i] * unit / 2f
                    Box(
                        Modifier
                            .offset { IntOffset((cx - 18.dp.toPx()).toInt(), (-30).dp.roundToPx()) }
                            .size(36.dp)
                            .graphicsLayer { alpha = scissors; scaleX = 0.6f + 0.4f * scissors; scaleY = 0.6f + 0.4f * scissors; rotationZ = -20f * (1f - scissors) }
                            .clip(CircleShape)
                            .background(RC.Surface)
                            .border(1.dp, RC.Border, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { LIcon(Lucide.Scissors, null, tint = RC.Danger, size = 18.dp) }
                }
            }
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t,
)

// ---------------------------------------------------------------- Page 3

@Composable
fun StyleHero(active: Boolean, renderer: CaptionRenderer) {
    val t by rememberLoopClock(4800, active)
    val slot = 1200L
    val index = (t / slot).toInt() % 4
    val styles = remember {
        listOf(
            CaptionStyle(CaptionStyleType.BOLD_POP, highlightColor = RC.HighlightPresets[0], animation = CaptionAnimation.POP),
            CaptionStyle(CaptionStyleType.KARAOKE, highlightColor = RC.HighlightPresets[2], animation = CaptionAnimation.FADE),
            CaptionStyle(CaptionStyleType.OUTLINE, highlightColor = RC.HighlightPresets[1], animation = CaptionAnimation.POP),
            CaptionStyle(CaptionStyleType.GLOW, highlightColor = RC.HighlightPresets[4], animation = CaptionAnimation.BOUNCE),
        )
    }
    val swatchFor = listOf(0, 2, 1, 4)
    val timeline = remember { CaptionTimeline.sample("Your style one tap", wordMs = 300, keyIndex = 1) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxHeight()) {
        PhoneFrame(Modifier.weight(1f)) {
            Speaker(Modifier.fillMaxSize().padding(top = 36.dp))
            AnimatedContent(
                targetState = index,
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(260)) },
                modifier = Modifier.fillMaxSize(),
                label = "style",
            ) { i ->
                Canvas(Modifier.fillMaxSize()) {
                    drawIntoCanvas { c ->
                        val local = (t % slot) + 250
                        renderer.draw(c.nativeCanvas, size.width.toInt(), size.height.toInt(), local, timeline, styles[i])
                    }
                }
            }
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).clip(RCShapes.Pill).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                AnimatedContent(index, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "styleName") { i ->
                    Text(styles[i].type.label, style = RCType.NavLabel, color = RC.TextPrimary)
                }
            }
        }
        Box(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RC.HighlightPresets.forEachIndexed { i, argb ->
                val selected = swatchFor[index] == i
                val ring by animateDpAsState(if (selected) 3.dp else 0.dp, spring(0.5f, Spring.StiffnessMedium), label = "ring")
                val scale by animateFloatAsState(if (selected) 1.15f else 1f, spring(0.5f, Spring.StiffnessMedium), label = "sw")
                Box(
                    Modifier.size(30.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                        .border(ring, RC.TextPrimary, CircleShape).padding(ring + 1.dp).clip(CircleShape).background(Color(argb)),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Page 4

@Composable
fun ExportHero(active: Boolean) {
    val t by rememberLoopClock(4600, active)
    val tf = t.toFloat()
    val p = easeInOut(clamp01(tf / 1700f))
    val morph = clamp01((tf - 1700f) / 300f)
    val check = clamp01((tf - 1850f) / 350f)
    val chips = listOf(Lucide.Instagram to "Instagram", Lucide.Tiktok to "TikTok", Lucide.Share2 to "Share")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 12.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(RC.SurfaceRaised, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                drawArc(RC.Accent, -90f, 360f * p, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                if (morph > 0f) {
                    drawCircle(RC.Accent.copy(alpha = morph), radius = (size.minDimension / 2) * (0.82f + 0.18f * morph))
                }
                if (check > 0f) {
                    val path = Path().apply {
                        moveTo(size.width * 0.32f, size.height * 0.52f)
                        lineTo(size.width * 0.45f, size.height * 0.64f)
                        lineTo(size.width * 0.69f, size.height * 0.38f)
                    }
                    val measure = PathMeasure().apply { setPath(path, false) }
                    val seg = Path()
                    measure.getSegment(0f, measure.length * check, seg, true)
                    drawPath(seg, Color.White, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
            }
            if (morph < 1f) {
                Text("${(p * 100).toInt()}%", style = RCType.ScreenTitle.copy(fontSize = 34.sp), modifier = Modifier.graphicsLayer { alpha = 1f - morph })
            }
        }
        Box(Modifier.height(30.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            chips.forEachIndexed { i, (icon, label) ->
                val local = (t - 2150 - i * 130L)
                val s = if (local < 0) 0f else CaptionRenderer.popCurve(local)
                Row(
                    Modifier.graphicsLayer { scaleX = s; scaleY = s; alpha = if (local < 0) 0f else 1f }
                        .clip(RCShapes.Pill).background(RC.Surface).border(1.dp, RC.Border, RCShapes.Pill)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(icon, null, size = 18.dp)
                    Box(Modifier.size(7.dp))
                    Text(label, style = RCType.Button.copy(fontSize = 14.sp))
                }
            }
        }
    }
}
