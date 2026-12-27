package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.Effects
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.caption.GraphicDetector
import com.reelcap.app.data.Project
import com.reelcap.app.data.TimeMap
import com.reelcap.app.data.look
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
internal fun SheetTitle(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = if (com.reelcap.app.ui.components.LocalDockedSheet.current) 56.dp else 12.dp, top = 0.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = RCType.SubTitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold), modifier = Modifier.weight(1f))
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
            Modifier.pressScale(onClick = onSeek).clip(RCShapes.Pill).background(if (selected) RC.AccentCircle else RC.SurfaceRaised).padding(horizontal = 8.dp, vertical = 5.dp),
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
        val removed = project.durationMs - project.videoEditedMs - ((project.trim?.let { project.durationMs - it.durationMs }) ?: 0)
        ListRow(
            Lucide.Scissors, "Cut silences",
            subtitle = when {
                project.silences.isEmpty() -> "No pauses found"
                project.cutSilences -> "${project.silences.size} ${if (project.silences.size == 1) "pause" else "pauses"} cut · ${"%.1f".format(removed.coerceAtLeast(0) / 1000f)} s shorter"
                else -> "${project.silences.size} ${if (project.silences.size == 1) "pause" else "pauses"} found"
            },
            trailing = RowTrailing.Toggle(project.cutSilences, vm::setCutSilences),
        )
        if (project.cutSilences) ListRow(
            Lucide.Zap, "Tight pacing",
            subtitle = "Cuts every pause, not just long ones",
            trailing = RowTrailing.Toggle(project.tightPacing) { vm.setTightPacing(it) },
        )
        if (project.cutSilences) Column(Modifier.padding(horizontal = 22.dp, vertical = 10.dp)) {
            Row {
                Text("How much to cut", style = RCType.BodyRow, modifier = Modifier.weight(1f))
                Text(com.reelcap.app.audio.PauseFinder.strengthWord(db), style = RCType.Body)
            }
            RCSlider(db, { db = it }, -55f..-25f, steps = 29, onFinished = { vm.redetectSilences(db) })
        }
        val fillerCount = remember(project.groups) { com.reelcap.app.caption.FillerWords.spans(project.groups.flatMap { it.words }).size }
        ListRow(
            Lucide.MicOff, "Cut filler words",
            subtitle = if (fillerCount == 0) "No um, uh or repeats found" else "$fillerCount um, uh and repeated words",
            trailing = RowTrailing.Toggle(project.cutFillers, vm::setCutFillers),
        )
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
                            Modifier.padding(horizontal = 3.dp)
                                .pressScale { vm.setZoomScale(z.id, s) }.clip(RCShapes.Pill).background(if (sel) RC.TextPrimary else RC.SurfaceRaised).padding(horizontal = 9.dp, vertical = 6.dp),
                        ) { Text("${(s * 100).toInt()}", style = RCType.NavLabel, color = if (sel) RC.Bg else RC.TextSecondary) }
                    }
                    HeaderIconButton(Lucide.Trash2, "Remove zoom", { vm.removeZoom(z.id) }, tint = RC.Danger)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Sounds

/**
 * Sound effects: tap one to hear it, then add it at the playhead. All of them are made from noise and
 * clicks, never music.
 */
@Composable
fun SoundsPanel(project: Project, timeMap: TimeMap, vm: EditorViewModel, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(com.reelcap.app.data.SoundEffects.offered.first().id) }
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Sounds") {
            Text("Add at playhead", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale { vm.addSoundAtPlayhead(chosen) }.padding(10.dp))
        }
        Text(
            "Short sound effects for cuts, pop-ups and reveals. No music, ever.",
            style = RCType.Meta, modifier = Modifier.padding(horizontal = 22.dp),
        )
        VSpacer(12.dp)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            com.reelcap.app.data.SoundEffects.offered.forEach { e ->
                val sel = e.id == chosen
                Row(
                    Modifier
                        .pressScale { chosen = e.id; vm.playSound(e.id) }.clip(RCShapes.Pill)
                        .background(if (sel) RC.TextPrimary else RC.SurfaceRaised)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.reelcap.app.ui.icons.LIcon(Lucide.AudioLines, null, tint = if (sel) RC.Bg else RC.TextSecondary, size = 15.dp)
                    Box(Modifier.width(6.dp))
                    Text(e.label, style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = if (sel) RC.Bg else RC.TextPrimary)
                }
            }
        }
        VSpacer(10.dp)
        if (project.sfx.isEmpty()) Text("No sounds yet. Pick one above, move the playhead, then tap Add at playhead.", style = RCType.Body, modifier = Modifier.padding(22.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
            items(project.sfx, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).bottomLine(RC.Border).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).pressScale { vm.seekEdited((timeMap.toEdited(c.atMs) - 300).coerceAtLeast(0)) }) {
                        Text(com.reelcap.app.data.SoundEffects.label(c.kind), style = RCType.BodyRow)
                        Text(Format.clock(timeMap.toEdited(c.atMs)), style = RCType.Meta)
                    }
                    listOf(0.4f to "Soft", 0.7f to "Mid", 1f to "Loud").forEach { (v, label) ->
                        val sel = kotlin.math.abs(c.volume - v) < 0.01f
                        Box(
                            Modifier.padding(horizontal = 3.dp)
                                .pressScale { vm.setSoundVolume(c.id, v); vm.playSound(c.kind, v) }.clip(RCShapes.Pill).background(if (sel) RC.TextPrimary else RC.SurfaceRaised).padding(horizontal = 9.dp, vertical = 6.dp),
                        ) { Text(label, style = RCType.NavLabel, color = if (sel) RC.Bg else RC.TextSecondary) }
                    }
                    HeaderIconButton(Lucide.Trash2, "Remove sound", { vm.removeSound(c.id) }, tint = RC.Danger)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ B-roll

@Composable
fun BRollPanel(
    state: EditorState,
    thumbs: Map<String, androidx.compose.ui.graphics.ImageBitmap>,
    vm: EditorViewModel,
    onAdd: () -> Unit,
    onAuto: () -> Unit,
    onDismiss: () -> Unit,
) {
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("B-roll") {
            Text(
                if (state.importingBRoll) "Adding…" else "Add at playhead",
                style = RCType.Button, color = RC.AccentSoft,
                modifier = Modifier.pressScale(enabled = !state.importingBRoll, onClick = onAdd).padding(10.dp),
            )
        }
        Text(
            "Cut away to your own clips or photos while you keep talking. B-roll is muted so your voice stays clear.",
            style = RCType.Meta, modifier = Modifier.padding(horizontal = 22.dp),
        )
        VSpacer(12.dp)
        if (com.reelcap.app.update.Live.current.flags.brollIdeas) Row(
            Modifier.padding(horizontal = 22.dp).fillMaxWidth()
                .pressScale(scaleTo = 0.98f) { vm.openBRollIdeas() }.clip(RCShapes.Card).background(RC.AccentTint).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.reelcap.app.ui.icons.LIcon(Lucide.Sparkles, null, tint = RC.Accent, size = 20.dp)
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Suggested moments", style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
                Text("See where B-roll fits and what to show", style = RCType.Meta)
            }
            com.reelcap.app.ui.icons.LIcon(Lucide.ChevronRight, null, tint = RC.Accent, size = 18.dp)
        }
        VSpacer(10.dp)
        PrimaryButton(
            if (state.importingBRoll) "Placing B-roll…" else "Auto B-roll from gallery",
            onAuto,
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            enabled = !state.importingBRoll,
            icon = Lucide.WandSparkles,
            loading = state.importingBRoll,
        )
        Text(
            "Pick up to 12 clips or photos. Edio spreads them over your key moments, after the opening hook.",
            style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
        )
        if (state.brolls.isEmpty()) {
            com.reelcap.app.ui.components.DashedActionCard(
                "Or add one at the playhead", "Placed exactly where you are, for 3 seconds",
                onAdd, Modifier.padding(horizontal = 22.dp),
            )
            VSpacer(8.dp)
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            items(state.brolls, key = { it.id }) { r ->
                BRollRow(r, thumbs[r.id], r.id == state.selectedBRollId, vm)
            }
        }
    }
}

@Composable
private fun BRollRow(r: com.reelcap.app.data.RenderBRoll, thumb: androidx.compose.ui.graphics.ImageBitmap?, selected: Boolean, vm: EditorViewModel) {
    val b = r.b
    val isVideo = b.kind == com.reelcap.app.data.BRollKind.VIDEO
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).bottomLine(RC.Border).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pressScale(scaleTo = 0.99f) { vm.selectBRoll(b.id); vm.seekEdited(r.startMs) }) {
            Box(Modifier.size(width = 40.dp, height = 56.dp).clip(RCShapes.Tile).background(RC.SurfaceRaised).border(if (selected) 2.dp else 1.dp, if (selected) RC.TextPrimary else RC.Border, RCShapes.Tile)) {
                thumb?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize()) }
            }
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (isVideo) "Clip" else "Photo", style = RCType.BodyRow)
                Text("${Format.clock(r.startMs)} – ${Format.clock(r.endMs)}", style = RCType.Meta)
            }
            HeaderIconButton(Lucide.Trash2, "Remove B-roll", { vm.removeBRoll(b.id) }, tint = RC.Danger)
        }
        if (selected) {
            var dur by remember(b.durationMs) { mutableFloatStateOf(b.durationMs.toFloat()) }
            val maxDur = b.maxDurationMs.coerceAtMost(15_000).toFloat().coerceAtLeast(600f)
            VSpacer(10.dp)
            Row {
                Text("Length", style = RCType.Body, color = RC.TextPrimary, modifier = Modifier.weight(1f))
                Text("${"%.1f".format(dur / 1000f)} s", style = RCType.Body)
            }
            RCSlider(dur.coerceIn(300f, maxDur), { dur = it }, 300f..maxDur, onFinished = { vm.setBRollDuration(b.id, dur.toLong()) })
            if (isVideo && b.mediaDurationMs > 900) {
                var start by remember(b.clipStartMs) { mutableFloatStateOf(b.clipStartMs.toFloat()) }
                val maxStart = (b.mediaDurationMs - 300).toFloat()
                Row {
                    Text("Start inside clip", style = RCType.Body, color = RC.TextPrimary, modifier = Modifier.weight(1f))
                    Text(Format.clock(start.toLong()), style = RCType.Body)
                }
                RCSlider(start.coerceIn(0f, maxStart), { start = it }, 0f..maxStart, onFinished = { vm.setBRollClipStart(b.id, start.toLong()) })
            }
            VSpacer(8.dp)
            Text("Motion", style = RCType.Meta, color = RC.TextTertiary)
            VSpacer(6.dp)
            ChoiceRow(com.reelcap.app.data.BRollMotion.entries, b.motion, { it.label }) { vm.setBRollMotion(b.id, it) }
            VSpacer(10.dp)
            Text("Transition", style = RCType.Meta, color = RC.TextTertiary)
            VSpacer(6.dp)
            ChoiceRow(com.reelcap.app.data.BRollTransition.entries, b.transition, { it.label }) { vm.setBRollTransition(b.id, it) }
            VSpacer(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Move to playhead", { vm.moveBRollToPlayhead(b.id) }, Modifier.weight(1f), kind = ButtonKind.Surface)
                PrimaryButton("Preview", { vm.seekEdited(r.startMs); vm.togglePlay() }, Modifier.weight(1f), kind = ButtonKind.Cream)
            }
        }
    }
}

/** A scrolling row of pill choices; the selected one is filled with the accent. */
@Composable
private fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier
                    .pressScale { onPick(o) }.clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised).padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = if (on) Color.White else RC.TextPrimary) }
        }
    }
}

// ------------------------------------------------------------------ Motion graphics

fun GraphicType.icon() = when (this) {
    GraphicType.CHART -> Lucide.ChartColumn
    GraphicType.COUNTER -> Lucide.Hash
    GraphicType.PERCENT -> Lucide.Percent
    GraphicType.STEP -> Lucide.ListOrdered
    GraphicType.CALLOUT -> Lucide.Megaphone
    GraphicType.TEXT -> Lucide.Type
    GraphicType.COMPARE -> Lucide.Split
    GraphicType.RATING -> Lucide.Star
    GraphicType.SOCIAL -> Lucide.Users
    GraphicType.LIST -> Lucide.List
    GraphicType.CTA -> Lucide.Heart
    GraphicType.QUOTE -> Lucide.MessageSquare
    GraphicType.TOPIC -> Lucide.Lightbulb
    GraphicType.SCENE -> Lucide.Fullscreen
    GraphicType.TITLE -> Lucide.CaseUpper
}

/** Every icon a topic can have, in a row to swipe through. */
@Composable
internal fun IconPicker(selected: String, onPick: (String) -> Unit) {
    Column {
        Text("Icon", style = RCType.Meta, color = RC.TextTertiary)
        VSpacer(6.dp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            com.reelcap.app.caption.TopicIcons.all.forEach { (key, icon) ->
                val on = key == selected
                Box(
                    Modifier.size(40.dp).pressScale { onPick(key) }.clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised),
                    contentAlignment = Alignment.Center,
                ) { com.reelcap.app.ui.icons.LIcon(icon, key, tint = if (on) Color.White else RC.TextPrimary, size = 20.dp) }
            }
        }
    }
}

/** Pop-ups that show over the video and can turn into one another; full-screen scenes have their own sheet. */
private val PopupTypes = GraphicType.entries - GraphicType.SCENE - GraphicType.TITLE

fun Graphic.summary(): String = when (type) {
    GraphicType.CHART -> (fromValue?.let { GraphicDetector.format(it, prefix, suffix) + " → " } ?: "") + GraphicDetector.format(value, prefix, suffix)
    GraphicType.COUNTER -> (fromValue?.let { GraphicDetector.format(it, prefix) + "–" } ?: "") + GraphicDetector.format(value, prefix, suffix).trim()
    GraphicType.PERCENT -> GraphicDetector.format(value, "", "%")
    GraphicType.STEP -> "Step ${value.toInt()}"
    GraphicType.CALLOUT -> label.ifBlank { "Callout" }
    GraphicType.TEXT -> label.ifBlank { "Text" }.replace('\n', ' ')
    GraphicType.COMPARE -> label.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" vs ").ifBlank { "Before vs after" }
    GraphicType.RATING -> GraphicDetector.format(value) + "/" + GraphicDetector.format(fromValue?.takeIf { it > 0 } ?: if (value <= 5) 5.0 else 10.0)
    GraphicType.SOCIAL -> GraphicDetector.format(value) + (if (label.isNotBlank()) " · $label" else "")
    GraphicType.LIST -> label.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }.let { if (it.isEmpty()) "List" else "${it.first()} +${it.size - 1}" }
    GraphicType.CTA -> label.ifBlank { "Follow for more" }
    GraphicType.QUOTE -> "“" + label.ifBlank { "Quote" }.take(30) + "”"
    GraphicType.TOPIC -> label.ifBlank { "Topic" }.take(30)
    GraphicType.SCENE -> sceneSummary()
    GraphicType.TITLE -> rows.joinToString(" ") { it.text }.trim().ifBlank { "Title" }.let { if (it.length > 40) it.take(39).trimEnd() + "…" else it }
}

@Composable
fun GraphicsPanel(project: Project, state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Motion graphics")
        Text(
            "Titles land over your head word by word. Pop-ups show the things, places, quotes and numbers you talk about.",
            style = RCType.Meta, modifier = Modifier.padding(horizontal = 22.dp),
        )
        VSpacer(4.dp)
        Text("Added for you", style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(start = 22.dp, top = 10.dp, bottom = 8.dp))
        com.reelcap.app.ui.components.PillSegmented(
            AutoAdds.entries.filter { it != AutoAdds.TITLES || com.reelcap.app.update.Live.current.flags.titles }, project.autoAdds, vm::setAutoAdds,
            Modifier.padding(horizontal = 22.dp), label = { it.label }, height = 38.dp,
        )
        VSpacer(6.dp)
        Text("Look of pop-ups", style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(start = 22.dp, top = 6.dp, bottom = 8.dp))
        com.reelcap.app.ui.components.PillSegmented(
            com.reelcap.app.data.GraphicLook.entries.toList(), project.effects.graphicLook, vm::setGraphicLook,
            Modifier.padding(horizontal = 22.dp), label = { it.label }, height = 38.dp,
        )
        Text(
            "Tip: tap a graphic on the video to select it, drag to move, pinch to resize and twist to rotate.",
            style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary, modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp),
        )
        Text("Add at playhead", style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(start = 22.dp, top = 6.dp, bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (listOf(GraphicType.TITLE) + PopupTypes).forEach { t ->
                Row(
                    Modifier
                        .pressScale { vm.addGraphicAtPlayhead(t) }.clip(RCShapes.Pill).background(RC.SurfaceRaised).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.reelcap.app.ui.icons.LIcon(t.icon(), null, tint = RC.TextPrimary, size = 15.dp)
                    Box(Modifier.width(6.dp))
                    Text(t.label, style = RCType.NavLabel, color = RC.TextPrimary)
                }
            }
        }
        VSpacer(8.dp)
        val popups = project.graphics.filterNot { it.isScene }
        if (popups.isEmpty()) {
            Text(
                if (project.autoAdds != AutoAdds.NONE) "Nothing to animate was found in the speech. Add one at the playhead." else "No graphics yet.",
                style = RCType.Body, modifier = Modifier.padding(22.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            items(popups, key = { it.id }) { g ->
                GraphicRow(g, state.timeMap, g.id == state.selectedGraphicId, vm)
            }
        }
    }
}

@Composable
private fun GraphicRow(g: Graphic, timeMap: TimeMap, selected: Boolean, vm: EditorViewModel) {
    val cut = !timeMap.isKept(g.atMs, g.atMs + 1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).bottomLine(RC.Border).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pressScale(scaleTo = 0.99f) { vm.selectGraphic(if (selected) null else g.id); vm.previewGraphic(g) }) {
            Box(
                Modifier.size(40.dp).clip(RCShapes.Tile).background(if (selected) RC.AccentCircle else RC.SurfaceRaised),
                contentAlignment = Alignment.Center,
            ) { com.reelcap.app.ui.icons.LIcon(g.type.icon(), null, tint = if (selected) RC.AccentSoft else RC.TextPrimary, size = 18.dp) }
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (g.type == GraphicType.STEP || g.type == GraphicType.CALLOUT || g.type.freeform) g.summary() else "${g.type.label} · ${g.summary()}", style = RCType.BodyRow, maxLines = 1)
                Text(
                    (if (cut) "In a cut part · " else Format.clock(timeMap.toEdited(g.atMs)) + " · ") +
                        (if (g.auto) "Auto · from speech" else "Manual") + (if (g.label.isNotBlank() && g.type != GraphicType.CALLOUT) " · ${g.label}" else ""),
                    style = RCType.Meta, maxLines = 1,
                )
            }
            HeaderIconButton(Lucide.Trash2, "Remove graphic", { vm.removeGraphic(g.id) }, tint = RC.Danger)
        }
        if (selected) {
            if (!g.isTitle) VSpacer(10.dp)
            if (!g.isTitle) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PopupTypes.forEach { t ->
                    val on = t == g.type
                    Box(
                        Modifier
                            .pressScale { vm.updateGraphic(g.id) { it.copy(type = t, live = null, suffix = if (t == GraphicType.PERCENT) "%" else it.suffix.takeIf { s -> s != "%" } ?: "") } }.clip(RCShapes.Pill).background(if (on) RC.TextPrimary else RC.SurfaceRaised)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text(t.label, style = RCType.NavLabel, color = if (on) RC.OnInk else RC.TextSecondary) }
                }
            }
            VSpacer(10.dp)
            Text("Design", style = RCType.Meta, color = RC.TextTertiary)
            VSpacer(6.dp)
            // Designs that came over the air follow the built-in ones; one this video uses stays even after it's taken away.
            val extra = com.reelcap.app.data.PopupDesigns.forType(g.type).let { l -> g.live?.takeIf { d -> l.none { it.id == d.id } }?.let { l + it } ?: l }
            val many = g.type.designs.size + extra.size > 3
            Row(if (many) Modifier.horizontalScroll(rememberScrollState()) else Modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val current = when {
                    g.live != null -> -1
                    g.design in g.type.designs.indices -> g.design
                    g.type == GraphicType.TOPIC || g.isTitle -> 0
                    else -> kotlin.math.abs(g.id.hashCode() / 7) % 3
                }
                g.type.designs.forEachIndexed { i, name ->
                    val on = i == current
                    Box(
                        (if (many) Modifier else Modifier.weight(1f)).clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised)
                            .pressScale { vm.updateGraphic(g.id) { it.copy(design = i, live = null) }; vm.previewGraphic(g) }
                            .padding(vertical = 8.dp, horizontal = if (many) 14.dp else 0.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(name, style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = if (on) Color.White else RC.TextPrimary, maxLines = 1, softWrap = false) }
                }
                extra.forEach { d ->
                    val on = g.live?.id == d.id
                    Box(
                        Modifier.clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised)
                            .pressScale { vm.updateGraphic(g.id) { it.copy(live = d) }; vm.previewGraphic(g) }
                            .padding(vertical = 8.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(d.name, style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = if (on) Color.White else RC.TextPrimary, maxLines = 1, softWrap = false) }
                }
            }
            if (g.x >= 0f || g.y >= 0f || g.scale != 1f || g.rotation != 0f) {
                Text(
                    "Reset position and size",
                    style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.AccentSoft,
                    modifier = Modifier.pressScale { vm.resetGraphicTransform(g.id) }.padding(vertical = 8.dp),
                )
            } else VSpacer(10.dp)
            if (g.type.numeric) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val fromLabel = when (g.type) { GraphicType.CHART -> "From"; GraphicType.COMPARE -> "Left"; GraphicType.RATING -> "Out of"; else -> null }
                    if (fromLabel != null && g.type != GraphicType.RATING) {
                        GraphicField(fromLabel, g.fromValue?.let { GraphicDetector.format(it) } ?: "", Modifier.weight(1f), number = true) { v ->
                            vm.updateGraphic(g.id) { it.copy(fromValue = parseNumber(v)) }
                        }
                    }
                    val valueLabel = when (g.type) {
                        GraphicType.CHART -> "To"; GraphicType.STEP -> "Step"; GraphicType.COMPARE -> "Right"
                        GraphicType.RATING -> "Score"; else -> "Number"
                    }
                    GraphicField(valueLabel, GraphicDetector.format(g.value), Modifier.weight(1f), number = true) { v ->
                        parseNumber(v)?.let { n -> vm.updateGraphic(g.id) { it.copy(value = n) } }
                    }
                    if (g.type == GraphicType.RATING) {
                        GraphicField("Out of", g.fromValue?.let { GraphicDetector.format(it) } ?: "", Modifier.weight(1f), number = true) { v ->
                            vm.updateGraphic(g.id) { it.copy(fromValue = parseNumber(v)) }
                        }
                    }
                    if (g.type == GraphicType.CHART || g.type == GraphicType.COUNTER || g.type == GraphicType.COMPARE) {
                        GraphicField("Prefix", g.prefix, Modifier.weight(0.7f)) { v -> vm.updateGraphic(g.id) { it.copy(prefix = v.take(3)) } }
                    }
                }
                VSpacer(10.dp)
            }
            if (g.type == GraphicType.TOPIC) {
                IconPicker(g.suffix) { key -> vm.updateGraphic(g.id) { it.copy(suffix = key) } }
                VSpacer(10.dp)
            }
            if (g.isNotice) {
                IconPicker(g.suffix.ifEmpty { "bell" }) { key -> vm.updateGraphic(g.id) { it.copy(suffix = key) } }
                VSpacer(10.dp)
                GraphicField("App name", g.prefix, Modifier.fillMaxWidth(), maxLen = 24) { v -> vm.updateGraphic(g.id) { it.copy(prefix = v.trim()) } }
                VSpacer(10.dp)
            }
            if (g.type == GraphicType.QUOTE) {
                GraphicField("Name", g.prefix, Modifier.fillMaxWidth(), maxLen = 30) { v -> vm.updateGraphic(g.id) { it.copy(prefix = v.trim()) } }
                VSpacer(10.dp)
            }
            if (g.isTitle) TitleRowsEditor(g, vm)
            else {
            val textLabel = if (g.isNotice) "Title, then the message on a new line" else when (g.type) {
                GraphicType.CALLOUT, GraphicType.TEXT, GraphicType.CTA -> "Text"
                GraphicType.COMPARE -> "Names (left | right)"
                GraphicType.SOCIAL -> "Handle or text"
                GraphicType.LIST -> "Items (one per line)"
                GraphicType.QUOTE -> "Quote"
                else -> "Label"
            }
            val multi = g.type == GraphicType.LIST || g.type == GraphicType.QUOTE || g.type == GraphicType.TEXT
            GraphicField(textLabel, g.label, Modifier.fillMaxWidth(), maxLen = if (g.type.freeform) 160 else 28, multiLine = multi) { v ->
                vm.updateGraphic(g.id) {
                    val icon = if (g.type == GraphicType.TOPIC) com.reelcap.app.caption.TopicDetector.lookup(v)?.second else null
                    it.copy(label = if (g.type.freeform) v.take(160) else v.uppercase().take(28), suffix = icon ?: it.suffix)
                }
            }
            }
            VSpacer(10.dp)
            var dur by remember(g.durationMs) { mutableFloatStateOf(g.durationMs.toFloat()) }
            Row {
                Text("Length", style = RCType.Body, color = RC.TextPrimary, modifier = Modifier.weight(1f))
                Text("${"%.1f".format(dur / 1000f)} s", style = RCType.Body)
            }
            RCSlider(dur.coerceIn(1200f, 6000f), { dur = it }, 1200f..6000f, onFinished = { vm.updateGraphic(g.id) { it.copy(durationMs = dur.toLong()) } })
            VSpacer(6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Move to playhead", { vm.moveGraphicToPlayhead(g.id) }, Modifier.weight(1f), kind = ButtonKind.Surface)
                PrimaryButton("Preview", { vm.seekEdited((timeMap.toEdited(g.atMs) - 200).coerceAtLeast(0)); vm.togglePlay() }, Modifier.weight(1f), kind = ButtonKind.Cream)
            }
        }
    }
}

/** Looks a row can be given by hand. The others (stars, dots, bars...) are set by what was said. */
private val RowLooks = listOf(
    com.reelcap.app.data.TitleKind.LINE, com.reelcap.app.data.TitleKind.BIG, com.reelcap.app.data.TitleKind.SMALL, com.reelcap.app.data.TitleKind.CHIP, com.reelcap.app.data.TitleKind.STAMP,
    com.reelcap.app.data.TitleKind.PILL, com.reelcap.app.data.TitleKind.CARD, com.reelcap.app.data.TitleKind.NO, com.reelcap.app.data.TitleKind.YES,
)

/** The rows of a title: tap one to give it another look or a line drawn on it. */
@Composable
private fun TitleRowsEditor(g: Graphic, vm: EditorViewModel) {
    var open by remember(g.id) { mutableStateOf(-1) }
    fun change(i: Int, f: (com.reelcap.app.data.TitleRow) -> com.reelcap.app.data.TitleRow) = vm.updateGraphic(g.id) { it.copy(rows = it.rows.mapIndexed { k, r -> if (k == i) f(r) else r }) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        g.rows.forEachIndexed { i, r ->
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    GraphicField("Row ${i + 1}", r.text, Modifier.weight(1f), maxLen = 40) { v -> change(i) { it.copy(text = v.trim()) } }
                    Box(Modifier.width(8.dp))
                    Box(
                        Modifier.pressScale { open = if (open == i) -1 else i }.clip(RCShapes.SmallCard).background(if (open == i) RC.TextPrimary else RC.SurfaceRaised).padding(horizontal = 12.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(r.kind.label, style = RCType.NavLabel, color = if (open == i) RC.OnInk else RC.TextPrimary, maxLines = 1) }
                    if (g.rows.size > 1) HeaderIconButton(Lucide.X, "Remove row", { open = -1; vm.updateGraphic(g.id) { it.copy(rows = it.rows.filterIndexed { k, _ -> k != i }) } }, tint = RC.TextSecondary)
                }
                if (open == i) {
                    VSpacer(8.dp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RowLooks.forEach { k -> LookPill(k.label, k == r.kind) { change(i) { it.copy(kind = k) }; vm.previewGraphic(g) } }
                    }
                    VSpacer(6.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.reelcap.app.data.TitleMark.entries.forEach { m -> LookPill(m.label, m == r.mark) { change(i) { it.copy(mark = m, markMs = it.atMs + 420) } } }
                    }
                }
            }
        }
        if (g.rows.size < 4) {
            Text(
                "Add a row",
                style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.AccentSoft,
                modifier = Modifier.pressScale {
                    vm.updateGraphic(g.id) { t -> t.copy(rows = t.rows + com.reelcap.app.data.TitleRow("New row", atMs = ((t.rows.lastOrNull()?.atMs ?: -350) + 350).coerceAtMost((t.durationMs - 500).coerceAtLeast(0)))) }
                    open = g.rows.size
                }.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun LookPill(label: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.pressScale(onClick = onClick).clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised).padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(label, style = RCType.NavLabel, color = if (on) Color.White else RC.TextPrimary, maxLines = 1, softWrap = false)
    }
}

internal fun parseNumber(s: String): Double? {
    val t = s.trim().lowercase().replace(",", "").replace("$", "").replace("%", "")
    if (t.isEmpty()) return null
    val mult = when (t.last()) { 'k' -> 1e3; 'm' -> 1e6; 'b' -> 1e9; else -> 1.0 }
    val core = if (mult != 1.0) t.dropLast(1) else t
    return core.toDoubleOrNull()?.times(mult)
}

/** Small labelled text field that commits on Done or when focus leaves. */
@Composable
internal fun GraphicField(label: String, value: String, modifier: Modifier, number: Boolean = false, maxLen: Int = 28, multiLine: Boolean = false, onCommit: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val focus = LocalFocusManager.current
    Column(modifier) {
        Text(label, style = RCType.Meta, color = RC.TextTertiary)
        VSpacer(4.dp)
        Box(Modifier.fillMaxWidth().clip(RCShapes.SmallCard).background(RC.SurfaceRaised).border(1.dp, RC.Border, RCShapes.SmallCard).padding(horizontal = 12.dp, vertical = 10.dp)) {
            BasicTextField(
                text, { text = it.take(maxLen) },
                singleLine = !multiLine,
                maxLines = if (multiLine) 5 else 1,
                textStyle = RCType.BodyRow,
                cursorBrush = SolidColor(RC.Accent),
                keyboardOptions = KeyboardOptions(
                    imeAction = if (multiLine) ImeAction.Default else ImeAction.Done,
                    keyboardType = if (number) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Text,
                ),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && text != value) onCommit(text) },
            )
        }
    }
}

// ------------------------------------------------------------------ Effects

@Composable
fun EffectsPanel(effects: Effects, vm: EditorViewModel, onDismiss: () -> Unit) {
    var hook by remember { mutableStateOf(effects.hookText) }
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Effects")
        ListRow(Lucide.Zap, "Viral motion", subtitle = "Camera punch-ins, big-word hits and flash cuts", trailing = RowTrailing.Toggle(effects.viral) { vm.setEffects(effects.copy(viral = it)) })
        if (com.reelcap.app.update.Live.current.flags.cameraFollow) FollowRow(effects.follow, vm)
        ListRow(Lucide.Smile, "Emoji pop-ins", subtitle = "Pops an emoji over key words", trailing = RowTrailing.Toggle(effects.emojiPops) { vm.setEffects(effects.copy(emojiPops = it)) })
        ListRow(Lucide.Timer, "Progress bar", subtitle = "Thin bar along the top", trailing = RowTrailing.Toggle(effects.progressBar) { vm.setEffects(effects.copy(progressBar = it)) })
        ListRow(Lucide.Aperture, "Vignette", subtitle = "Darker edges, eyes on you", trailing = RowTrailing.Toggle(effects.vignette) { vm.setEffects(effects.copy(vignette = it)) })
        ListRow(Lucide.Clapperboard, "Cinematic bars", subtitle = "Black bars top and bottom", trailing = RowTrailing.Toggle(effects.cinemaBars) { vm.setEffects(effects.copy(cinemaBars = it)) })
        effects.badge?.let { b ->
            ListRow(Lucide.Sparkles, "Corner icon", subtitle = "Stays in the ${b.corner.label} corner", trailing = RowTrailing.Toggle(true) { vm.setEffects(effects.copy(badge = null)) })
        }
        // Viral motion already reframes at every cut.
        if (!effects.viral) ListRow(Lucide.ZoomIn, "Punch-in on cuts", subtitle = "Switches framing at every cut", trailing = RowTrailing.Toggle(effects.punchCuts) { vm.setEffects(effects.copy(punchCuts = it)) })
        ListRow(Lucide.SunDim, "Fade in", subtitle = "Opens from black", trailing = RowTrailing.Toggle(effects.fadeIn) { vm.setEffects(effects.copy(fadeIn = it)) })
        ListRow(Lucide.Moon, "Fade out", subtitle = "Ends on black", trailing = RowTrailing.Toggle(effects.fadeOut) { vm.setEffects(effects.copy(fadeOut = it)) })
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


// ------------------------------------------------------------------------ Looks

/** One tap sets the whole edit to a style: captions, colour, pacing and effects. Undo puts it back. */
@Composable
fun LooksPanel(project: Project, vm: EditorViewModel, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf<com.reelcap.app.data.EditStyle?>(null) }
    val now = picked ?: project.look
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Looks")
        Text(
            "Pick a look for the whole video. Your own text and B-roll stay as they are.",
            style = RCType.Meta, modifier = Modifier.padding(horizontal = 22.dp),
        )
        VSpacer(8.dp)
        com.reelcap.app.data.EditStyle.entries.forEach { s ->
            ListRow(
                when (s) {
                    com.reelcap.app.data.EditStyle.CREATOR -> Lucide.CaseUpper
                    com.reelcap.app.data.EditStyle.POPUPS -> Lucide.MessageSquare
                    com.reelcap.app.data.EditStyle.TUTORIAL -> Lucide.GraduationCap
                    com.reelcap.app.data.EditStyle.HYPE -> Lucide.Zap
                    com.reelcap.app.data.EditStyle.PODCAST -> Lucide.Mic
                    com.reelcap.app.data.EditStyle.STORY -> Lucide.Heart
                    com.reelcap.app.data.EditStyle.BUSINESS -> Lucide.Briefcase
                },
                s.label,
                subtitle = s.blurb,
                trailing = if (now == s) RowTrailing.Value("On") else RowTrailing.None,
            ) {
                if (now != s) {
                    vm.applyEditStyle(s)
                    picked = s
                    com.reelcap.app.analytics.Analytics.event("look", s.name.lowercase())
                }
            }
        }
        if (picked != null) {
            VSpacer(12.dp)
            PrimaryButton("Undo", { vm.undo(); picked = null }, Modifier.padding(horizontal = 22.dp), kind = ButtonKind.Surface, icon = Lucide.Undo2)
        }
        VSpacer(16.dp)
    }
}

/** Camera follow switch, with progress while it finds the speaker the first time. */
@Composable
fun FollowRow(on: Boolean, vm: EditorViewModel) {
    val progress by vm.followProgress.collectAsStateWithLifecycle()
    val p = progress
    ListRow(
        Lucide.ScanFace, "Camera follow",
        subtitle = if (p != null) "Finding you in the video… ${(p * 100).toInt()}%" else "The frame moves with you as you move",
        trailing = RowTrailing.Toggle(on) { vm.setFollow(it) },
    )
    if (p != null) {
        Box(Modifier.padding(horizontal = 22.dp).padding(bottom = 8.dp)) { com.reelcap.app.ui.components.RCProgressBar(p, color = RC.Accent) }
    }
}
