package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.CaptionPlace
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCSlider
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

private data class Spot(val label: String, val x: Float, val y: Float)

private val Spots = listOf(
    Spot("Top", 0.5f, 0.22f),
    Spot("Middle", 0.5f, 0.5f),
    Spot("Lower", 0.5f, 0.72f),
    Spot("Left", 0.32f, 0.62f),
    Spot("Right", 0.68f, 0.62f),
)

/**
 * Where captions sit. "All captions" moves every caption together; "This caption" moves only the one
 * on screen (or selected). Works with dragging and pinching right on the video.
 */
@Composable
fun PositionPanel(vm: EditorViewModel, onDismiss: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scope by vm.placeScope.collectAsStateWithLifecycle()
    val faceProgress by vm.faceProgress.collectAsStateWithLifecycle()
    val haptic = rememberHaptic()
    val project = state.project ?: return

    DisposableEffect(vm) {
        vm.setPositionOpen(true)
        onDispose { vm.setPositionOpen(false) }
    }
    LaunchedEffect(vm) { vm.showACaption() }

    // Recomputed on every edit (state changes) and as the playhead moves to another caption.
    val focusId = if (scope == PlaceScope.ONE) vm.focusGroupId() else null
    val target = if (scope == PlaceScope.ONE) focusId else null
    val place = vm.placeOf(target)
    val ownPlace = focusId != null && project.groups.firstOrNull { it.id == focusId }?.place != null
    val ownCount = project.groups.count { it.place != null }
    val canEdit = scope == PlaceScope.ALL || focusId != null

    fun live(p: CaptionPlace) {
        if (!canEdit) return
        vm.showGuides(PlaceGuides(centerX = kotlin.math.abs(p.x - 0.5f) < 0.005f, lineY = null, showSafe = true))
        vm.placeLive(scope, target, p)
    }
    fun done() { vm.commitLive(); vm.endGuides() }

    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Position")
        Text(
            "Drag captions on the video to move them, pinch to resize. Or use the controls here.",
            style = RCType.Meta, modifier = Modifier.padding(horizontal = 22.dp),
        )
        VSpacer(12.dp)
        Column(Modifier.padding(horizontal = 22.dp)) {
            PillSegmented(
                listOf(PlaceScope.ALL, PlaceScope.ONE), scope,
                { vm.setPlaceScope(it); haptic.tick() },
                label = { if (it == PlaceScope.ALL) "All captions" else "This caption" },
                height = 42.dp,
            )
            VSpacer(6.dp)
            Text(
                when {
                    scope == PlaceScope.ALL && ownCount > 0 -> "Moves every caption, except ${plural(ownCount)} you placed on their own."
                    scope == PlaceScope.ALL -> "Moves every caption at once."
                    focusId == null -> "Play to a caption, or tap one on the video, to move just that one."
                    else -> "Moves only the caption on screen. The rest stay put."
                },
                style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextSecondary,
            )
            VSpacer(14.dp)

            // Quick spots: one tap.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Spots.forEach { spot ->
                    val on = kotlin.math.abs(place.x - spot.x) < 0.02f && kotlin.math.abs(place.y - spot.y) < 0.02f
                    SpotTile(spot, on, enabled = canEdit, modifier = Modifier.weight(1f)) {
                        haptic.tick()
                        vm.setPlace(scope, target, place.copy(x = spot.x, y = spot.y))
                    }
                }
            }
            VSpacer(14.dp)

            SliderRow(Lucide.MoveVertical, "Up and down", "${(place.y * 100).toInt()}%", place.y, 0.08f..0.92f, canEdit, { live(place.copy(y = it)) }, ::done)
            SliderRow(Lucide.AlignCenter, "Left and right", sideLabel(place.x), place.x, 0.12f..0.88f, canEdit, {
                // A little pull towards the middle.
                live(place.copy(x = if (kotlin.math.abs(it - 0.5f) < 0.02f) 0.5f else it))
            }, ::done)
            SliderRow(Lucide.Type, "Size", "${(place.scale * 100).toInt()}%", place.scale, CaptionPlace.MIN_SCALE..CaptionPlace.MAX_SCALE, canEdit, { live(place.copy(scale = it)) }, ::done)

            if (scope == PlaceScope.ONE && focusId != null && ownPlace) {
                VSpacer(6.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Match the others", { haptic.tick(); vm.matchAll(focusId) }, Modifier.weight(1f), kind = ButtonKind.Surface, icon = Lucide.RotateCcw)
                    PrimaryButton("Use for all", { haptic.tick(); vm.useForAll(focusId) }, Modifier.weight(1f), kind = ButtonKind.Surface, icon = Lucide.Users)
                }
            }
            if (scope == PlaceScope.ALL && ownCount > 0) {
                VSpacer(6.dp)
                PrimaryButton("Line up all ${project.groups.size} captions", { haptic.tick(); vm.lineUpAll() }, kind = ButtonKind.Surface, icon = Lucide.AlignCenter)
            }
        }
        VSpacer(6.dp)
        val fp = faceProgress
        if (com.reelcap.app.update.Live.current.flags.keepOffFace) ListRow(
            Lucide.ScanFace, "Keep captions off my face",
            subtitle = if (fp != null) "Finding your face… ${(fp * 100).toInt()}%" else "Moves any caption that covers your face",
            trailing = RowTrailing.Chevron,
            onClick = { if (fp == null) { haptic.tick(); vm.keepOffFace() } },
        )
        if (fp != null) Box(Modifier.padding(horizontal = 22.dp).padding(bottom = 8.dp)) { com.reelcap.app.ui.components.RCProgressBar(fp, color = RC.Accent) }
        VSpacer(8.dp)
    }
}

private fun plural(n: Int) = if (n == 1) "1 caption" else "$n captions"

private fun sideLabel(x: Float): String = when {
    kotlin.math.abs(x - 0.5f) < 0.01f -> "Centre"
    x < 0.5f -> "${((0.5f - x) * 200).toInt()}% left"
    else -> "${((x - 0.5f) * 200).toInt()}% right"
}

@Composable
private fun SliderRow(
    icon: com.reelcap.app.ui.icons.LucideIcon,
    label: String,
    value: String,
    v: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LIcon(icon, null, size = 16.dp, tint = if (enabled) RC.TextSecondary else RC.TextTertiary)
            Text(label, style = RCType.BodyRow.copy(fontSize = 14.sp), color = if (enabled) RC.TextPrimary else RC.TextTertiary, modifier = Modifier.padding(start = 8.dp).weight(1f))
            Text(value, style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = if (enabled) RC.AccentSoft else RC.TextTertiary)
        }
        RCSlider(v.coerceIn(range), { if (enabled) onChange(it) }, range, onFinished = onDone)
    }
}

/** A tiny frame with a bar where the captions would sit. */
@Composable
private fun SpotTile(spot: Spot, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = SmoothCorners(12.dp)
    Column(
        modifier
            .pressScale(enabled = enabled, onClick = onClick).clip(shape)
            .background(if (selected) RC.AccentTint else RC.SurfaceRaised)
            .border(1.5.dp, if (selected) RC.Accent else RC.Border, shape)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val fw = 26.dp
        val fh = 44.dp
        Box(Modifier.size(fw, fh).clip(RoundedCornerShape(5.dp)).background(RC.TextPrimary.copy(alpha = if (enabled) 0.85f else 0.3f))) {
            val bw = 14.dp
            Box(
                Modifier.offset(x = fw * spot.x - bw / 2, y = fh * spot.y - 2.dp)
                    .width(bw).height(4.dp).clip(RCShapes.Pill).background(if (selected) RC.Accent else RC.Bg),
            )
        }
        VSpacer(5.dp)
        Text(spot.label, style = RCType.NavLabel.copy(fontSize = 11.sp), color = if (selected) RC.AccentSoft else RC.TextSecondary)
    }
}
