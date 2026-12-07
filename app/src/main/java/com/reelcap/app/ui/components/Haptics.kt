package com.reelcap.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Whether the user enabled haptics in Settings. */
val LocalHapticsEnabled = compositionLocalOf { true }

fun interface Haptic {
    fun tick()
}

@Composable
fun rememberHaptic(): Haptic {
    val feedback = LocalHapticFeedback.current
    val enabled = LocalHapticsEnabled.current
    return remember(feedback, enabled) {
        Haptic { if (enabled) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
}
