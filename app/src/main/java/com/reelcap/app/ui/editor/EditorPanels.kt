package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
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
import com.reelcap.app.ui.components.LabeledSlider
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.TitleAction
import com.reelcap.app.ui.components.ToolSheet
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.bottomLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

// ------------------------------------------------------------------ Captions

/** Every caption with its time, to read through, fix and jump to. The picked one shows what can be done with it. */
@Composable
fun CaptionsPanel(state: EditorState, playing: Boolean, positionMs: () -> Long, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val focus = LocalFocusManager.current
    val groups = project.groups
    var finding by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val timeline by rememberUpdatedState(state.timeline)
    val spoken by remember { derivedStateOf { timeline.groupAt(positionMs())?.first?.id } }
    val list = rememberLazyListState(
        remember { groups.indexOfFirst { it.id == (state.selectedGroupId ?: timeline.groupAt(positionMs())?.first?.id) }.minus(1).coerceAtLeast(0) },
    )
    // Follows along: the picked caption comes into view, and so does the one being said while it plays.
    LaunchedEffect(state.selectedGroupId, if (playing) spoken else null) {
        if (typing) return@LaunchedEffect
        val i = groups.indexOfFirst { it.id == (if (playing) spoken else state.selectedGroupId) }
        if (i >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) list.animateScrollToItem((i - 1).coerceAtLeast(0))
    }
    ToolSheet(
        "Captions", onDismiss = { focus.clearFocus(); onDismiss() }, scroll = false,
        action = {
            if (groups.isNotEmpty()) TitleAction("Replace", Lucide.Search) { focus.clearFocus(); finding = !finding }
            TitleAction("Add", Lucide.Plus) { focus.clearFocus(); vm.addCaptionAtPlayhead() }
        },
    ) {
        if (finding) ReplaceWords(vm, project) { finding = false }
        if (groups.isEmpty()) PanelEmpty("No captions yet. Move the playhead to where you talk, then tap Add.")
        else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
            itemsIndexed(groups, key = { _, g -> g.id }) { i, g ->
                CaptionLine(
                    timeLabel = if (state.timeMap.isKept(g.startMs, g.endMs)) Format.clock(state.timeMap.toEdited(g.startMs)) else "Cut",
                    text = g.text,
                    selected = g.id == state.selectedGroupId,
                    spoken = g.id == spoken,
                    onPick = { vm.select(g.id); vm.pause(); vm.seekEdited(state.timeMap.toEdited(g.startMs) + 60) },
                    onTyping = { on -> typing = on },
                    onCommit = { vm.setGroupText(g.id, it) },
                    onSplit = if (g.words.size > 1) ({ focus.clearFocus(); vm.splitGroup(g.id) }) else null,
                    onMerge = if (i < groups.lastIndex) ({ focus.clearFocus(); vm.mergeWithNext(g.id) }) else null,
                    onDelete = { focus.clearFocus(); vm.deleteGroup(g.id) },
                )
            }
        }
    }
}

@Composable
private fun CaptionLine(
    timeLabel: String, text: String, selected: Boolean, spoken: Boolean, onPick: () -> Unit, onTyping: (Boolean) -> Unit,
    onCommit: (String) -> Unit, onSplit: (() -> Unit)?, onMerge: (() -> Unit)?, onDelete: () -> Unit,
) {
    var value by remember(text) { mutableStateOf(text) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RCShapes.SmallCard).background(if (selected) RC.SurfaceRaised else Color.Transparent).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(50.dp).pressScale(onClick = onPick).padding(vertical = 8.dp)) {
                Text(timeLabel, style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = if (spoken || selected) RC.AccentSoft else RC.TextTertiary, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = { value = it.replace('\n', ' ') },
                textStyle = RCType.BodyRow.copy(fontSize = 15.sp),
                cursorBrush = SolidColor(RC.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.weight(1f).padding(vertical = 8.dp).onFocusChanged {
                    if (it.isFocused && !focused) { onTyping(true); if (!selected) onPick() }
                    if (focused && !it.isFocused) { onTyping(false); if (value != text) onCommit(value) }
                    focused = it.isFocused
                },
            )
        }
        if (selected) Row(Modifier.padding(start = 50.dp, top = 2.dp, bottom = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onSplit != null) LineAction("Split", Lucide.Split, onClick = onSplit)
            if (onMerge != null) LineAction("Join next", Lucide.Merge, onClick = onMerge)
            LineAction("Delete", Lucide.Trash2, danger = true, onClick = onDelete)
        }
    }
}

/** A small button under a picked row. */
@Composable
internal fun LineAction(label: String, icon: com.reelcap.app.ui.icons.LucideIcon, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) RC.Danger else RC.TextPrimary
    Row(
        Modifier.pressScale(scaleTo = 0.94f, onClick = onClick).clip(RCShapes.Pill).background(RC.Bg).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        com.reelcap.app.ui.icons.LIcon(icon, null, tint = ink, size = 14.dp, strokeWidth = 2.1f)
        Text(label, style = RCType.NavLabel.copy(fontSize = 13.sp), color = ink, maxLines = 1)
    }
}

/** Fixes a word everywhere at once: a name that was heard wrong, or a word to take out. */
@Composable
private fun ReplaceWords(vm: EditorViewModel, project: Project, onClose: () -> Unit) {
    var find by remember { mutableStateOf("") }
    var with by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val n = remember(find, project.groups, project.graphics) { if (find.isBlank()) 0 else vm.countWords(find) }
    Column(Modifier.padding(horizontal = PanelSide).padding(bottom = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LineField(find, { find = it }, "Find a word", Modifier.weight(1f))
            LineField(with, { with = it }, "Change to", Modifier.weight(1f))
        }
        VSpacer(8.dp)
        PrimaryButton(
            when { find.isBlank() -> "Type the word to fix"; n == 0 -> "Not in your captions"; with.isBlank() -> if (n == 1) "Take it out" else "Take out all $n"; n == 1 -> "Change it"; else -> "Change all $n" },
            { focus.clearFocus(); vm.replaceWords(find, with); onClose() }, enabled = n > 0, kind = ButtonKind.Cream,
        )
    }
}

/** A plain one-line field with a hint in it. */
@Composable
internal fun LineField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    Box(modifier.clip(RCShapes.SmallCard).background(RC.SurfaceRaised).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(hint, style = RCType.BodyRow.copy(fontSize = 15.sp), color = RC.TextTertiary, maxLines = 1)
        BasicTextField(
            value, onChange, singleLine = true, textStyle = RCType.BodyRow.copy(fontSize = 15.sp), cursorBrush = SolidColor(RC.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ------------------------------------------------------------------ Trim

@Composable
fun TrimPanel(project: Project, threshold: Float, vm: EditorViewModel, onDismiss: () -> Unit) {
    val whole = 0L..project.durationMs
    var range by remember(project.trim, project.durationMs) { mutableStateOf(project.trim?.let { it.startMs..it.endMs } ?: whole) }
    var db by remember { mutableFloatStateOf(threshold) }
    val frames by vm.filmstrip.collectAsStateWithLifecycle()
    ToolSheet("Trim", onDismiss, action = { if (project.trim != null) TitleAction("Reset", Lucide.RotateCcw) { vm.setTrim(0, project.durationMs) } }) {
        Column(Modifier.padding(horizontal = PanelSide)) {
            Row {
                Text(Format.clock(range.first), style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary, modifier = Modifier.weight(1f))
                Text("${Format.duration(project.editedDurationMs)} of ${Format.duration(project.durationMs)}", style = RCType.Meta, color = RC.TextTertiary)
                Text(Format.clock(range.last), style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
            }
            VSpacer(8.dp)
            TrimStrip(frames, project.durationMs, range, onChange = { range = it }) { vm.setTrim(range.first, range.last) }
        }
        VSpacer(12.dp)
        val pauses = remember(project.silences, project.trim, project.action) { project.pausesInTrim() }
        val pausesName = if (pauses.size == 1) "pause" else "pauses"
        ListRow(
            Lucide.Scissors, "Cut silences",
            subtitle = when {
                project.allAction && !project.cutSilences -> "Off, so the action stays in"
                pauses.isEmpty() -> "No pauses found"
                project.cutSilences -> "${pauses.size} $pausesName cut · ${"%.1f".format(pauses.sumOf { it.durationMs } / 1000f)} s shorter"
                else -> "${pauses.size} $pausesName found"
            },
            trailing = RowTrailing.Toggle(project.cutSilences, vm::setCutSilences),
        )
        if (project.cutSilences) ListRow(
            Lucide.Zap, "Tight pacing",
            subtitle = "Cuts every pause, not just long ones",
            trailing = RowTrailing.Toggle(project.tightPacing) { vm.setTightPacing(it) },
        )
        if (project.cutSilences) LabeledSlider(
            "How much to cut", com.reelcap.app.audio.PauseFinder.strengthWord(db), db, -55f..-25f, { db = it }, { vm.redetectSilences(db) },
            Modifier.padding(horizontal = PanelSide).padding(top = 12.dp, bottom = 4.dp),
        )
        val fillerCount = remember(project.groups) { com.reelcap.app.caption.FillerWords.spans(project.groups.flatMap { it.words }).size }
        ListRow(
            Lucide.MicOff, "Cut filler words",
            subtitle = if (fillerCount == 0) "No um, uh or repeats found" else "$fillerCount um, uh and repeated words",
            trailing = RowTrailing.Toggle(project.cutFillers, vm::setCutFillers), divider = false,
        )
    }
}

// ------------------------------------------------------------------ Zoom

@Composable
fun ZoomPanel(project: Project, timeMap: TimeMap, vm: EditorViewModel, onDismiss: () -> Unit) {
    ToolSheet("Zoom", onDismiss, scroll = false, action = { TitleAction("Add", Lucide.Plus) { vm.addZoomAtPlayhead() } }) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(bottom = 8.dp)) {
            item(key = "auto") { ListRow(Lucide.WandSparkles, "Auto zoom on key words", trailing = RowTrailing.Toggle(project.autoZoom, vm::setAutoZoom)) }
            if (project.zooms.isEmpty()) item(key = "none") { PanelEmpty("No zooms yet. Move the playhead to a strong word, then tap Add.") }
            items(project.zooms, key = { it.id }) { z ->
                CueRow(
                    if (z.auto) "On a key word" else "Zoom", Format.clock(timeMap.toEdited(z.atMs)),
                    listOf(1.1f to "Soft", 1.15f to "Mid", 1.25f to "Strong"), z.scale,
                    onOpen = { vm.playFrom(timeMap.toEdited(z.atMs) - 500) }, onLevel = { vm.setZoomScale(z.id, it); vm.playFrom(timeMap.toEdited(z.atMs) - 500) },
                    onRemove = { vm.removeZoom(z.id) },
                )
            }
        }
    }
}

/** One thing that happens at a moment (a zoom, a sound): when, how strong, and a way to take it out. */
@Composable
private fun CueRow(title: String, time: String, levels: List<Pair<Float, String>>, level: Float, onOpen: () -> Unit, onLevel: (Float) -> Unit, onRemove: () -> Unit) {
    // Anything between two levels shows as the nearest one.
    val now = levels.minByOrNull { kotlin.math.abs(it.first - level) }
    Row(Modifier.fillMaxWidth().padding(horizontal = PanelSide).bottomLine(RC.Border).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).pressScale(onClick = onOpen).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(RCShapes.Pill).background(RC.SurfaceRaised), contentAlignment = Alignment.Center) { com.reelcap.app.ui.icons.LIcon(Lucide.Play, "Play", size = 14.dp, strokeWidth = 2.2f) }
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = RCType.BodyRow.copy(fontSize = 15.sp), maxLines = 1)
                Text(time, style = RCType.Meta)
            }
        }
        levels.forEach { l ->
            val on = l == now
            Box(
                Modifier.padding(horizontal = 2.dp).pressScale(scaleTo = 0.92f) { onLevel(l.first) }.clip(RCShapes.Pill)
                    .background(if (on) RC.TextPrimary else RC.SurfaceRaised).padding(horizontal = 10.dp, vertical = 8.dp),
            ) { Text(l.second, style = RCType.NavLabel, color = if (on) RC.OnInk else RC.TextSecondary, maxLines = 1) }
        }
        HeaderIconButton(Lucide.Trash2, "Remove", onRemove, tint = RC.Danger)
    }
}

// ------------------------------------------------------------------ Sounds

/**
 * Sound effects: tap one to hear it, then add it at the playhead. All of them are made from noise and
 * clicks, never music.
 */
@Composable
fun SoundsPanel(project: Project, timeMap: TimeMap, vm: EditorViewModel, onDismiss: () -> Unit) {
    val offered = com.reelcap.app.data.SoundEffects.offered
    var chosen by remember { mutableStateOf(offered.firstOrNull()?.id) }
    ToolSheet(
        "Sounds", onDismiss, scroll = false,
        action = { chosen?.let { id -> TitleAction("Add ${com.reelcap.app.data.SoundEffects.label(id)}", Lucide.Plus) { vm.addSoundAtPlayhead(id) } } },
    ) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(bottom = 8.dp)) {
            item(key = "pick") {
                PanelHint("Tap a sound to hear it, then add it where the playhead is. No music, ever.")
                VSpacer(12.dp)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PanelSide),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { offered.forEach { e -> ChoicePill(e.label, e.id == chosen, Lucide.AudioLines) { chosen = e.id; vm.playSound(e.id) } } }
                VSpacer(8.dp)
            }
            if (project.sfx.isEmpty()) item(key = "none") { PanelEmpty("No sounds in this video yet.") }
            items(project.sfx, key = { it.id }) { c ->
                CueRow(
                    com.reelcap.app.data.SoundEffects.label(c.kind), Format.clock(timeMap.toEdited(c.atMs)),
                    listOf(0.4f to "Soft", 0.7f to "Mid", 1f to "Loud"), c.volume,
                    onOpen = { vm.playFrom(timeMap.toEdited(c.atMs) - 500) }, onLevel = { v -> vm.setSoundVolume(c.id, v); vm.playSound(c.kind, v) },
                    onRemove = { vm.removeSound(c.id) },
                )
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
    onReplace: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // Opened from a picked one, the list starts there.
    val list = rememberLazyListState(remember { state.brolls.indexOfFirst { it.id == state.selectedBRollId }.let { if (it < 0) 0 else it + 1 } })
    ToolSheet(
        "B-roll", onDismiss, scroll = false,
        action = { TitleAction(if (state.importingBRoll) "Adding…" else "Add", Lucide.Plus, enabled = !state.importingBRoll, onClick = onAdd) },
    ) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list, contentPadding = PaddingValues(bottom = 8.dp)) {
            item(key = "add") {
                PanelHint("Show your own clips or photos while you keep talking. They have no sound, so your voice stays clear.")
                VSpacer(12.dp)
                Row(Modifier.fillMaxWidth().padding(horizontal = PanelSide), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigChoice(Lucide.WandSparkles, if (state.importingBRoll) "Placing…" else "Auto place", "Pick up to 12, Edio spreads them out", Modifier.weight(1f), enabled = !state.importingBRoll, onClick = onAuto)
                    if (com.reelcap.app.update.Live.current.flags.brollIdeas) BigChoice(Lucide.Sparkles, "Ideas", "Where it fits and what to show", Modifier.weight(1f)) { vm.openBRollIdeas() }
                }
                VSpacer(6.dp)
                if (state.brolls.isEmpty()) PanelEmpty("Nothing added yet.")
            }
            items(state.brolls, key = { it.id }) { r -> BRollRow(r, thumbs[r.id], r.id == state.selectedBRollId, vm, onReplace) }
        }
    }
}

/** A tappable card with an icon, a name and a line on what it does. */
@Composable
internal fun BigChoice(icon: com.reelcap.app.ui.icons.LucideIcon, title: String, text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Column(modifier.pressScale(enabled = enabled, onClick = onClick).clip(RCShapes.Card).background(RC.SurfaceRaised).padding(14.dp)) {
        com.reelcap.app.ui.icons.LIcon(icon, null, tint = RC.AccentSoft, size = 20.dp)
        VSpacer(8.dp)
        Text(title, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
        Text(text, style = RCType.Meta, maxLines = 2)
    }
}

@Composable
private fun BRollRow(r: com.reelcap.app.data.RenderBRoll, thumb: androidx.compose.ui.graphics.ImageBitmap?, selected: Boolean, vm: EditorViewModel, onReplace: (String) -> Unit) {
    val b = r.b
    val isVideo = b.kind == com.reelcap.app.data.BRollKind.VIDEO
    Column(Modifier.fillMaxWidth().padding(horizontal = PanelSide).bottomLine(RC.Border).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pressScale(scaleTo = 0.99f) { if (selected) vm.selectBRoll(null) else { vm.pause(); vm.selectBRoll(b.id); vm.seekEdited(r.startMs + 400) } }) {
            Box(Modifier.size(width = 40.dp, height = 56.dp).clip(RCShapes.Tile).background(RC.SurfaceRaised).border(if (selected) 2.dp else 1.dp, if (selected) RC.TextPrimary else RC.Border, RCShapes.Tile)) {
                thumb?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize()) }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(if (isVideo) "Clip" else "Photo", style = RCType.BodyRow)
                Text("${Format.clock(r.startMs)} – ${Format.clock(r.endMs)}", style = RCType.Meta)
            }
            HeaderIconButton(Lucide.Trash2, "Remove B-roll", { vm.removeBRoll(b.id) }, tint = RC.Danger)
        }
        if (selected) {
            var dur by remember(b.durationMs) { mutableFloatStateOf(b.durationMs.toFloat()) }
            val maxDur = b.maxDurationMs.coerceAtMost(15_000).toFloat().coerceAtLeast(600f)
            VSpacer(12.dp)
            LabeledSlider("Length", "${"%.1f".format(dur / 1000f)} s", dur.coerceIn(300f, maxDur), 300f..maxDur, { dur = it }, { vm.setBRollDuration(b.id, dur.toLong()) })
            if (isVideo && b.mediaDurationMs > 900) {
                var start by remember(b.clipStartMs) { mutableFloatStateOf(b.clipStartMs.toFloat()) }
                val maxStart = (b.mediaDurationMs - 300).toFloat()
                LabeledSlider("Starts at", Format.clock(start.toLong()), start.coerceIn(0f, maxStart), 0f..maxStart, { start = it }, { vm.setBRollClipStart(b.id, start.toLong()) })
            }
            VSpacer(4.dp)
            PanelLabel("Motion")
            ChoiceRow(com.reelcap.app.data.BRollMotion.entries, b.motion, { it.label }) { vm.setBRollMotion(b.id, it); vm.playFrom(r.startMs) }
            VSpacer(12.dp)
            PanelLabel("Comes in with")
            ChoiceRow(com.reelcap.app.data.BRollTransition.entries, b.transition, { it.label }) { vm.setBRollTransition(b.id, it); vm.playFrom(r.startMs - 500) }
            VSpacer(12.dp)
            ActionPills(
                Triple("Replace", Lucide.Image) { onReplace(b.id) },
                Triple("Duplicate", Lucide.Copy) { vm.duplicateBRoll(b.id) },
                Triple("Move here", Lucide.LocateFixed) { vm.moveBRollToPlayhead(b.id) },
                Triple("Play", Lucide.Play) { vm.playFrom(r.startMs - 300) },
            )
        }
    }
}

/** A row of small buttons for the thing being edited. */
@Composable
internal fun ActionPills(vararg actions: Triple<String, com.reelcap.app.ui.icons.LucideIcon, () -> Unit>, side: androidx.compose.ui.unit.Dp = 0.dp) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        actions.forEach { (label, icon, run) -> ChoicePill(label, false, icon, run) }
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
    GraphicType.IMAGE -> Lucide.Image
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

/** Pop-ups that show over the video and can turn into one another. Titles, scenes and plain text have their own controls. */
private val PopupTypes = GraphicType.entries - GraphicType.SCENE - GraphicType.TITLE - GraphicType.TEXT - GraphicType.IMAGE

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
    GraphicType.IMAGE -> if (fillsFrame) "Full-frame picture" else "Picture"
    GraphicType.TITLE -> rows.joinToString(" ") { it.text }.trim().ifBlank { "Title" }.let { if (it.length > 40) it.take(39).trimEnd() + "…" else it }
}

/** Titles, pop-up cards and phone notifications. Text, stickers and scenes have tools of their own. */
@Composable
fun GraphicsPanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val popups = project.graphics.filterNot { it.isScene || it.isText || it.isSticker || it.isPicture }
    val list = rememberLazyListState()
    // One picked (from here, the video or the timeline) or just added: its row comes to the top.
    LaunchedEffect(state.selectedGraphicId) {
        val i = popups.indexOfFirst { it.id == state.selectedGraphicId }
        if (i >= 0) list.animateScrollToItem(i + 1)
    }
    ToolSheet("Motion graphics", onDismiss, scroll = false) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list, contentPadding = PaddingValues(bottom = 8.dp)) {
            item(key = "add") {
                PanelLabel("Added for you", Modifier.padding(horizontal = PanelSide))
                com.reelcap.app.ui.components.PillSegmented(
                    AutoAdds.entries.filter { it != AutoAdds.TITLES || com.reelcap.app.update.Live.current.flags.titles }, project.autoAdds, vm::setAutoAdds,
                    Modifier.padding(horizontal = PanelSide), label = { it.label }, height = 40.dp,
                )
                VSpacer(14.dp)
                PanelLabel("Look of pop-ups", Modifier.padding(horizontal = PanelSide))
                com.reelcap.app.ui.components.PillSegmented(
                    com.reelcap.app.data.GraphicLook.entries.toList(), project.effects.graphicLook, vm::setGraphicLook,
                    Modifier.padding(horizontal = PanelSide), label = { it.label }, height = 40.dp,
                )
                VSpacer(14.dp)
                PanelLabel("Add at the playhead", Modifier.padding(horizontal = PanelSide))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PanelSide),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (listOf(GraphicType.TITLE) + PopupTypes).forEach { t -> ChoicePill(t.label, false, t.icon()) { vm.addGraphicAtPlayhead(t) } }
                    ChoicePill("Notification", false, Lucide.Bell) { vm.addNoticeAtPlayhead() }
                }
                VSpacer(10.dp)
                if (popups.isEmpty()) PanelEmpty(if (project.autoAdds != AutoAdds.NONE) "Nothing to animate was found in what you say. Add one above." else "No graphics yet.")
                else PanelHint("Drag one on the video to move it. Pinch to resize, twist to turn.")
            }
            items(popups, key = { it.id }) { g -> GraphicRow(g, state.timeMap, g.id == state.selectedGraphicId, vm) }
        }
    }
}

@Composable
private fun GraphicRow(g: Graphic, timeMap: TimeMap, selected: Boolean, vm: EditorViewModel) {
    val cut = !timeMap.shows(g.atMs)
    Column(Modifier.fillMaxWidth().padding(horizontal = PanelSide).bottomLine(RC.Border).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pressScale(scaleTo = 0.99f) { vm.selectGraphic(if (selected) null else g.id); if (!selected) vm.previewGraphic(g) }) {
            Box(
                Modifier.size(40.dp).clip(RCShapes.Tile).background(if (selected) RC.AccentCircle else RC.SurfaceRaised),
                contentAlignment = Alignment.Center,
            ) { com.reelcap.app.ui.icons.LIcon(if (g.isNotice) Lucide.Bell else g.type.icon(), null, tint = if (selected) RC.AccentSoft else RC.TextPrimary, size = 18.dp) }
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.summary(), style = RCType.BodyRow, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(
                    (if (cut) "In a cut part" else Format.clock(timeMap.toEdited(g.atMs))) + " · " + (if (g.isNotice) "Notification" else g.type.label) + if (g.auto) " · Added for you" else "",
                    style = RCType.Meta, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            HeaderIconButton(Lucide.Trash2, "Remove graphic", { vm.removeGraphic(g.id) }, tint = RC.Danger)
        }
        if (selected) {
            if (g.isPopUp) {
                VSpacer(12.dp)
                PanelLabel("Kind")
                ChoiceRow(PopupTypes, g.type, { it.label }) { t ->
                    vm.updateGraphic(g.id) { it.copy(type = t, design = -1, live = null, suffix = if (t == GraphicType.PERCENT) "%" else it.suffix.takeIf { s -> s != "%" } ?: "") }
                }
            }
            if (!g.isNotice) {
                VSpacer(12.dp)
                PanelLabel("Design")
                // Designs that came over the air follow the built-in ones; one this video uses stays even after it's taken away.
                val extra = com.reelcap.app.data.PopupDesigns.forType(g.type).let { l -> g.live?.takeIf { d -> l.none { it.id == d.id } }?.let { l + it } ?: l }
                val current = when {
                    g.live != null -> -1
                    g.design in g.type.designs.indices -> g.design
                    g.type == GraphicType.TOPIC || g.isTitle -> 0
                    else -> kotlin.math.abs(g.id.hashCode() / 7) % 3
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    g.type.designs.forEachIndexed { i, name -> ChoicePill(name, i == current) { vm.updateGraphic(g.id) { it.copy(design = i, live = null) }; vm.playGraphic(g) } }
                    extra.forEach { d -> ChoicePill(d.name, g.live?.id == d.id) { vm.updateGraphic(g.id) { it.copy(live = d) }; vm.playGraphic(g) } }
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
            VSpacer(12.dp)
            var dur by remember(g.durationMs) { mutableFloatStateOf(g.durationMs.toFloat()) }
            val most = maxOf(8000f, g.durationMs.toFloat())
            LabeledSlider("Length", "${"%.1f".format(dur / 1000f)} s", dur, 1000f..most, { dur = it }, { vm.updateGraphic(g.id) { it.copy(durationMs = dur.toLong()) } })
            VSpacer(6.dp)
            ActionPills(
                Triple("Duplicate", Lucide.Copy) { vm.duplicateGraphic(g.id) },
                Triple("Move here", Lucide.LocateFixed) { vm.moveGraphicToPlayhead(g.id) },
                Triple("Play", Lucide.Play) { vm.playGraphic(g) },
            )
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
                        RowLooks.forEach { k -> ChoicePill(k.label, k == r.kind) { change(i) { it.copy(kind = k) }; vm.previewGraphic(g) } }
                    }
                    VSpacer(6.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.reelcap.app.data.TitleMark.entries.forEach { m -> ChoicePill(m.label, m == r.mark) { change(i) { it.copy(mark = m, markMs = it.atMs + 420) } } }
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
    // Follows undo too.
    var hook by remember(effects.hookText) { mutableStateOf(effects.hookText) }
    val focus = LocalFocusManager.current
    ToolSheet("Effects", onDismiss) {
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
            Text("Big words over the first seconds, to stop the scroll.", style = RCType.Meta)
            VSpacer(10.dp)
            Box(Modifier.fillMaxWidth().clip(RCShapes.SmallCard).background(RC.SurfaceRaised).border(1.dp, RC.Border, RCShapes.SmallCard).padding(14.dp)) {
                if (hook.isEmpty()) Text("e.g. 3 mistakes killing your reels", style = RCType.BodyRow, color = RC.TextTertiary)
                BasicTextField(
                    hook, { hook = it.replace('\n', ' ').take(80) }, textStyle = RCType.BodyRow, cursorBrush = SolidColor(RC.Accent), modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
            }
            VSpacer(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (effects.hookText.isNotEmpty()) PrimaryButton("Remove", { focus.clearFocus(); hook = ""; vm.setEffects(effects.copy(hookText = "")) }, Modifier.weight(1f), kind = ButtonKind.Surface)
                PrimaryButton(if (effects.hookText.isEmpty()) "Add hook" else "Save hook", { focus.clearFocus(); vm.setEffects(effects.copy(hookText = hook.trim())); vm.playFrom(0) }, Modifier.weight(1f), enabled = hook.isNotBlank() && hook.trim() != effects.hookText)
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
    ToolSheet("Looks", onDismiss, action = { if (picked != null) TitleAction("Undo", Lucide.Undo2) { vm.undo(); picked = null } }) {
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
