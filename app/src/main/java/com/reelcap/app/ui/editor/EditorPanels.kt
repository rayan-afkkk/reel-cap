package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.AudioSettings
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Project
import com.reelcap.app.data.TimeMap
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCSlider
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.bottomLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

@Composable
private fun SheetTitle(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = RCType.SubTitle, modifier = Modifier.weight(1f))
        trailing()
    }
}

// ------------------------------------------------------------------ Captions

@Composable
fun CaptionsPanel(project: Project, timeMap: TimeMap, vm: EditorViewModel, onDismiss: () -> Unit) {
    val focus = LocalFocusManager.current
    RCBottomSheet(onDismiss = { focus.clearFocus(); onDismiss() }) {
        SheetTitle("Captions") {
            Text("Add at playhead", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = vm::addCaptionAtPlayhead).padding(10.dp))
        }
        if (project.groups.isEmpty()) {
            Text("No captions yet. Add one at the playhead.", style = RCType.Body, modifier = Modifier.padding(22.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
            items(project.groups, key = { it.id }) { g ->
                CaptionLine(
                    timeLabel = Format.clock(timeMap.toEdited(g.startMs)),
                    text = g.text,
                    selected = g.id == vm.state.value.selectedGroupId,
                    onSeek = { vm.select(g.id); vm.seekEdited(timeMap.toEdited(g.startMs)) },
                    onCommit = { vm.setGroupText(g.id, it) },
                    onSplit = { vm.splitGroup(g.id) },
                    onMerge = { vm.mergeWithNext(g.id) },
                    onDelete = { vm.deleteGroup(g.id) },
                    canSplit = g.words.size > 1,
                )
            }
        }
    }
}

@Composable
private fun CaptionLine(
    timeLabel: String, text: String, selected: Boolean, canSplit: Boolean,
    onSeek: () -> Unit, onCommit: (String) -> Unit, onSplit: () -> Unit, onMerge: () -> Unit, onDelete: () -> Unit,
) {
    var value by remember(text) { mutableStateOf(text) }
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp).bottomLine(RC.Border).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.clip(RCShapes.Pill).background(if (selected) RC.AccentCircle else RC.SurfaceRaised).pressScale(onClick = onSeek).padding(horizontal = 8.dp, vertical = 5.dp),
        ) { Text(timeLabel, style = RCType.NavLabel, color = if (selected) RC.AccentSoft else RC.TextSecondary) }
        Box(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            textStyle = RCType.BodyRow.copy(fontSize = 15.sp),
            cursorBrush = SolidColor(RC.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (value != text) onCommit(value) }),
            modifier = Modifier.weight(1f).onFocusChanged {
                if (focused && !it.isFocused && value != text) onCommit(value)
                focused = it.isFocused
            },
        )
        if (canSplit) HeaderIconButton(Lucide.Split, "Split caption", onSplit, tint = RC.TextSecondary)
        HeaderIconButton(Lucide.Merge, "Merge with next", onMerge, tint = RC.TextSecondary)
        HeaderIconButton(Lucide.Trash2, "Delete caption", onDelete, tint = RC.Danger)
    }
}

// ------------------------------------------------------------------ Trim

@Composable
fun TrimPanel(project: Project, threshold: Float, vm: EditorViewModel, onDismiss: () -> Unit) {
    var range by remember(project.trim, project.durationMs) {
        mutableStateOf((project.trim?.startMs ?: 0L).toFloat()..(project.trim?.endMs ?: project.durationMs).toFloat())
    }
    var db by remember { mutableFloatStateOf(threshold) }
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Trim")
        Column(Modifier.padding(horizontal = 22.dp)) {
            Row {
                Text("Start ${Format.clock(range.start.toLong())}", style = RCType.Meta, modifier = Modifier.weight(1f))
                Text("End ${Format.clock(range.endInclusive.toLong())}", style = RCType.Meta)
            }
            RangeSlider(
                value = range,
                onValueChange = { range = it },
                valueRange = 0f..project.durationMs.toFloat().coerceAtLeast(1f),
                onValueChangeFinished = { vm.setTrim(range.start.toLong(), range.endInclusive.toLong()) },
                colors = SliderDefaults.colors(thumbColor = RC.TextPrimary, activeTrackColor = RC.Accent, inactiveTrackColor = RC.SurfaceRaised),
            )
            Text("Final length ${Format.duration(project.editedDurationMs)} of ${Format.duration(project.durationMs)}", style = RCType.Meta, color = RC.TextTertiary)
        }
        VSpacer(10.dp)
        val removed = project.durationMs - project.editedDurationMs - ((project.trim?.let { project.durationMs - it.durationMs }) ?: 0)
        ListRow(
            Lucide.Scissors, "Cut silences",
            subtitle = "${project.silences.size} pauses found · ${Format.clock(removed.coerceAtLeast(0))} removed",
            trailing = RowTrailing.Toggle(project.cutSilences, vm::setCutSilences),
        )
        Column(Modifier.padding(horizontal = 22.dp, vertical = 10.dp)) {
            Row {
                Text("Silence threshold", style = RCType.BodyRow, modifier = Modifier.weight(1f))
                Text("${db.toInt()} dB", style = RCType.Body)
            }
            RCSlider(db, { db = it }, -55f..-25f, steps = 29, onFinished = { vm.redetectSilences(db) })
        }
    }
}

// ------------------------------------------------------------------ Zoom

@Composable
fun ZoomPanel(project: Project, timeMap: TimeMap, vm: EditorViewModel, onDismiss: () -> Unit) {
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Zoom") {
            Text("Add at playhead", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = vm::addZoomAtPlayhead).padding(10.dp))
        }
        ListRow(Lucide.WandSparkles, "Auto zoom on key words", trailing = RowTrailing.Toggle(project.autoZoom, vm::setAutoZoom))
        if (project.zooms.isEmpty()) Text("No zooms yet. Add a punch-in at the playhead.", style = RCType.Body, modifier = Modifier.padding(22.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
            items(project.zooms, key = { it.id }) { z ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).bottomLine(RC.Border).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).pressScale { vm.seekEdited((timeMap.toEdited(z.atMs) - 300).coerceAtLeast(0)) }) {
                        Text("${Format.clock(timeMap.toEdited(z.atMs))} · ${(z.scale * 100).toInt()}%", style = RCType.BodyRow)
                        Text(if (z.auto) "Auto · key word" else "Manual", style = RCType.Meta)
                    }
                    listOf(1.1f, 1.15f, 1.25f).forEach { s ->
                        val sel = kotlin.math.abs(z.scale - s) < 0.01f
                        Box(
                            Modifier.padding(horizontal = 3.dp).clip(RCShapes.Pill).background(if (sel) RC.TextPrimary else RC.SurfaceRaised)
                                .pressScale { vm.setZoomScale(z.id, s) }.padding(horizontal = 9.dp, vertical = 6.dp),
                        ) { Text("${(s * 100).toInt()}", style = RCType.NavLabel, color = if (sel) RC.Bg else RC.TextSecondary) }
                    }
                    HeaderIconButton(Lucide.Trash2, "Remove zoom", { vm.removeZoom(z.id) }, tint = RC.Danger)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Audio

@Composable
fun AudioPanel(audio: AudioSettings, vm: EditorViewModel, onDismiss: () -> Unit) {
    var volume by remember { mutableFloatStateOf(audio.volume) }
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Audio")
        ListRow(Lucide.Volume2, "Keep original audio", trailing = RowTrailing.Toggle(audio.keepOriginal) { vm.setAudio(audio.copy(keepOriginal = it)) })
        Column(Modifier.padding(horizontal = 22.dp, vertical = 12.dp)) {
            Row {
                Text("Volume", style = RCType.BodyRow, modifier = Modifier.weight(1f))
                Text("${(volume * 100).toInt()}%", style = RCType.Body)
            }
            RCSlider(volume, { volume = it }, 0f..2f, onFinished = { vm.setAudio(audio.copy(volume = volume)) })
            Text("Above 100% boosts quiet recordings in the export.", style = RCType.Meta, color = RC.TextTertiary)
        }
    }
}

// ------------------------------------------------------------------ Effects

@Composable
fun EffectsPanel(effects: Effects, vm: EditorViewModel, onDismiss: () -> Unit) {
    var hook by remember { mutableStateOf(effects.hookText) }
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Effects")
        ListRow(Lucide.Smile, "Emoji pop-ins", subtitle = "Pops an emoji over key words", trailing = RowTrailing.Toggle(effects.emojiPops) { vm.setEffects(effects.copy(emojiPops = it)) })
        ListRow(Lucide.Timer, "Progress bar", subtitle = "Thin bar along the top", trailing = RowTrailing.Toggle(effects.progressBar) { vm.setEffects(effects.copy(progressBar = it)) })
        Column(Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) {
            Text("Title hook", style = RCType.BodyRow)
            Text("Shown for the first 3 seconds to stop the scroll.", style = RCType.Meta)
            VSpacer(10.dp)
            Box(Modifier.fillMaxWidth().clip(RCShapes.SmallCard).background(RC.SurfaceRaised).border(1.dp, RC.Border, RCShapes.SmallCard).padding(14.dp)) {
                if (hook.isEmpty()) Text("e.g. 3 mistakes killing your reels", style = RCType.BodyRow, color = RC.TextTertiary)
                BasicTextField(hook, { hook = it.take(80) }, textStyle = RCType.BodyRow, cursorBrush = SolidColor(RC.Accent), modifier = Modifier.fillMaxWidth())
            }
            VSpacer(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (effects.hookText.isNotEmpty()) PrimaryButton("Remove", { hook = ""; vm.setEffects(effects.copy(hookText = "")) }, Modifier.weight(1f), kind = ButtonKind.Surface)
                PrimaryButton("Apply hook", { vm.setEffects(effects.copy(hookText = hook.trim())) }, Modifier.weight(1f), enabled = hook.trim() != effects.hookText)
            }
        }
        VSpacer(8.dp)
    }
}

