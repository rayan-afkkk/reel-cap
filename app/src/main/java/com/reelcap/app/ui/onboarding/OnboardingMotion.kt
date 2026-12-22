package com.reelcap.app.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.Geist
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun c01(x: Float) = x.coerceIn(0f, 1f)
private fun ease(x: Float): Float { val t = c01(x); return t * t * (3f - 2f * t) }
private fun backOut(x: Float): Float { val t = c01(x) - 1f; return 1f + 2.2f * t * t * t + 1.2f * t * t }

/** Text and fills that follow the theme; [InkFixed] stays dark on bright highlight colors. */
private val Ink get() = RC.TextPrimary
private val InkFixed = Color(0xFF111114)
private val Paper get() = RC.Card
private val OnInk get() = RC.OnInk
private val Sun = Color(0xFFFFD23F)
private val Blue = Color(0xFF2F6BFF)
private val Green = Color(0xFF12B76A)

/** A caption word: bold white-on-ink, or highlighted in a coloured box. */
@Composable
private fun CapWord(text: String, highlight: Boolean, color: Color = RC.Accent, size: Int = 30, visible: Float = 1f) {
    val s = 0.6f + 0.4f * backOut(visible)
    Box(
        Modifier.graphicsLayer { alpha = c01(visible * 2f); scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(8.dp)).background(if (highlight) color else Color.Transparent)
            .padding(horizontal = if (highlight) 8.dp else 2.dp, vertical = 1.dp),
    ) {
        Text(
            text,
            style = RCType.ScreenTitle.copy(fontFamily = Geist, fontSize = size.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.02).em, lineHeight = (size + 4).sp),
            color = if (highlight) (if (color == Sun || color == Color.White) InkFixed else Color.White) else Ink,
        )
    }
}

// ─────────────────────────────── Welcome ───────────────────────────────

private val welcomeLines = listOf(
    listOf("YOU", "TALK") to 1,
    listOf("WE", "CAPTION") to 1,
    listOf("WE", "CUT") to 1,
    listOf("YOU", "POST") to 1,
)

@Composable
fun WelcomeMotion() {
    val t by rememberLoopClock(8000)
    val tf = t.toFloat()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // Soft drifting blobs
        Canvas(Modifier.fillMaxSize()) {
            val ph = tf / 8000f * 2f * PI.toFloat()
            blob(Offset(size.width * (0.25f + 0.08f * sin(ph)), size.height * (0.28f + 0.05f * cos(ph))), size.minDimension * 0.55f, RC.Accent.copy(alpha = 0.16f))
            blob(Offset(size.width * (0.8f + 0.06f * cos(ph)), size.height * (0.7f + 0.06f * sin(ph * 2))), size.minDimension * 0.5f, Blue.copy(alpha = 0.12f))
            blob(Offset(size.width * (0.7f + 0.05f * sin(ph * 2)), size.height * (0.2f)), size.minDimension * 0.35f, Sun.copy(alpha = 0.2f))
            // Concentric pulse rings
            repeat(3) { i ->
                val k = ((tf / 2600f) + i / 3f) % 1f
                drawCircle(Ink.copy(alpha = 0.08f * (1f - k)), radius = size.minDimension * (0.18f + 0.32f * k), center = center, style = Stroke(1.5.dp.toPx()))
            }
        }
        // Orbiting feature chips
        val chips = listOf(Lucide.Captions to "Captions", Lucide.Scissors to "Cuts", Lucide.TrendingUp to "Graphics", Lucide.Image to "B-roll", Lucide.ZoomIn to "Zoom")
        chips.forEachIndexed { i, (icon, label) ->
            val a = tf / 8000f * 2f * PI.toFloat() + i * (2f * PI.toFloat() / chips.size)
            val rx = w * 0.36f
            val ry = h * 0.34f
            val x = cos(a) * rx
            val y = sin(a) * ry
            val depth = (sin(a) + 1f) / 2f
            OrbitChip(
                icon, label,
                Modifier.graphicsLayer {
                    translationX = x; translationY = y
                    val sc = 0.82f + 0.25f * depth
                    scaleX = sc; scaleY = sc
                    alpha = 0.55f + 0.45f * depth
                },
            )
        }
        // Kinetic caption in the middle
        val idx = ((tf / 2000f).toInt()) % welcomeLines.size
        AnimatedContent(
            targetState = idx,
            transitionSpec = {
                (scaleIn(spring(0.5f, Spring.StiffnessMedium), initialScale = 0.6f) + fadeIn(tween(160))) togetherWith
                    (scaleOut(tween(160), targetScale = 1.2f) + fadeOut(tween(140)))
            },
            label = "welcome",
        ) { i ->
            val (words, hl) = welcomeLines[i]
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                words.forEachIndexed { k, word -> CapWord(word, k == hl, color = listOf(RC.Accent, Sun, Blue, RC.Accent)[i], size = 44) }
            }
        }
    }
}

private fun DrawScope.blob(c: Offset, r: Float, color: Color) {
    drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center = c, radius = r), radius = r, center = c)
}

@Composable
private fun OrbitChip(icon: LucideIcon, label: String, modifier: Modifier) {
    Row(
        modifier.shadow(8.dp, RoundedCornerShape(50), ambientColor = Color.Black.copy(alpha = 0.1f), spotColor = Color.Black.copy(alpha = 0.15f))
            .clip(RoundedCornerShape(50)).background(Paper).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(icon, null, tint = RC.Accent, size = 15.dp, strokeWidth = 2.2f)
        Box(Modifier.width(6.dp))
        Text(label, style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = Ink)
    }
}

// ─────────────────────────────── Captions ───────────────────────────────

private val captionLines = listOf(
    listOf("THIS", "IS", "HOW", "YOU", "GO", "VIRAL"),
    listOf("YAAR", "YE", "TRICK", "KAMAAL", "HAI"),
    listOf("STOP", "EDITING", "FOR", "HOURS"),
)
private val captionColors = listOf(RC.Accent, Sun, Blue)
private val captionStyles = listOf("Bold Pop", "Sun Sweep", "Box Slide")

@Composable
fun CaptionsMotion() {
    val per = 3400L
    val t by rememberLoopClock(per * captionLines.size)
    val line = (t / per).toInt()
    val lt = (t % per).toFloat()
    val words = captionLines[line]
    val wordMs = 2600f / words.size
    val active = (lt / wordMs).toInt().coerceAtMost(words.lastIndex)
    Column(Modifier.fillMaxSize().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // Style pills
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            captionStyles.forEachIndexed { i, name ->
                val on = i == line
                Text(
                    name,
                    style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = if (on) OnInk else Ink,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Ink else Paper).padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // Two lines of up to three words
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                words.chunked(3).forEachIndexed { row, chunk ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        chunk.forEachIndexed { k, wd ->
                            val i = row * 3 + k
                            val appear = c01((lt - i * wordMs) / 180f)
                            CapWord(wd, i == active, captionColors[line], size = 34, visible = appear)
                        }
                    }
                }
            }
        }
        // Waveform with playhead
        Canvas(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(Paper).padding(horizontal = 12.dp, vertical = 10.dp)) {
            val n = 46
            val bw = size.width / n
            val head = c01(lt / 2600f)
            for (i in 0 until n) {
                val amp = 0.25f + 0.75f * (0.5f + 0.5f * sin(i * 0.9f + line * 2f)) * (0.6f + 0.4f * sin(i * 0.31f))
                val hh = size.height * amp
                val played = i / n.toFloat() <= head
                drawRoundRect(
                    if (played) Ink else RC.SwitchOff,
                    topLeft = Offset(i * bw + bw * 0.2f, (size.height - hh) / 2f),
                    size = Size(bw * 0.6f, hh),
                    cornerRadius = CornerRadius(bw * 0.3f),
                )
            }
            drawLine(RC.Accent, Offset(size.width * head, -4f), Offset(size.width * head, size.height + 4f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

// ─────────────────────────────── Cuts + zoom ───────────────────────────────

@Composable
fun CutsMotion() {
    val t by rememberLoopClock(5200)
    val tf = t.toFloat()
    val mark = ease((tf - 700f) / 350f)          // silences turn red
    val cut = ease((tf - 1400f) / 700f)          // silences collapse
    val zoom = if (tf in 2400f..4600f) 1f + 0.4f * ease((tf - 2400f) / 380f) - 0.4f * ease((tf - 4100f) / 400f) else 1f
    val fade = 1f - ease((tf - 4800f) / 300f)
    Column(Modifier.fillMaxSize().padding(18.dp).graphicsLayer { alpha = fade.coerceAtLeast(0.15f) }, horizontalAlignment = Alignment.CenterHorizontally) {
        // Punch-in viewfinder
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(210.dp, 150.dp).graphicsLayer { scaleX = 2f - zoom; scaleY = 2f - zoom }) {
                val l = 26.dp.toPx(); val sw = 3.dp.toPx()
                val c = Ink.copy(alpha = 0.7f)
                listOf(Offset(0f, 0f) to Offset(1f, 1f), Offset(size.width, 0f) to Offset(-1f, 1f), Offset(0f, size.height) to Offset(1f, -1f), Offset(size.width, size.height) to Offset(-1f, -1f))
                    .forEach { (p, d) ->
                        drawLine(c, p, p + Offset(l * d.x, 0f), sw, StrokeCap.Round)
                        drawLine(c, p, p + Offset(0f, l * d.y), sw, StrokeCap.Round)
                    }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom }) {
                CapWord("THE", false, size = 26)
                CapWord("SECRET", zoom > 1.05f, RC.Accent, size = 38)
            }
            if (zoom > 1.05f) Text(
                "ZOOM",
                style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.1.em),
                color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(50)).background(RC.Accent).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        // Timeline: speech / silence / speech / silence / speech
        val segs = listOf(1.3f to false, 0.7f to true, 1.0f to false, 0.55f to true, 1.2f to false)
        Canvas(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp)).background(Paper).padding(10.dp)) {
            val full = segs.sumOf { it.first.toDouble() }.toFloat()
            val scale = size.width / full // keep the scale so the gaps visibly close
            var x = 0f
            segs.forEachIndexed { si, (w, silent) ->
                val ww = (if (silent) w * (1f - cut) else w) * scale
                if (ww > 0.5f) {
                    val bars = (ww / 7.dp.toPx()).toInt().coerceAtLeast(1)
                    val bw = ww / bars
                    for (b in 0 until bars) {
                        val amp = if (silent) 0.12f else 0.3f + 0.7f * (0.5f + 0.5f * sin((si * 7 + b) * 1.3f))
                        val hh = size.height * amp
                        val col = if (silent) lerp(Color(0xFFBDBDC4), RC.Danger, mark) else Ink
                        drawRoundRect(col, Offset(x + b * bw + bw * 0.18f, (size.height - hh) / 2f), Size(bw * 0.64f, hh), CornerRadius(bw * 0.3f))
                    }
                }
                x += ww
            }
        }
        val saved = 3.4f * cut
        Text(
            if (cut > 0.02f) "−%.1fs of dead air".format(saved) else "Finding pauses…",
            style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = if (cut > 0.02f) RC.Danger else RC.TextSecondary,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t,
)

// ─────────────────────────────── Graphics ───────────────────────────────

private val chartPoints = listOf(0.1f, 0.16f, 0.12f, 0.22f, 0.2f, 0.34f, 0.3f, 0.46f, 0.41f, 0.58f, 0.54f, 0.72f, 0.68f, 0.9f)

@Composable
fun GraphicsMotion() {
    val t by rememberLoopClock(6000)
    val tf = t.toFloat()
    val draw = ease((tf - 300f) / 2200f)
    val out = 1f - ease((tf - 5500f) / 400f)
    val value = 100_000f + (1_500_000f - 100_000f) * draw
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
        // Line chart card
        Column(
            Modifier.fillMaxWidth().graphicsLayer { alpha = out }
                .shadow(14.dp, RoundedCornerShape(22.dp), ambientColor = Color.Black.copy(alpha = 0.1f), spotColor = Color.Black.copy(alpha = 0.14f))
                .clip(RoundedCornerShape(22.dp)).background(Paper).padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("REVENUE", style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.08.em), color = RC.TextSecondary)
                    Text(
                        if (value >= 1_000_000f) "$%.2fM".format(value / 1_000_000f) else "$%dK".format((value / 1000f).toInt()),
                        style = RCType.ScreenTitle.copy(fontSize = 32.sp, fontWeight = FontWeight.Black, fontFamily = Geist),
                        color = Ink,
                    )
                }
                Text(
                    "▲ ${(1400 * draw).toInt()}%",
                    style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = FontWeight.Black),
                    color = Green,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Green.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            Box(Modifier.height(10.dp))
            Canvas(Modifier.fillMaxWidth().height(130.dp)) { lineChart(chartPoints, draw, Green) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("JAN", "MAR", "MAY", "JUL", "SEP").forEach { Text(it, style = RCType.NavLabel.copy(fontSize = 10.sp), color = RC.TextTertiary) }
            }
        }
        Box(Modifier.height(14.dp))
        // Other designs
        val kinds = listOf(Lucide.TrendingUp to "Line", Lucide.Hash to "Counter", Lucide.ListOrdered to "Steps", Lucide.Target to "Progress")
        val sel = ((tf / 1500f).toInt()) % kinds.size
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kinds.forEachIndexed { i, (icon, label) ->
                val on = i == sel
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) Ink else Paper)
                        .border(1.dp, if (on) Ink else RC.Border, RoundedCornerShape(14.dp)).padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LIcon(icon, null, tint = if (on) OnInk else Ink, size = 18.dp, strokeWidth = 2.2f)
                    Text(label, style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = if (on) OnInk else Ink)
                }
            }
        }
    }
}

/** Crypto-style line chart drawn up to [progress], with a gradient fill and a glowing head. */
fun DrawScope.lineChart(points: List<Float>, progress: Float, color: Color) {
    val w = size.width; val h = size.height
    // grid
    for (i in 0..3) {
        val y = h * i / 3f
        drawLine(RC.Divider, Offset(0f, y), Offset(w, y), 1.dp.toPx())
    }
    val path = Path()
    points.forEachIndexed { i, v ->
        val x = w * i / (points.size - 1)
        val y = h - v * h
        if (i == 0) path.moveTo(x, y) else {
            val px = w * (i - 1) / (points.size - 1)
            val py = h - points[i - 1] * h
            val mx = (px + x) / 2f
            path.cubicTo(mx, py, mx, y, x, y)
        }
    }
    val pm = PathMeasure().apply { setPath(path, false) }
    val partial = Path()
    val len = pm.length * c01(progress)
    pm.getSegment(0f, len, partial, true)
    val head = pm.getPosition(len.coerceAtLeast(0.01f))
    // fill under the drawn part
    val fill = Path().apply {
        addPath(partial)
        lineTo(head.x, h); lineTo(0f, h); close()
    }
    drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f)), startY = 0f, endY = h))
    drawPath(partial, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    if (progress > 0.01f) {
        drawCircle(color.copy(alpha = 0.22f), radius = 10.dp.toPx(), center = head)
        drawCircle(Color.White, radius = 5.dp.toPx(), center = head)
        drawCircle(color, radius = 3.5.dp.toPx(), center = head)
    }
}

// ─────────────────────────────── B-roll ───────────────────────────────

@Composable
fun BRollMotion() {
    val t by rememberLoopClock(6400)
    val tf = t.toFloat()
    val picks = listOf(0, 2, 4)
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        // Gallery grid
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) { r ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { c ->
                        val i = r * 3 + c
                        val k = picks.indexOf(i)
                        val picked = k >= 0 && tf > 500f + k * 650f
                        val pop = if (k >= 0) backOut((tf - 500f - k * 650f) / 300f) else 0f
                        Box(Modifier.weight(1f).fillMaxSize()) {
                            Scene(i, Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).border(if (picked) 3.dp else 0.dp, RC.Accent, RoundedCornerShape(14.dp)))
                            if (picked) Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).graphicsLayer { scaleX = pop; scaleY = pop }
                                    .clip(CircleShape).background(RC.Accent),
                                contentAlignment = Alignment.Center,
                            ) { LIcon(Lucide.Check, null, tint = Color.White, size = 13.dp, strokeWidth = 3f) }
                        }
                    }
                }
            }
        }
        Box(Modifier.height(14.dp))
        // Timeline: speech track + B-roll track with suggested slots
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Paper).padding(12.dp)) {
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val n = 40; val bw = size.width / n
                for (i in 0 until n) {
                    val hh = size.height * (0.3f + 0.7f * (0.5f + 0.5f * sin(i * 1.1f)) * (0.5f + 0.5f * cos(i * 0.37f)))
                    drawRoundRect(Ink.copy(alpha = 0.8f), Offset(i * bw + bw * 0.2f, (size.height - hh) / 2f), Size(bw * 0.6f, hh), CornerRadius(bw * 0.3f))
                }
            }
            Box(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(RC.Surface), contentAlignment = Alignment.Center) {
                    LIcon(Lucide.VolumeX, "Muted", size = 14.dp, tint = RC.TextSecondary)
                }
                listOf("office" to 1.2f, "" to 0.5f, "product" to 1f, "" to 0.4f, "growth" to 1.1f).let { slots ->
                    var pickIdx = 0
                    slots.forEach { (label, wgt) ->
                        if (label.isEmpty()) Box(Modifier.weight(wgt)) else {
                            val k = pickIdx++
                            val fill = ease((tf - 2600f - k * 500f) / 350f)
                            Box(Modifier.weight(wgt).fillMaxSize()) {
                                Box(
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(RC.BrollFill.copy(alpha = 0.6f))
                                        .border(1.5.dp, RC.BrollBorder, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { Text(label, style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = RC.BrollText) }
                                Scene(
                                    picks[k],
                                    Modifier.fillMaxSize().graphicsLayer { alpha = fill; scaleX = 0.7f + 0.3f * fill; scaleY = 0.7f + 0.3f * fill; translationY = (1f - fill) * -60f }
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Flat illustrated "photos" for the gallery. */
@Composable
private fun Scene(kind: Int, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        when (kind % 6) {
            0 -> { // office: desk + laptop
                drawRect(Color(0xFFF3E6D3)); drawRect(Color(0xFFB98B5E), Offset(0f, h * 0.68f), Size(w, h * 0.32f))
                drawRoundRect(Color(0xFF2B2B33), Offset(w * 0.25f, h * 0.36f), Size(w * 0.5f, h * 0.32f), CornerRadius(6f))
                drawRect(Color(0xFF7CC4FF), Offset(w * 0.29f, h * 0.4f), Size(w * 0.42f, h * 0.24f))
            }
            1 -> { // city
                drawRect(Brush.verticalGradient(listOf(Color(0xFF9DB7D8), Color(0xFFDCE6F2))))
                listOf(0.05f to 0.5f, 0.25f to 0.3f, 0.45f to 0.45f, 0.65f to 0.25f, 0.82f to 0.4f).forEach { (x, top) ->
                    drawRect(Color(0xFF4A5A74), Offset(w * x, h * top), Size(w * 0.16f, h * (1f - top)))
                }
            }
            2 -> { // product box
                drawRect(Color(0xFFFFE3D6))
                drawCircle(Color(0xFFFFC2A8), radius = w * 0.34f, center = Offset(w * 0.5f, h * 0.5f))
                drawRoundRect(RC.Accent, Offset(w * 0.32f, h * 0.32f), Size(w * 0.36f, h * 0.4f), CornerRadius(8f))
                drawRect(Color.White.copy(alpha = 0.8f), Offset(w * 0.32f, h * 0.44f), Size(w * 0.36f, h * 0.05f))
            }
            3 -> { // mountains
                drawRect(Brush.verticalGradient(listOf(Color(0xFFFFD9A8), Color(0xFFFFF1DE))))
                drawCircle(Sun, radius = w * 0.12f, center = Offset(w * 0.72f, h * 0.3f))
                val p = Path().apply { moveTo(0f, h); lineTo(w * 0.35f, h * 0.45f); lineTo(w * 0.6f, h * 0.75f); lineTo(w * 0.8f, h * 0.55f); lineTo(w, h); close() }
                drawPath(p, Color(0xFF5E7C6B))
            }
            4 -> { // growth chart on screen
                drawRect(Color(0xFFE8EEFF))
                drawRoundRect(Color.White, Offset(w * 0.12f, h * 0.18f), Size(w * 0.76f, h * 0.64f), CornerRadius(8f))
                listOf(0.25f, 0.4f, 0.55f, 0.8f).forEachIndexed { i, v ->
                    drawRect(Blue, Offset(w * (0.2f + i * 0.16f), h * (0.75f - v * 0.5f)), Size(w * 0.1f, h * v * 0.5f))
                }
            }
            else -> { // coffee
                drawRect(Color(0xFFDCEFE6))
                drawRoundRect(Color.White, Offset(w * 0.3f, h * 0.38f), Size(w * 0.34f, h * 0.36f), CornerRadius(8f))
                drawCircle(Color.White, radius = w * 0.08f, center = Offset(w * 0.68f, h * 0.54f), style = Stroke(w * 0.04f))
                drawRect(Color(0xFF6B4A33), Offset(w * 0.33f, h * 0.41f), Size(w * 0.28f, h * 0.06f))
            }
        }
    }
}

// ─────────────────────────────── Progress ring ───────────────────────────────

@Composable
fun RingProgress(progress: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sw = 12.dp.toPx()
        val r = size.minDimension / 2f - sw
        val tl = Offset(center.x - r, center.y - r)
        drawCircle(RC.Surface, radius = r, center = center, style = Stroke(sw))
        drawArc(
            Brush.sweepGradient(listOf(RC.Accent, Color(0xFFFF7A45), RC.Accent), center = center),
            -90f, 360f * c01(progress), false, tl, Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round),
        )
    }
}

// ─────────────────────────────── Manual editor ───────────────────────────────

/**
 * The editor in three moves on a mini timeline: the playhead stops and the clip splits, the second
 * part is sped up to 2× and gets shorter, then a pop-up's edge is dragged to make it last longer.
 */
@Composable
fun EditorMotion() {
    val t by rememberLoopClock(6400)
    val tf = t.toFloat()
    val head = ease(tf / 1100f) * 0.52f                       // playhead runs to the split point
    val split = backOut((tf - 1200f) / 420f)                   // gap opens
    val select = ease((tf - 2100f) / 250f)                     // second part selected
    val speed = ease((tf - 2500f) / 650f)                      // and sped up: half as long
    val stretch = ease((tf - 3700f) / 900f)                    // pop-up edge dragged out
    val fade = 1f - ease((tf - 5900f) / 400f)
    val phase = when { tf < 2100f -> 0; tf < 3600f -> 1; else -> 2 }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp).graphicsLayer { alpha = fade.coerceAtLeast(0.12f) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // What just happened, as a chip.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = phase,
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(260), 0.85f)) togetherWith (fadeOut(tween(160)) + scaleOut(tween(160), 0.9f)) },
                label = "editorChip",
            ) { p ->
                val (icon, label) = when (p) {
                    0 -> Lucide.Split to "Split at the playhead"
                    1 -> Lucide.Gauge to "Speed 2×"
                    else -> Lucide.Type to "Pop-up lasts longer"
                }
                Row(
                    Modifier.shadow(10.dp, RoundedCornerShape(50), ambientColor = Color.Black.copy(alpha = 0.1f), spotColor = Color.Black.copy(alpha = 0.15f))
                        .clip(RoundedCornerShape(50)).background(Paper).padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(icon, null, tint = RC.Accent, size = 20.dp, strokeWidth = 2.2f)
                    Box(Modifier.width(10.dp))
                    Text(label, style = RCType.BodyRow.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = Ink)
                }
            }
        }
        // The timeline: a video lane and a pop-up lane.
        val accent = RC.Accent
        val ink = Ink
        val laneBg = RC.Surface
        Canvas(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp)).background(Paper).padding(14.dp)) {
            val w = size.width
            val laneH = 46.dp.toPx()
            val r = CornerRadius(10.dp.toPx())
            val gap = 8.dp.toPx() * c01(split)
            val cut = w * 0.52f
            val rightFull = w - cut - 2.dp.toPx()
            val rightW = rightFull * (1f - 0.5f * speed)
            // Video lane
            val y0 = 6.dp.toPx()
            fun drawClip(x: Float, cw: Float, sel: Float) {
                if (cw <= 1f) return
                drawRoundRect(ink.copy(alpha = 0.86f), Offset(x, y0), Size(cw, laneH), r)
                // Frame strips, like thumbnails.
                val n = (cw / 22.dp.toPx()).toInt()
                for (i in 1..n) {
                    val xx = x + i * cw / (n + 1)
                    drawLine(Color.White.copy(alpha = 0.12f), Offset(xx, y0 + 6f), Offset(xx, y0 + laneH - 6f), 1.dp.toPx())
                }
                if (sel > 0f) {
                    drawRoundRect(accent.copy(alpha = sel), Offset(x, y0), Size(cw, laneH), r, style = Stroke(3.dp.toPx()))
                    val hw = 7.dp.toPx()
                    drawRoundRect(accent.copy(alpha = sel), Offset(x - 1f, y0), Size(hw, laneH), r)
                    drawRoundRect(accent.copy(alpha = sel), Offset(x + cw - hw + 1f, y0), Size(hw, laneH), r)
                }
            }
            drawClip(0f, if (split > 0f) cut - gap / 2f else w, 0f)
            if (split > 0f) drawClip(cut + gap / 2f, rightW - gap / 2f, select)
            // Pop-up lane
            val y1 = y0 + laneH + 12.dp.toPx()
            val popX = w * 0.18f
            val popW = w * (0.28f + 0.34f * stretch)
            drawRoundRect(laneBg, Offset(0f, y1), Size(w, laneH * 0.7f), r)
            drawRoundRect(accent.copy(alpha = 0.22f), Offset(popX, y1), Size(popW, laneH * 0.7f), r)
            drawRoundRect(accent, Offset(popX, y1), Size(popW, laneH * 0.7f), r, style = Stroke(if (phase == 2) 2.5.dp.toPx() else 1.dp.toPx()))
            if (phase == 2) drawRoundRect(accent, Offset(popX + popW - 6.dp.toPx(), y1), Size(6.dp.toPx(), laneH * 0.7f), r)
            // Playhead
            val px = w * head
            drawLine(accent, Offset(px, 0f), Offset(px, size.height), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(accent, 5.dp.toPx(), Offset(px, 2.dp.toPx()))
        }
        Text(
            "Trim · Split · Speed · Drag to resize",
            style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = RC.TextSecondary,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

// ─────────────────────────────── Edio Spark ───────────────────────────────

private const val SparkAsk = "Make the captions bigger and add a hook"

/** A short chat: the person asks, Spark thinks, then answers with the changes it made. */
@Composable
fun SparkMotion(name: String) {
    val t by rememberLoopClock(7200)
    val tf = t.toFloat()
    val typed = (SparkAsk.length * c01((tf - 300f) / 1500f)).toInt()
    val sent = ease((tf - 1950f) / 260f)
    val thinking = tf in 2300f..3400f
    val reply = ease((tf - 3400f) / 350f)
    val check1 = ease((tf - 3900f) / 300f)
    val check2 = ease((tf - 4200f) / 300f)
    val fade = 1f - ease((tf - 6700f) / 400f)
    Column(
        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp).graphicsLayer { alpha = fade.coerceAtLeast(0.12f) },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (sent > 0f) Box(Modifier.fillMaxWidth().graphicsLayer { alpha = sent; translationY = (1f - sent) * 30f }, contentAlignment = Alignment.CenterEnd) {
                    Text(
                        SparkAsk, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = Ink,
                        modifier = Modifier.width(230.dp)
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp))
                            .background(RC.SurfaceRaised).padding(horizontal = 15.dp, vertical = 10.dp),
                    )
                }
                if (tf >= 2300f) Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(Brush.linearGradient(listOf(RC.Accent, RC.AccentSoft))),
                            contentAlignment = Alignment.Center,
                        ) { LIcon(Lucide.Sparkles, null, tint = Color.White, size = 12.dp, strokeWidth = 2.2f) }
                        Box(Modifier.width(8.dp))
                        Text(name, style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = Ink)
                    }
                    Column(Modifier.padding(start = 30.dp, top = 6.dp)) {
                        if (thinking) Row(verticalAlignment = Alignment.CenterVertically) {
                            repeat(3) { i ->
                                val d = ((tf - 2300f) / 380f - i).let { ((it % 3f) + 3f) % 3f }
                                Box(Modifier.padding(end = 4.dp).size(7.dp).graphicsLayer { alpha = if (d < 1f) 1f - d * 0.6f else 0.4f }.clip(CircleShape).background(RC.TextSecondary))
                            }
                        } else {
                            Text(
                                "Done. The captions are bigger and the video opens with a hook.",
                                style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = Ink,
                                modifier = Modifier.graphicsLayer { alpha = reply },
                            )
                            Box(Modifier.height(8.dp))
                            listOf("Bigger captions" to check1, "Hook title added" to check2).forEach { (label, a) ->
                                Row(Modifier.padding(vertical = 3.dp).graphicsLayer { alpha = a; translationX = (1f - a) * 24f }, verticalAlignment = Alignment.CenterVertically) {
                                    LIcon(Lucide.Check, null, tint = RC.Accent, size = 15.dp, strokeWidth = 2.8f)
                                    Box(Modifier.width(8.dp))
                                    Text(label, style = RCType.Meta.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = Ink)
                                }
                            }
                        }
                    }
                }
            }
        }
        // The message bar, with the text being typed until it's sent.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Paper).border(1.dp, RC.Border, RoundedCornerShape(24.dp))
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val draft = if (sent > 0f) "" else SparkAsk.take(typed)
            Text(
                draft.ifEmpty { "Message $name" }, maxLines = 1,
                style = RCType.BodyRow.copy(fontSize = 15.sp), color = if (draft.isEmpty()) RC.TextTertiary else Ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(if (draft.isNotEmpty()) RC.Accent else RC.SurfaceRaised),
                contentAlignment = Alignment.Center,
            ) { LIcon(Lucide.ArrowUp, null, tint = if (draft.isNotEmpty()) Color.White else RC.TextTertiary, size = 17.dp, strokeWidth = 2.6f) }
        }
    }
}
