package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.reelcap.app.ui.theme.RC

/** Frame-synced looping clock in ms (0 until [periodMs]). Pauses when [running] is false. */
@Composable
fun rememberLoopClock(periodMs: Long, running: Boolean = true): State<Long> {
    val time = remember { mutableLongStateOf(0L) }
    LaunchedEffect(running, periodMs) {
        if (!running) return@LaunchedEffect
        val start = withFrameMillis { it } - time.longValue
        while (true) {
            withFrameMillis { now -> time.longValue = (now - start) % periodMs }
        }
    }
    return time
}

/** 9:16 phone mockup with a soft warm "video" gradient. */
@Composable
fun PhoneFrame(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .aspectRatio(9f / 16f)
            .clip(shape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF4A3426), Color(0xFF241A15), RC.PreviewBg),
                    radius = 900f,
                )
            )
            .border(1.5.dp, RC.Border, shape),
        contentAlignment = Alignment.Center,
        content = content,
    )
}
