package com.reelcap.app.ui.editor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.caption.FillerWords
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Project
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

/** One line of the brief: what the edit did, in plain words. */
private data class BriefRow(
    val item: BriefItem?,
    val icon: LucideIcon,
    val tint: Color,
    val title: String,
    val detail: String,
    /** For things that are off: the button that turns them on. */
    val turnOn: String? = null,
)

/**
 * The edit brief: everything the automatic edit did, one line each in plain words, so a beginner
 * can see what's in their reel and take out anything they don't want with one tap (and put it back).
 */
@Composable
fun BriefSheet(
    project: Project,
    state: EditorState,
    vm: EditorViewModel,
    simple: Boolean,
    onShowAllTools: () -> Unit,
    onOpenStyle: () -> Unit,
    onDismiss: () -> Unit,
) {
    val removed by vm.briefRemoved.collectAsStateWithLifecycle()
    val followProgress by vm.followProgress.collectAsStateWithLifecycle()
    val rows = briefRows(project, state, removed, followProgress)

    RCBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 22.dp)) {
                val docked = com.reelcap.app.ui.components.LocalDockedSheet.current
                Text(
                    "Your edit, at a glance", style = RCType.SubTitle.copy(fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.padding(end = if (docked) 40.dp else 0.dp),
                )
                VSpacer(4.dp)
                Text("Everything Edio did to your video. Tap ✕ on anything you don't want.", style = RCType.Meta)
                VSpacer(14.dp)
                StatStrip(project, state)
                VSpacer(16.dp)
            }
            // Captions are the heart of the edit: no remove, just a quick way to change their look.
            BriefCard(
                BriefRow(null, Lucide.Captions, RC.Accent, "Captions", "${project.groups.size} lines, with key words highlighted"),
                removed = false,
                action = { Pill("Change look", RC.Accent, onOpenStyle) },
            )
            rows.forEach { row ->
                val isRemoved = row.item != null && row.item in removed
                BriefCard(row, isRemoved) {
                    when {
                        isRemoved -> Pill("Add back", RC.TextPrimary) { vm.briefRestore(row.item!!) }
                        row.turnOn != null -> Pill(row.turnOn, RC.Accent) { if (row.item == BriefItem.FOLLOW) vm.setFollow(true) }
                        row.item != null -> RemoveButton { vm.briefRemove(row.item) }
                    }
                }
            }
            VSpacer(10.dp)
            if (simple) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(RC.Surface)
                        .pressScale(onClick = onShowAllTools).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.SlidersHorizontal, null, size = 18.dp, tint = RC.TextSecondary)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("Simple editor is on", style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
                        Text("Only the main tools show. Tap to see every tool.", style = RCType.Meta)
                    }
                    LIcon(Lucide.ChevronRight, null, size = 18.dp, tint = RC.TextTertiary)
                }
            }
            VSpacer(18.dp)
        }
    }
}

/** Length now (and before), captions and cuts, as three quick numbers. */
@Composable
private fun StatStrip(project: Project, state: EditorState) {
    val cuts = project.keepSegments.zipWithNext().count { (a, b) -> b.startMs > a.endMs }
    val saved = (project.durationMs - project.editedDurationMs).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat(Format.duration(project.editedDurationMs), if (saved >= 500) "was ${Format.duration(project.durationMs)}" else "long", strike = saved >= 500, Modifier.weight(1f))
        Stat("${project.groups.size}", "captions", false, Modifier.weight(1f))
        Stat("$cuts", if (cuts == 1) "cut" else "cuts", false, Modifier.weight(1f))
    }
}

@Composable
private fun Stat(value: String, label: String, strike: Boolean, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(RC.Surface).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = RCType.SubTitle.copy(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp))
        Text(label, style = RCType.Meta.copy(textDecoration = if (strike) TextDecoration.LineThrough else null))
    }
}

@Composable
private fun BriefCard(row: BriefRow, removed: Boolean, action: @Composable () -> Unit) {
    val fade by animateFloatAsState(if (removed) 0.45f else 1f, label = "brief-fade")
    val edge by animateColorAsState(if (removed) RC.Border else row.tint.copy(alpha = 0.22f), label = "brief-edge")
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(RC.Card).border(1.dp, edge, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).alpha(fade).clip(CircleShape).background(row.tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) { LIcon(row.icon, null, size = 19.dp, tint = row.tint) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp).alpha(fade)) {
            Text(
                row.title,
                style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold, textDecoration = if (removed) TextDecoration.LineThrough else null),
            )
            Text(if (removed) "Removed from your video" else row.detail, style = RCType.Meta, maxLines = 2)
        }
        action()
    }
}

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(RC.Surface).pressScale(scaleTo = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LIcon(Lucide.X, "Remove", size = 17.dp, tint = RC.TextSecondary, strokeWidth = 2.2f) }
}

@Composable
private fun Pill(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).pressScale(scaleTo = 0.92f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) { Text(text, style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = color) }
}

/** The brief's lines for what the edit has (or had, when removed), in a fixed order. */
private fun briefRows(p: Project, state: EditorState, removed: Set<BriefItem>, followProgress: Float?): List<BriefRow> {
    val rows = mutableListOf<BriefRow>()
    fun shown(item: BriefItem, has: Boolean) = has || item in removed

    val pauses = p.silences.filter { s -> p.trim == null || (s.endMs > p.trim.startMs && s.startMs < p.trim.endMs) }
    if (shown(BriefItem.PAUSES, p.cutSilences && pauses.isNotEmpty())) {
        val secs = pauses.sumOf { it.durationMs } / 1000f
        rows += BriefRow(BriefItem.PAUSES, Lucide.Scissors, RC.Success, "Pauses cut", "Took out ${pauses.size} silent ${if (pauses.size == 1) "gap" else "gaps"} (${"%.1f".format(secs)} s) so it moves fast")
    }
    val fillers = FillerWords.spans(p.groups.flatMap { it.words }.ifEmpty { p.words }).size
    if (shown(BriefItem.FILLERS, p.cutFillers && fillers > 0)) {
        rows += BriefRow(BriefItem.FILLERS, Lucide.MicOff, RC.Success, "Filler words cut", "Removed $fillers \"um\", \"uh\" and repeats")
    }
    if (shown(BriefItem.VIRAL, p.effects.viral)) {
        val slams = state.timeline.motion?.slams?.size ?: 0
        rows += BriefRow(
            BriefItem.VIRAL, Lucide.Zap, Color(0xFFFF8A1F), "Viral motion",
            "The camera reframes as you talk" + if (slams > 0) ", and $slams big-word ${if (slams == 1) "hit" else "hits"}" else "",
        )
    }
    rows += when {
        followProgress != null -> BriefRow(null, Lucide.ScanFace, Color(0xFF2F6BFF), "Camera follow", "Finding you in the video… ${(followProgress * 100).toInt()}%")
        p.effects.follow || BriefItem.FOLLOW in removed -> BriefRow(BriefItem.FOLLOW, Lucide.ScanFace, Color(0xFF2F6BFF), "Camera follow", "The frame moves with you when you move")
        else -> BriefRow(BriefItem.FOLLOW, Lucide.ScanFace, Color(0xFF2F6BFF), "Camera follow", "Off. Keeps you in frame when you move around", turnOn = "Turn on")
    }
    val popups = p.graphics.count { it.type != GraphicType.TEXT }
    if (shown(BriefItem.POPUPS, popups > 0)) {
        rows += BriefRow(BriefItem.POPUPS, Lucide.ChartColumn, Color(0xFFE0A000), "Pop-ups", "$popups animated ${if (popups == 1) "card" else "cards"} for numbers, steps and topics")
    }
    val texts = p.graphics.count { it.type == GraphicType.TEXT }
    if (shown(BriefItem.TEXT, texts > 0)) {
        rows += BriefRow(BriefItem.TEXT, Lucide.Type, RC.TextSecondary, "Text on screen", "$texts text ${if (texts == 1) "label" else "labels"} you added")
    }
    if (shown(BriefItem.ZOOMS, p.zooms.isNotEmpty())) {
        rows += BriefRow(BriefItem.ZOOMS, Lucide.ZoomIn, Color(0xFF8E5CFF), "Zoom punches", "${p.zooms.size} quick zoom-ins on key moments")
    }
    if (shown(BriefItem.EMOJI, p.effects.emojiPops)) {
        rows += BriefRow(BriefItem.EMOJI, Lucide.Smile, Color(0xFFFF4F8B), "Emoji pops", "Little emojis pop up on key words")
    }
    if (shown(BriefItem.BROLL, p.broll.isNotEmpty())) {
        rows += BriefRow(BriefItem.BROLL, Lucide.Film, RC.BrollText, "B-roll", "${p.broll.size} ${if (p.broll.size == 1) "clip or photo" else "clips and photos"} over your talking")
    }
    if (shown(BriefItem.COLOR, !p.grade.isIdentity)) {
        rows += BriefRow(BriefItem.COLOR, Lucide.Contrast, Color(0xFF00A3A3), "Color look", "${p.grade.filter.label} filter on your video")
    }
    if (shown(BriefItem.HOOK, p.effects.hookText.isNotBlank())) {
        rows += BriefRow(BriefItem.HOOK, Lucide.Megaphone, RC.Accent, "Title hook", "\"${p.effects.hookText.ifBlank { "Hook" }}\" for the first seconds")
    }
    return rows
}

