package com.reelcap.app.ui.components

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.Geist
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import java.io.File

/**
 * Frosted glass surface. Meant to sit over a blurred or colourful backdrop: a light veil,
 * a bright 1dp edge and a soft shadow so it floats.
 */
fun Modifier.glass(shape: Shape, strong: Boolean = false, elevation: Dp = 10.dp): Modifier =
    this
        .then(if (elevation > 0.dp) Modifier.shadow(elevation, shape, ambientColor = RC.TextPrimary.copy(alpha = 0.12f), spotColor = RC.TextPrimary.copy(alpha = 0.16f)) else Modifier)
        .clip(shape)
        .background(if (strong) RC.GlassStrong else RC.Glass)
        .border(1.dp, RC.GlassEdge, shape)

/** Dark glass chip for use on top of video frames and thumbnails. */
fun Modifier.glassDark(shape: Shape): Modifier =
    this.clip(shape).background(RC.GlassDark).border(1.dp, Color.White.copy(alpha = 0.22f), shape)

/** Small dark glass pill with optional icon, e.g. a duration on a thumbnail. */
@Composable
fun GlassTag(text: String, modifier: Modifier = Modifier, icon: LucideIcon? = null) {
    Row(
        modifier.height(24.dp).glassDark(RoundedCornerShape(12.dp)).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            LIcon(icon, null, tint = Color.White, size = 12.dp, strokeWidth = 2.2f)
            HSpacer(4.dp)
        }
        Text(text, style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = Color.White)
    }
}

/** "reel" + a tilted red "cap" box, the same way the app highlights a caption word. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, size: TextUnit = 24.sp) {
    val style = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Black, fontSize = size, letterSpacing = (-0.04).em, color = RC.TextPrimary)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("reel", style = style)
        Box(
            Modifier
                .padding(start = 2.dp)
                .rotate(-4f)
                .clip(RoundedCornerShape((size.value / 4).dp))
                .background(RC.Accent)
                .padding(horizontal = (size.value / 5).dp, vertical = 1.dp),
        ) { Text("cap", style = style.copy(color = Color.White)) }
    }
}

/**
 * Full-bleed blurred copy of a frame (or a warm gradient when there is none), with a light veil,
 * so glass controls on top read as frosted.
 */
@Composable
fun BlurredBackdrop(frame: File?, modifier: Modifier = Modifier, veil: Float = 0.25f, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.background(RC.Surface)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(if (RC.dark) listOf(Color(0xFF2A221C), Color(0xFF1A1512), Color(0xFF100D0B)) else listOf(Color(0xFFE9DCC8), Color(0xFFCDB79C), Color(0xFFB9A48C)))))
        if (frame != null) {
            val ctx = LocalContext.current
            val painter = rememberAsyncImagePainter(ImageRequest.Builder(ctx).data(frame).size(160).build())
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(36.dp, BlurredEdgeTreatment.Rectangle) else Modifier
            Image(
                painter, null,
                Modifier.fillMaxSize().graphicsLayer { scaleX = 1.25f; scaleY = 1.25f; alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 1f else 0.55f }.then(blurMod),
                contentScale = ContentScale.Crop,
            )
        }
        Box(Modifier.fillMaxSize().background(RC.Bg.copy(alpha = veil)))
        content()
    }
}
