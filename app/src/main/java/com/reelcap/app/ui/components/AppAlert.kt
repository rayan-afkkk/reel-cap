package com.reelcap.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType

data class AlertAction(val label: String, val onClick: () -> Unit, val preferred: Boolean = false, val destructive: Boolean = false)

/** Blurs whatever is behind an [AppAlert] (Android 12+; older phones get the dim layer alone). */
@Composable
fun Modifier.alertBlur(showing: Boolean): Modifier {
    val radius by animateFloatAsState(if (showing) 22f else 0f, tween(260), label = "alertBlur")
    return if (radius > 0.5f && android.os.Build.VERSION.SDK_INT >= 31) this.blur(radius.dp) else this
}

/**
 * A centred alert in the style of the phone's system alerts: frosted card, centred title and message,
 * full-width stacked buttons split by hairlines. Pair the content behind it with [alertBlur].
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun AppAlert(
    visible: Boolean,
    title: String,
    message: String,
    actions: List<AlertAction>,
    onDismiss: () -> Unit,
    icon: ImageVector? = null,
    iconTint: Color = RC.Accent,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = visible
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(state, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (android.os.Build.VERSION.SDK_INT >= 31) 0.28f else 0.5f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { },
            contentAlignment = Alignment.Center,
        ) {
            run {
                val card = if (RC.dark) Color(0xF02A2624) else Color(0xF5F6F3EF)
                val hairline = if (RC.dark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.12f)
                Column(
                    Modifier.animateEnterExit(
                        enter = scaleIn(spring(dampingRatio = 0.78f, stiffness = 520f), initialScale = 1.14f),
                        exit = scaleOut(tween(160), targetScale = 0.94f),
                    ).width(284.dp).shadow(30.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(card),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (icon != null) {
                            Box(Modifier.size(46.dp).clip(CircleShape).background(iconTint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                                LIcon(icon, null, tint = iconTint, size = 22.dp)
                            }
                            Box(Modifier.height(12.dp))
                        }
                        Text(
                            title, textAlign = TextAlign.Center, color = RC.TextPrimary,
                            style = RCType.BodyRow.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp),
                        )
                        Box(Modifier.height(6.dp))
                        Text(
                            message, textAlign = TextAlign.Center, color = RC.TextPrimary.copy(alpha = 0.78f),
                            style = RCType.Body.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                        )
                    }
                    actions.forEach { a ->
                        Box(Modifier.fillMaxWidth().height(0.6.dp).background(hairline))
                        val source = remember { MutableInteractionSource() }
                        val pressed by source.collectIsPressedAsState()
                        Box(
                            Modifier.fillMaxWidth().height(48.dp)
                                .background(if (pressed) hairline else Color.Transparent)
                                .clickable(source, indication = null, onClick = a.onClick),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                a.label,
                                color = if (a.destructive) RC.Danger else RC.Accent,
                                style = RCType.BodyRow.copy(fontSize = 16.5.sp, fontWeight = if (a.preferred) FontWeight.Bold else FontWeight.Normal),
                            )
                        }
                    }
                }
            }
        }
    }
}
