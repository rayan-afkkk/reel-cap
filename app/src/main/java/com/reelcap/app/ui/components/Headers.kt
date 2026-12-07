package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCDimens
import com.reelcap.app.ui.theme.RCType

/** 92dp header: big title bottom-left, plain icon actions on the right, 1dp divider. */
@Composable
fun LargeHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .height(92.dp)
            .bottomLine(RC.Divider)
            .padding(start = RCDimens.ScreenPadding, end = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, style = RCType.ScreenTitle, modifier = Modifier.weight(1f), maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Plain icon button (no background), 44dp touch target. */
@Composable
fun HeaderIconButton(icon: LucideIcon, contentDescription: String, onClick: () -> Unit, tint: androidx.compose.ui.graphics.Color = RC.TextPrimary) {
    Box(
        Modifier
            .size(RCDimens.MinTouch)
            .clip(RoundedCornerShape(12.dp))
            .pressScale(scaleTo = 0.9f, ripple = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LIcon(icon, contentDescription, tint = tint, size = 24.dp)
    }
}

/** 64dp sub-screen header with a boxed back button. */
@Composable
fun SubHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(title, style = RCType.SubTitle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
fun BackButton(onBack: () -> Unit, icon: LucideIcon = Lucide.ChevronLeft, description: String = "Back") {
    Box(
        Modifier
            .size(RCDimens.MinTouch)
            .pressScale(scaleTo = 0.92f, role = Role.Button, onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(RC.Surface),
            contentAlignment = Alignment.Center,
        ) { LIcon(icon, description, size = 20.dp) }
    }
}

fun Modifier.bottomLine(color: androidx.compose.ui.graphics.Color, width: androidx.compose.ui.unit.Dp = 1.dp) = drawBehind {
    val w = width.toPx()
    drawLine(color, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
}

fun Modifier.topLine(color: androidx.compose.ui.graphics.Color, width: androidx.compose.ui.unit.Dp = 1.dp) = drawBehind {
    val w = width.toPx()
    drawLine(color, Offset(0f, w / 2), Offset(size.width, w / 2), w)
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = RCType.Section,
        modifier = modifier.padding(start = RCDimens.ScreenPadding, end = RCDimens.ScreenPadding, top = 22.dp, bottom = 6.dp),
    )
}

@Composable
fun HSpacer(w: androidx.compose.ui.unit.Dp) = androidx.compose.foundation.layout.Spacer(Modifier.width(w))

@Composable
fun VSpacer(h: androidx.compose.ui.unit.Dp) = androidx.compose.foundation.layout.Spacer(Modifier.height(h))
