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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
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
import com.reelcap.app.ui.components.RCSwitch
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
    @Suppress("unused") val tint: Color,
    val title: String,
    val detail: String,
    /** For things that are off: the switch turns them on. */
    val turnOn: String? = null,
)

/** Which group a line sits in. */
private fun group(item: BriefItem?): String = when (item) {
    BriefItem.PAUSES, BriefItem.FILLERS -> "Cuts"
    BriefItem.TITLES, BriefItem.POPUPS, BriefItem.SCENES, BriefItem.TEXT, BriefItem.EMOJI, BriefItem.HOOK, BriefItem.BROLL -> "On screen"
    BriefItem.COLOR -> "Look"
    else -> "Motion" // viral, follow (also while it is still finding you), zooms
}

/**
 * The edit summary: everything the automatic edit did, grouped, with a switch on each line so a
 * beginner can take out anything they don't want (and put it back) without opening a tool.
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
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                val docked = com.reelcap.app.ui.components.LocalDockedSheet.current
                Text(
                    com.reelcap.app.ui.update.liveText("brief.title", "Edit summary"),
                    style = RCType.SubTitle.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.4).sp),
                    modifier = Modifier.padding(end = if (docked) 40.dp else 0.dp),
                )
                VSpacer(4.dp)
                Text(
                    com.reelcap.app.ui.update.liveText("brief.subtitle", "What Edio did to your video. Switch off anything you don't want."),
                    style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = RC.TextSecondary,
                )
                VSpacer(16.dp)
                StatStrip(project)
                VSpacer(20.dp)
            }
            // Captions are the heart of the edit: no switch, just a way to change their look.
            Section("Captions") {
                BriefLine(Lucide.Captions, "Captions", "${project.groups.size} lines, key words highlighted", removed = false) {
                    Row(
                        Modifier.pressScale(scaleTo = 0.94f, onClick = onOpenStyle).clip(RoundedCornerShape(8.dp)).padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Style", style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = RC.TextSecondary)
                        LIcon(Lucide.ChevronRight, null, size = 16.dp, tint = RC.TextTertiary)
                    }
                }
            }
            listOf("Cuts", "Motion", "On screen", "Look").forEach { name ->
                val inGroup = rows.filter { group(it.item) == name }
                if (inGroup.isNotEmpty()) Section(name) {
                    inGroup.forEachIndexed { i, row ->
                        if (i > 0) Box(Modifier.padding(start = 50.dp).fillMaxWidth().height(1.dp).background(RC.Divider))
                        val isRemoved = row.item != null && row.item in removed
                        val on = row.item != null && !isRemoved && row.turnOn == null
                        BriefLine(row.icon, row.title, if (isRemoved) "Off. Switch on to put it back" else row.detail, isRemoved || row.turnOn != null) {
                            if (row.item != null) RCSwitch(on, { want ->
                                when {
                                    !want -> vm.briefRemove(row.item)
                                    isRemoved -> vm.briefRestore(row.item)
                                    row.item == BriefItem.FOLLOW -> vm.setFollow(true)
                                }
                            }, description = row.title)
                        }
                    }
                }
            }
            if (simple) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                        .pressScale(onClick = onShowAllTools).clip(SmoothCorners(14.dp))
                        .border(1.dp, RC.Border, SmoothCorners(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.SlidersHorizontal, null, size = 18.dp, tint = RC.TextSecondary)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Simple editor is on", style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold))
                        Text("Only the main tools show. Tap to see every tool.", style = RCType.Meta, color = RC.TextSecondary)
                    }
                    LIcon(Lucide.ChevronRight, null, size = 18.dp, tint = RC.TextTertiary)
                }
            }
            VSpacer(18.dp)
        }
    }
}

/** Length now (and before), captions and cuts, as numbers in a row with thin rules between. */
@Composable
private fun StatStrip(project: Project) {
    val cuts = project.keepSegments.zipWithNext().count { (a, b) -> b.startMs > a.endMs }
    val saved = (project.durationMs - project.videoEditedMs).coerceAtLeast(0)
    val shape = SmoothCorners(14.dp)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).border(1.dp, RC.Border, shape).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Stat(Format.duration(project.editedDurationMs), if (saved >= 500) "from ${Format.duration(project.durationMs)}" else "length", Modifier.weight(1f))
        Box(Modifier.width(1.dp).fillMaxHeight().background(RC.Border))
        Stat("${project.groups.size}", "captions", Modifier.weight(1f))
        Box(Modifier.width(1.dp).fillMaxHeight().background(RC.Border))
        Stat("$cuts", if (cuts == 1) "cut" else "cuts", Modifier.weight(1f))
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 14.dp)) {
        Text(value, style = RCType.SubTitle.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.3).sp), color = RC.TextPrimary)
        Text(label, style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
    }
}

/** A titled group of lines in one card. */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(
        title, style = RCType.Section, color = RC.TextSecondary,
        modifier = Modifier.padding(start = 22.dp, bottom = 6.dp),
    )
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(SmoothCorners(16.dp)).background(RC.Card)
            .border(1.dp, RC.Border, SmoothCorners(16.dp)),
    ) { content() }
    VSpacer(18.dp)
}

@Composable
private fun BriefLine(icon: LucideIcon, title: String, detail: String, removed: Boolean, action: @Composable () -> Unit) {
    val fade by animateFloatAsState(if (removed) 0.5f else 1f, label = "brief-fade")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(icon, null, size = 20.dp, tint = RC.TextSecondary, modifier = Modifier.alpha(fade))
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp).alpha(fade)) {
            Text(title, style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp), color = RC.TextPrimary)
            Text(detail, style = RCType.Meta.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = RC.TextSecondary, maxLines = 2)
        }
        action()
    }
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
            (if (state.timeline.motion?.calm == true) "The camera reframes gently as you talk" else "The camera reframes as you talk") + if (slams > 0) ", and $slams big-word ${if (slams == 1) "hit" else "hits"}" else "",
        )
    }
    rows += when {
        followProgress != null -> BriefRow(null, Lucide.ScanFace, Color(0xFF2F6BFF), "Camera follow", "Finding you in the video… ${(followProgress * 100).toInt()}%")
        p.effects.follow || BriefItem.FOLLOW in removed -> BriefRow(BriefItem.FOLLOW, Lucide.ScanFace, Color(0xFF2F6BFF), "Camera follow", "The frame moves with you when you move")
        else -> BriefRow(BriefItem.FOLLOW, Lucide.ScanFace, Color(0xFF2F6BFF), "Camera follow", "Keeps you in frame when you move around", turnOn = "Turn on")
    }
    val titles = p.graphics.count { it.isTitle }
    if (shown(BriefItem.TITLES, titles > 0)) {
        rows += BriefRow(BriefItem.TITLES, Lucide.CaseUpper, Color(0xFFE0A000), "Titles", if (titles == 1) "A title lands over your head as you say it" else "$titles titles land over your head, word by word")
    }
    val popups = p.graphics.count { it.isPopUp }
    if (shown(BriefItem.POPUPS, popups > 0)) {
        rows += BriefRow(BriefItem.POPUPS, Lucide.ChartColumn, Color(0xFFE0A000), "Pop-ups", "$popups animated ${if (popups == 1) "card" else "cards"} for the things you talk about")
    }
    val scenes = p.graphics.count { it.isScene }
    if (shown(BriefItem.SCENES, scenes > 0)) {
        rows += BriefRow(BriefItem.SCENES, Lucide.Fullscreen, RC.Accent, "Full-screen scenes", if (scenes == 1) "Your strongest moment fills the whole screen" else "Your $scenes strongest moments fill the whole screen")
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

