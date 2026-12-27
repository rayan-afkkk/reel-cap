package com.reelcap.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

/** Pill segmented control whose thumb slides between options with a spring. */
@Composable
fun <T> PillSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: (T) -> String = { it.toString() },
    locked: (T) -> Boolean = { false },
    height: androidx.compose.ui.unit.Dp = 46.dp,
) {
    val haptic = rememberHaptic()
    val index = options.indexOf(selected).coerceAtLeast(0)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RCShapes.Pill)
            .background(RC.SegmentTrack)
            .border(1.dp, RC.Border, RCShapes.Pill)
            .padding(5.dp),
    ) {
        val segment = maxWidth / options.size
        val offset by animateDpAsState(
            segment * index,
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "thumb",
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .clip(RCShapes.Pill)
                .background(RC.SegmentThumb)
                .border(1.dp, RC.Border, RCShapes.Pill),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { i, option ->
                val isSel = i == index
                val color by animateColorAsState(if (isSel) RC.TextPrimary else RC.TextTertiary, label = "segText")
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RCShapes.Pill)
                        .semantics { this.selected = isSel }
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) {
                            if (!isSel) { haptic.tick(); onSelect(option) }
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label(option), style = RCType.Button.copy(fontSize = 14.sp, fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium), color = color)
                    if (locked(option)) {
                        HSpacer(4.dp)
                        LIcon(com.reelcap.app.ui.icons.Lucide.Lock, null, tint = color, size = 13.dp)
                    }
                }
            }
        }
    }
}

/** 46×28 switch: Accent when on, SwitchOff when off, cream knob. */
@Composable
fun RCSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, description: String? = null) {
    val haptic = rememberHaptic()
    val track by animateColorAsState(if (checked) RC.Accent else RC.SwitchOff, label = "track")
    val knob by animateDpAsState(if (checked) 21.dp else 3.dp, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), label = "knob")
    Box(
        modifier
            .size(width = 54.dp, height = 44.dp)
            .semantics { if (description != null) contentDescription = description }
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Switch) {
                haptic.tick(); onCheckedChange(!checked)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 46.dp, height = 28.dp)
                .clip(RCShapes.Pill)
                .background(if (enabled) track else track.copy(alpha = 0.4f)),
        ) {
            Box(
                Modifier
                    .offset(x = knob, y = 3.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

enum class ButtonKind { Accent, Cream, Surface }

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: ButtonKind = ButtonKind.Accent,
    icon: LucideIcon? = null,
    loading: Boolean = false,
) {
    val bg = when (kind) {
        ButtonKind.Accent -> RC.Accent
        ButtonKind.Cream -> RC.TextPrimary
        ButtonKind.Surface -> RC.Surface
    }
    val fg = when (kind) {
        ButtonKind.Accent -> Color.White
        ButtonKind.Cream -> RC.OnInk
        ButtonKind.Surface -> RC.TextPrimary
    }
    val alpha by animateFloatAsState(if (enabled) 1f else 0.4f, label = "btnAlpha")
    Row(
        modifier
            .fillMaxWidth()
            .pressScale(enabled = enabled && !loading, onClick = onClick)
            .clip(RCShapes.Button)
            .background(bg.copy(alpha = bg.alpha * alpha))
            .then(if (kind == ButtonKind.Surface) Modifier.border(1.dp, RC.Border, RCShapes.Button) else Modifier)
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = fg, strokeWidth = 2.dp)
        } else {
            if (icon != null) {
                LIcon(icon, null, tint = fg.copy(alpha = alpha), size = 18.dp, strokeWidth = 2f)
                HSpacer(8.dp)
            }
            Text(text, style = RCType.Button, color = fg.copy(alpha = alpha))
        }
    }
}

/** 6dp rounded progress bar. */
@Composable
fun RCProgressBar(progress: Float, modifier: Modifier = Modifier, color: Color = RC.Accent, track: Color = RC.SurfaceRaised, height: androidx.compose.ui.unit.Dp = 6.dp) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessLow), label = "progress")
    Box(modifier.fillMaxWidth().height(height).clip(RCShapes.Pill).background(track)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(RCShapes.Pill).background(color))
    }
}

/** Filter chip: selected = cream bg + black text. */
@Composable
fun RCChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bg by animateColorAsState(if (selected) RC.TextPrimary else RC.Surface, label = "chipBg")
    val fg by animateColorAsState(if (selected) RC.OnInk else RC.TextSecondary, label = "chipFg")
    val haptic = rememberHaptic()
    Box(
        modifier
            .height(38.dp)
            .pressScale(scaleTo = 0.94f) { haptic.tick(); onClick() }
            .clip(RCShapes.Pill)
            .background(bg)
            .border(1.dp, if (selected) Color.Transparent else RC.Border, RCShapes.Pill)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = RCType.Button.copy(fontSize = 14.sp), color = fg)
    }
}

/** A thin accent track with a round white knob that swells a little under the finger. */
@Composable
fun RCSlider(
    value: Float, onValueChange: (Float) -> Unit, valueRange: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, steps: Int = 0,
    /** Where the coloured part starts, for values that go both ways; the left end if null. */
    from: Float? = null,
    onFinished: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val held by source.collectIsDraggedAsState()
    val pressed by source.collectIsPressedAsState()
    val knob by animateDpAsState(if (held || pressed) 26.dp else 22.dp, spring(stiffness = Spring.StiffnessMedium), label = "knob")
    // An empty range would leave the knob nowhere.
    val range = if (valueRange.endInclusive > valueRange.start) valueRange else valueRange.start..(valueRange.start + 1f)
    fun part(v: Float) = ((v - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onValueChange,
        valueRange = range,
        steps = steps,
        onValueChangeFinished = onFinished,
        modifier = modifier.height(40.dp),
        interactionSource = source,
        thumb = {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(knob).shadow(4.dp, CircleShape).clip(CircleShape).background(Color.White).border(0.5.dp, Color.Black.copy(alpha = 0.12f), CircleShape))
            }
        },
        track = {
            val off = RC.SwitchOff
            val on = RC.Accent
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                drawRoundRect(off, cornerRadius = r)
                val x0 = part(from ?: range.start) * size.width
                val x1 = part(value) * size.width
                drawRoundRect(on, androidx.compose.ui.geometry.Offset(minOf(x0, x1), 0f), androidx.compose.ui.geometry.Size(kotlin.math.abs(x1 - x0), size.height), r)
            }
        },
    )
}

/** A named slider with its value on the right. */
@Composable
fun LabeledSlider(
    label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onDone: () -> Unit,
    modifier: Modifier = Modifier, icon: LucideIcon? = null, enabled: Boolean = true, from: Float? = null,
) {
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                LIcon(icon, null, size = 16.dp, tint = if (enabled) RC.TextSecondary else RC.TextTertiary)
                HSpacer(8.dp)
            }
            Text(label, style = RCType.BodyRow.copy(fontSize = 14.sp), color = if (enabled) RC.TextPrimary else RC.TextTertiary, modifier = Modifier.weight(1f))
            Text(value, style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = if (enabled) RC.AccentSoft else RC.TextTertiary)
        }
        RCSlider(v, { if (enabled) onChange(it) }, range, from = from, onFinished = onDone)
    }
}

/** Small pill (e.g. "BEST VALUE"). */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, bg: Color = RC.TextPrimary, fg: Color = RC.OnInk) {
    Box(modifier.clip(RCShapes.Pill).background(bg).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(text, style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = fg)
    }
}
