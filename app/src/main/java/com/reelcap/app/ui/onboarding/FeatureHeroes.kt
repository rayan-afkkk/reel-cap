package com.reelcap.app.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.ui.components.GlassTag
import com.reelcap.app.ui.components.PhoneFrame
import com.reelcap.app.ui.components.glass
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.Geist
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType

private fun c01(x: Float) = x.coerceIn(0f, 1f)
private fun ease(x: Float) = CaptionTimeline.easeInOut(c01(x))

private val onVideo = TextStyle(
    fontFamily = Geist, fontWeight = FontWeight.Black, fontSize = 17.sp, color = Color.White, letterSpacing = (-0.01).em,
    shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 2f), 8f),
)

/** One caption line burnt onto a mock video, with one word in a red box. */
@Composable
fun VideoCaption(words: List<String>, highlight: Int, modifier: Modifier = Modifier, size: Float = 17f) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        words.forEachIndexed { i, w ->
            val st = onVideo.copy(fontSize = size.sp)
            if (i == highlight) {
                Box(Modifier.clip(RoundedCornerShape(5.dp)).background(RC.Accent).padding(horizontal = 4.dp)) { Text(w, style = st) }
            } else Text(w, style = st)
        }
    }
}

/** Glass chip with a red icon, for labelling what an illustration shows. */
@Composable
fun FeatureChip(icon: LucideIcon, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.height(34.dp).glass(RoundedCornerShape(17.dp), elevation = 6.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(icon, null, tint = RC.Accent, size = 15.dp, strokeWidth = 2.2f)
        Box(Modifier.width(6.dp))
        Text(text, style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary, maxLines = 1)
    }
}

// ---------------------------------------------------------------- Graphics

/** "You said …" card, then the chart that line turns into, counting up on a mock reel. */
@Composable
fun GraphicsHero(active: Boolean) {
    val t by rememberLoopClock(4600, active)
    val tf = t.toFloat()
    val grow = ease((tf - 700f) / 1300f)
    val pop = CaptionRenderer.popCurve((t - 450).coerceAtLeast(0))
    val value = 100_000 + (1_400_000 * grow)
    val shown = if (value >= 1_000_000) "$" + String.format(java.util.Locale.US, "%.1fM", value / 1_000_000f) else "$" + (value / 1000).toInt() + "K"

    Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LIcon(Lucide.Captions, null, tint = RC.TextSecondary, size = 14.dp, strokeWidth = 2f)
                Box(Modifier.width(6.dp))
                Text("You said", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
            }
            Box(Modifier.height(6.dp))
            val hl = SpanStyle(color = RC.Accent, background = RC.AccentTint, fontWeight = FontWeight.ExtraBold)
            Text(
                buildAnnotatedString {
                    append("“We used to spend ")
                    withStyle(hl) { append("100 grand") }
                    append(" a video. Now it’s ")
                    withStyle(hl) { append("1.5 million") }
                    append(".”")
                },
                style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp),
            )
        }
        Box(Modifier.height(12.dp))
        PhoneFrame(Modifier.weight(1f)) {
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 22.dp).width(132.dp)
                    .graphicsLayer { scaleX = pop; scaleY = pop; alpha = if (t < 450) 0f else 1f }
                    .clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp),
            ) {
                Text("SPEND PER VIDEO", style = RCType.NavLabel.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em), color = RC.TextSecondary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(shown, style = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Black, fontSize = 21.sp, color = RC.TextPrimary, letterSpacing = (-0.02).em))
                    Box(Modifier.width(5.dp))
                    if (grow > 0.98f) Box(Modifier.clip(RoundedCornerShape(4.dp)).background(RC.Accent).padding(horizontal = 4.dp, vertical = 1.dp)) {
                        Text("+1400%", style = RCType.NavLabel.copy(fontSize = 8.sp, fontWeight = FontWeight.Black), color = Color.White)
                    }
                }
                Box(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    listOf(0.16f, 0.3f, 0.46f, 0.68f, 1f).forEachIndexed { i, h ->
                        val hh = if (i == 0) h else h * grow + 0.16f * (1f - grow)
                        Box(Modifier.weight(1f).fillMaxHeight(hh).clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)).background(if (i == 4) RC.Accent else Color(0xFFF3C9C3)))
                    }
                }
            }
            VideoCaption(listOf("NOW", "IT’S", "1.5", "MILLION"), 3, Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp), size = 15f)
        }
        Box(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FeatureChip(Lucide.TrendingUp, "Charts")
            FeatureChip(Lucide.Hash, "Counters")
            FeatureChip(Lucide.ListOrdered, "Steps")
        }
    }
}

// ---------------------------------------------------------------- B-roll

/** Simple flat scenes standing in for gallery photos. */
@Composable
private fun SceneTile(kind: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun r(c: Long, x: Float, y: Float, ww: Float, hh: Float) = drawRect(Color(c), Offset(w * x, h * y), Size(w * ww, h * hh))
        when (kind % 6) {
            0 -> { r(0xFFC9D3DC, 0f, 0f, 1f, 1f); r(0xFF8A6E57, 0f, .65f, 1f, .35f); r(0xFF26303D, .23f, .35f, .54f, .28f); r(0xFF5C8BC2, .27f, .38f, .46f, .22f) }
            1 -> { r(0xFF9FB0BF, 0f, 0f, 1f, 1f); r(0xFF4E5C6B, 0f, .58f, 1f, .42f); r(0xFF6B7A8A, .1f, .38f, .23f, .3f); r(0xFF7C8B9B, .43f, .28f, .2f, .4f); r(0xFF6B7A8A, .73f, .43f, .2f, .25f) }
            2 -> { r(0xFFF6C48F, 0f, 0f, 1f, 1f); r(0xFFF2A86B, 0f, .5f, 1f, .5f); r(0xFF3A3550, .03f, .48f, .17f, .52f); r(0xFF4A4362, .23f, .35f, .2f, .65f); r(0xFF3A3550, .47f, .55f, .17f, .45f); r(0xFF4A4362, .67f, .4f, .27f, .6f) }
            3 -> { r(0xFFE3CDB4, 0f, 0f, 1f, 1f); r(0xFF9C6B45, 0f, .68f, 1f, .32f); r(0xFFFFFFFF, .33f, .5f, .34f, .2f); r(0xFF6B4026, .36f, .49f, .28f, .04f) }
            4 -> { r(0xFFDCDCE2, 0f, 0f, 1f, 1f); r(0xFFBFB6A8, 0f, .62f, 1f, .38f); r(0xFF2B2B33, .2f, .38f, .6f, .28f); r(0xFF4A4A55, .13f, .65f, .74f, .05f) }
            else -> { r(0xFFBFD7CF, 0f, 0f, 1f, 1f); r(0xFF5E7F73, 0f, .62f, 1f, .38f); drawCircle(Color(0xFFF7E7B6), w * 0.12f, Offset(w * .73f, h * .22f)) }
        }
    }
}

/** Gallery picker with clips getting ticked, and one of them playing muted over the speaker. */
@Composable
fun BRollHero(active: Boolean) {
    val t by rememberLoopClock(4200, active)
    val picks = listOf(0 to 500L, 1 to 1100L, 4 to 1700L)
    Box(Modifier.fillMaxSize().padding(14.dp)) {
        Column(
            Modifier.align(Alignment.TopStart).fillMaxWidth(0.62f).glass(RoundedCornerShape(20.dp)).padding(10.dp),
        ) {
            Row(Modifier.padding(start = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LIcon(Lucide.Image, null, tint = RC.TextSecondary, size = 14.dp, strokeWidth = 2f)
                Box(Modifier.width(6.dp))
                Text("Your gallery", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
            }
            for (row in 0..1) {
                Row(Modifier.fillMaxWidth().padding(bottom = if (row == 0) 6.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (col in 0..2) {
                        val k = row * 3 + col
                        val at = picks.firstOrNull { it.first == k }?.second
                        val s = if (at == null) 0f else CaptionRenderer.popCurve((t - at).coerceAtLeast(0))
                        Box(Modifier.weight(1f).aspectRatio(0.72f).clip(RoundedCornerShape(10.dp))) {
                            SceneTile(k, Modifier.fillMaxSize())
                            if (at != null && t >= at) Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).graphicsLayer { scaleX = s; scaleY = s }
                                    .clip(CircleShape).background(RC.Accent),
                                contentAlignment = Alignment.Center,
                            ) { LIcon(Lucide.Check, null, tint = Color.White, size = 11.dp, strokeWidth = 3f) }
                        }
                    }
                }
            }
        }
        val show = ease((t - 2100f) / 500f)
        Box(
            Modifier.align(Alignment.BottomEnd).fillMaxHeight(0.7f).aspectRatio(9f / 16f)
                .graphicsLayer { translationY = (1f - show) * 40f; alpha = 0.35f + 0.65f * show }
                .clip(RoundedCornerShape(20.dp)).background(RC.VideoBg),
        ) {
            SceneTile(1, Modifier.fillMaxSize())
            GlassTag("Muted B-roll", Modifier.align(Alignment.TopStart).padding(8.dp), icon = Lucide.VolumeX)
            VideoCaption(listOf("WE", "BUILT", "A", "FACTORY"), 3, Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), size = 12f)
        }
        FeatureChip(Lucide.Download, "Export in HD", Modifier.align(Alignment.BottomStart))
    }
}

/** Soft colour field behind each onboarding illustration, so the glass reads as glass. */
fun heroBackdrop(page: Int): Brush = Brush.linearGradient(
    when (page) {
        0 -> listOf(Color(0xFFF6E7D8), Color(0xFFE8CBB2))
        1 -> listOf(Color(0xFFE5EAF1), Color(0xFFC9D4E2))
        2 -> listOf(Color(0xFFF8E9DA), Color(0xFFEDCDB6))
        else -> listOf(Color(0xFFE2EEEA), Color(0xFFC2D9D2))
    },
)
