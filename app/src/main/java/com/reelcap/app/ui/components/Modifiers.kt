package com.reelcap.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Clickable that scales to 0.97 with a spring while pressed. */
fun Modifier.pressScale(
    enabled: Boolean = true,
    scaleTo: Float = 0.97f,
    role: Role? = Role.Button,
    ripple: Boolean = false,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) scaleTo else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = interaction,
            indication = if (ripple) LocalIndication.current else null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

/** Fade + 16dp slide-in on first appearance, staggered by [index] × 40 ms. */
fun Modifier.staggeredAppear(index: Int, key: Any = Unit): Modifier = composed {
    val progress = remember(key) { Animatable(0f) }
    val offsetPx = with(LocalDensity.current) { 16.dp.toPx() }
    LaunchedEffect(key) {
        delay((index.coerceAtMost(12)) * 40L)
        progress.animateTo(1f, tween(320))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * offsetPx
    }
}
