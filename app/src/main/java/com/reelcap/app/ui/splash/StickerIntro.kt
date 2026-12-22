package com.reelcap.app.ui.splash

import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.reelcap.app.R
import com.reelcap.app.ui.theme.RCType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val SplashOrange = Color(0xFFEC3F20)
private val Ink = Color(0xFF1C0D09)

/**
 * The second half of the "sticker peel" splash. The system splash has just flipped the sticker "e" in
 * (avd_sticker_splash); this picks it up at exactly the same spot ([icon], window pixels), lifts it,
 * flips the letters of "edio" up one by one, then fades into the app.
 *
 * [hold] (screenshot runs) stops on the last frame instead of fading out.
 * Drawn outside the app theme on purpose: [icon] is in real pixels, and the theme scales density.
 */
@Composable
fun StickerIntro(icon: RectF, hold: Boolean = false, onDone: () -> Unit) {
    val density = LocalDensity.current
    val lift = remember { Animatable(0f) }
    val letters = remember { List(4) { Animatable(0f) } }
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { lift.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
        letters.forEachIndexed { i, a ->
            launch {
                delay(140L + i * 75L)
                a.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 520f))
            }
        }
        delay(1050)
        if (hold) return@LaunchedEffect // Screenshot runs: keep the last frame.
        alpha.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
        onDone()
    }

    // In the 108-unit drawable the visible "e" spans about 57 units across; its bottom sits at 0.79.
    val markPx = icon.width() * 57f / 108f
    val liftPx = with(density) { 44.dp.toPx() } * lift.value
    val fontPx = markPx * 0.4f
    val wordTop = icon.top + icon.height() * 0.8f + fontPx * 0.12f - liftPx

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                // Leaves by easing forward and fading, so the app underneath comes up softly.
                this.alpha = alpha.value
                val grow = 1f + 0.08f * (1f - alpha.value)
                scaleX = grow; scaleY = grow
            }
            .background(SplashOrange)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .clearAndSetSemantics { },
    ) {
        Image(
            painterResource(R.drawable.ic_sticker_splash), null,
            Modifier
                .offset { IntOffset(icon.left.roundToInt(), (icon.top - liftPx).roundToInt()) }
                .size(with(density) { icon.width().toDp() }, with(density) { icon.height().toDp() }),
        )
        val style = RCType.ScreenTitle.copy(
            color = Color.White,
            fontWeight = FontWeight.Black,
            fontSize = with(density) { fontPx.toSp() },
            lineHeight = with(density) { (fontPx * 1.1f).toSp() },
            letterSpacing = (-0.05).em,
            shadow = Shadow(Ink, Offset(fontPx * 0.075f, fontPx * 0.09f), 0f),
        )
        Row(
            Modifier.fillMaxWidth().offset { IntOffset(0, wordTop.roundToInt()) },
            horizontalArrangement = Arrangement.Center,
        ) {
            "edio".forEachIndexed { i, c ->
                val v = letters[i].value
                Text(
                    c.toString(), style = style,
                    modifier = Modifier.graphicsLayer {
                        rotationX = 90f * (1f - v)
                        this.alpha = v.coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        cameraDistance = 12f * density.density
                    },
                )
            }
        }
    }
}
