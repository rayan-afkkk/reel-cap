package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

/** Space left and right of what a tool panel shows. */
internal val PanelSide = 22.dp

/** The small heading over a group of controls. */
@Composable
internal fun PanelLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextSecondary, modifier = modifier.padding(bottom = 8.dp))

/** One quiet line that says what a tool does, or what to do next. */
@Composable
internal fun PanelHint(text: String, modifier: Modifier = Modifier) =
    Text(text, style = RCType.Meta, color = RC.TextSecondary, modifier = modifier.padding(horizontal = PanelSide))

/** Shown in place of a list that has nothing in it yet. */
@Composable
internal fun PanelEmpty(text: String) =
    Text(text, style = RCType.Body, color = RC.TextTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 26.dp))

/** A scrolling row of pill choices; the chosen one is filled. */
@Composable
internal fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, side: Dp = 0.dp, onPick: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = side),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { options.forEach { o -> ChoicePill(label(o), o == selected) { onPick(o) } } }
}

@Composable
internal fun ChoicePill(label: String, on: Boolean, icon: LucideIcon? = null, onClick: () -> Unit) {
    val ink = if (on) Color.White else RC.TextPrimary
    Row(
        Modifier.pressScale(scaleTo = 0.94f, onClick = onClick).clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) LIcon(icon, null, tint = ink, size = 15.dp)
        Text(label, style = RCType.NavLabel.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = ink, maxLines = 1, softWrap = false)
    }
}

/**
 * Colour dots to swipe through. With [autoLabel] the first choice is a pill that leaves the colour to the app
 * (null).
 */
@Composable
internal fun SwatchRow(colors: List<Int>, selected: Int?, autoLabel: String? = null, side: Dp = 0.dp, onPick: (Int?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = side),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (autoLabel != null) ChoicePill(autoLabel, selected == null) { onPick(null) }
        colors.forEach { argb ->
            val on = selected == argb
            Box(
                Modifier.size(34.dp).pressScale(scaleTo = 0.9f) { onPick(argb) }.clip(CircleShape)
                    .border(if (on) 2.dp else 1.dp, if (on) RC.Accent else RC.Border, CircleShape)
                    .padding(if (on) 4.dp else 0.dp).clip(CircleShape).background(Color(argb))
                    .semantics { contentDescription = "Colour" },
            )
        }
    }
}

/** The colours offered for words, boxes and backgrounds. */
internal val PanelColors: List<Int> = com.reelcap.app.data.CardColors.SWATCHES.map { it.second }
