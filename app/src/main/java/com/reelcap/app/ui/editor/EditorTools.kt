package com.reelcap.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.Graphic
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.ToolSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.fadingSides
import com.reelcap.app.ui.components.glass
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

/** Main tools scroll sideways; the last one fades out where there is more. */
internal val ToolWidth = 60.dp

/** Where a tool stands in the All tools list. */
internal enum class ToolGroup(val label: String) { EASY("Done for you"), CUT("Your clips"), WORDS("Words"), ADD("Add to the video"), PICTURE("Picture and sound") }

/**
 * Every tool in the order the toolbar shows them. The names are used in the live settings (ota/README.md) and by the
 * phone test, so they stay as they are.
 */
internal enum class Panel(val label: String, val icon: LucideIcon, val group: ToolGroup) {
    Brief("Brief", Lucide.ClipboardList, ToolGroup.EASY),
    Chat("AI", Lucide.MessageCircle, ToolGroup.EASY),
    Looks("Looks", Lucide.WandSparkles, ToolGroup.EASY),
    Captions("Captions", Lucide.Captions, ToolGroup.WORDS),
    Style("Style", Lucide.Palette, ToolGroup.WORDS),
    Position("Position", Lucide.Move, ToolGroup.WORDS),
    Text("Text", Lucide.Type, ToolGroup.WORDS),
    Stickers("Stickers", Lucide.Sticker, ToolGroup.ADD),
    Graphics("Graphics", Lucide.ChartColumn, ToolGroup.ADD),
    Scenes("Scenes", Lucide.Fullscreen, ToolGroup.ADD),
    BRoll("B-roll", Lucide.Film, ToolGroup.ADD),
    Pictures("Pictures", Lucide.Image, ToolGroup.ADD),
    /** Not panels: Add clip picks another video, Split cuts at the playhead, Speed picks the clip there and shows its speeds. */
    AddClip("Add clip", Lucide.Plus, ToolGroup.CUT),
    Split("Split", Lucide.Split, ToolGroup.CUT),
    Trim("Trim", Lucide.Scissors, ToolGroup.CUT),
    Speed("Speed", Lucide.Gauge, ToolGroup.CUT),
    Transitions("Transitions", Lucide.Blend, ToolGroup.CUT),
    Volume("Volume", Lucide.Volume2, ToolGroup.CUT),
    Crop("Crop", Lucide.Crop, ToolGroup.CUT),
    Ratio("Ratio", Lucide.Ratio, ToolGroup.CUT),
    Background("Background", Lucide.UserRound, ToolGroup.PICTURE),
    Color("Color", Lucide.Contrast, ToolGroup.PICTURE),
    Zoom("Zoom", Lucide.ZoomIn, ToolGroup.PICTURE),
    Effects("Effects", Lucide.Sparkles, ToolGroup.EASY),
    Sounds("Sounds", Lucide.AudioLines, ToolGroup.PICTURE),
    /** Saves what is on screen as a picture. */
    SaveFrame("Save frame", Lucide.Camera, ToolGroup.PICTURE);

    /** Has something to show under the preview; the others act at once. */
    val opens: Boolean get() = this != Chat && this != AddClip && this != Split && this != Speed && this != SaveFrame
}

/** The tools the simple editor shows: what most people need. */
private val SimplePanels = setOf(
    Panel.Brief, Panel.Chat, Panel.Looks, Panel.Captions, Panel.Style, Panel.Position, Panel.Text, Panel.Stickers, Panel.Scenes, Panel.BRoll, Panel.Pictures,
    Panel.AddClip, Panel.Split, Panel.Speed, Panel.Volume, Panel.Ratio, Panel.Background, Panel.Sounds,
)

/** The tool that changes a thing on the video. */
internal fun toolFor(g: Graphic): Panel = when {
    g.isScene -> Panel.Scenes
    g.isSticker -> Panel.Stickers
    g.isText -> Panel.Text
    g.isPicture -> Panel.Pictures
    else -> Panel.Graphics
}

internal val GraphicTools = setOf(Panel.Scenes, Panel.Stickers, Panel.Text, Panel.Pictures, Panel.Graphics)

/** The name on a tool; the AI's comes with the live settings. */
internal val Panel.title: String get() = if (this == Panel.Chat) com.reelcap.app.update.Live.current.ai.safeName.substringAfterLast(' ') else label

/** The tools there are right now, in the order and with the ones left out that the live settings ask for. */
internal fun toolsNow(simple: Boolean): List<Panel> {
    val live = com.reelcap.app.update.Live.current
    val hidden = live.ui.hideTools.map { com.reelcap.app.ui.update.toolKey(it) }.toSet()
    val simpleSet = live.ui.simpleTools.mapNotNull { n -> Panel.entries.firstOrNull { com.reelcap.app.ui.update.toolKey(it.name) == com.reelcap.app.ui.update.toolKey(n) } }.toSet().ifEmpty { SimplePanels }
    return com.reelcap.app.ui.update.orderedByLive(Panel.entries, live.ui.toolOrder) { it.name }.filter {
        (!simple || it in simpleSet) && com.reelcap.app.ui.update.toolKey(it.name) !in hidden && (it != Panel.Chat || (live.ai.on && live.ai.safeEndpoint != null))
    }
}

/** Every tool by what it is for, so nothing has to be looked for along the toolbar. */
@Composable
internal fun AllToolsSheet(simple: Boolean, onSimple: (Boolean) -> Unit, onPick: (Panel) -> Unit, onDismiss: () -> Unit) {
    val all = toolsNow(simple = false)
    ToolSheet("All tools", onDismiss) {
        ToolGroup.entries.forEach { group ->
            val tools = all.filter { it.group == group }
            if (tools.isEmpty()) return@forEach
            PanelLabel(group.label, Modifier.padding(horizontal = PanelSide))
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tools.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { t ->
                            Column(
                                Modifier.weight(1f).pressScale(scaleTo = 0.94f) { onPick(t) }.clip(RCShapes.SmallCard).background(RC.SurfaceRaised).padding(vertical = 13.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LIcon(t.icon, null, tint = RC.TextPrimary, size = 21.dp)
                                VSpacer(7.dp)
                                Text(t.title, style = RCType.NavLabel.copy(fontSize = 12.sp), color = RC.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
            VSpacer(16.dp)
        }
        ListRow(
            Lucide.SlidersHorizontal, "Simple toolbar", subtitle = "Only the main tools along the bottom",
            trailing = RowTrailing.Toggle(simple, onSimple), divider = false,
        )
    }
}

// ------------------------------------------------------------------ toolbar

/** Contextual toolbar: a back chip naming what is selected, then that item's actions. */
@Composable
internal fun ContextBar(title: String, onBack: () -> Unit, scroll: Boolean = true, items: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.fillMaxHeight().width(64.dp).pressScale(onClick = onBack),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(RC.Surface), contentAlignment = Alignment.Center) {
                LIcon(Lucide.ChevronLeft, "Done", tint = RC.TextPrimary, size = 18.dp)
            }
            Box(Modifier.height(4.dp))
            Text(title, style = RCType.NavLabel, color = RC.AccentSoft, maxLines = 1)
        }
        Box(Modifier.width(1.dp).height(36.dp).background(RC.Border))
        // Each kind of thing starts at its first action.
        key(title) {
            val along = rememberScrollState()
            Row(
                Modifier.weight(1f).fillMaxHeight().then(if (scroll) Modifier.fadingSides(along).horizontalScroll(along) else Modifier).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, content = items,
            )
        }
    }
}

@Composable
internal fun ToolItem(icon: LucideIcon, label: String, active: Boolean = false, enabled: Boolean = true, danger: Boolean = false, width: Dp = 64.dp, onClick: () -> Unit) {
    val tint = when {
        danger -> RC.Danger
        active -> RC.AccentSoft
        else -> RC.TextPrimary
    }
    Column(
        Modifier.width(width).fillMaxHeight().pressScale(enabled = enabled, scaleTo = 0.92f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LIcon(icon, null, tint = tint, size = 22.dp)
        Box(Modifier.height(6.dp))
        Text(label, style = RCType.NavLabel, color = if (danger) RC.Danger else if (active) RC.TextPrimary else RC.TextSecondary, maxLines = 1, softWrap = false)
    }
}

// ------------------------------------------------------------------ playback

/** Playhead clock; recomposes only when the tenth of a second changes. */
@Composable
private fun PlayClock(positionMs: () -> Long) {
    val tenth by remember { derivedStateOf { positionMs() / 100 } }
    Text(Format.clock(tenth * 100), style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary, maxLines = 1)
}

/** A line for the whole reel with a knob at the playhead: tap or drag anywhere on it. */
@Composable
private fun ScrubTrack(durationMs: Long, positionMs: () -> Long, onScrub: (Long) -> Unit, modifier: Modifier) {
    val total by rememberUpdatedState(durationMs.coerceAtLeast(1))
    val scrub by rememberUpdatedState(onScrub)
    val track = RC.SwitchOff
    val fill = RC.Accent
    Canvas(
        modifier.height(40.dp).semantics { contentDescription = "Time bar" }.pointerInput(Unit) {
            val pad = 8.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                fun go(x: Float) = scrub((((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f) * total).toLong())
                down.consume()
                go(down.position.x)
                drag(down.id) { it.consume(); go(it.position.x) }
            }
        },
    ) {
        val pad = 8.dp.toPx()
        val h = 4.dp.toPx()
        val y = size.height / 2
        val x = pad + (size.width - 2 * pad) * (positionMs().toFloat() / total).coerceIn(0f, 1f)
        val r = CornerRadius(h / 2)
        drawRoundRect(track, Offset(pad, y - h / 2), Size(size.width - 2 * pad, h), r)
        drawRoundRect(fill, Offset(pad, y - h / 2), Size(x - pad, h), r)
        drawCircle(Color.Black.copy(alpha = 0.14f), 8.5.dp.toPx(), Offset(x, y + 0.5.dp.toPx()))
        drawCircle(Color.White, 7.5.dp.toPx(), Offset(x, y))
    }
}

internal enum class TransportLook {
    /** Over the timeline, which shows where the playhead is. */
    TIMELINE,
    /** With a tool open: the time bar takes the place of the timeline. */
    TOOL,
    /** The video fills the screen. */
    FULL,
}

@Composable
internal fun Transport(
    look: TransportLook, state: EditorState, playing: Boolean, positionMs: () -> Long, onPlay: () -> Unit, onScrub: (Long) -> Unit,
    onUndo: () -> Unit, onRedo: () -> Unit, onFull: () -> Unit, modifier: Modifier = Modifier,
) {
    val total = state.timeMap.editedDurationMs
    val faded = RC.TextTertiary.copy(alpha = 0.4f)
    val play = @Composable {
        Box(
            Modifier.size(38.dp).pressScale(scaleTo = 0.9f, onClick = onPlay).clip(CircleShape).background(RC.TextPrimary),
            contentAlignment = Alignment.Center,
        ) { LIcon(if (playing) Lucide.Pause else Lucide.Play, if (playing) "Pause" else "Play", tint = RC.OnInk, size = 18.dp, strokeWidth = 2.4f) }
    }
    val history = @Composable {
        HeaderIconButton(Lucide.Undo2, "Undo", onUndo, tint = if (state.canUndo) RC.TextPrimary else faded)
        HeaderIconButton(Lucide.Redo2, "Redo", onRedo, tint = if (state.canRedo) RC.TextPrimary else faded)
    }
    Row(
        modifier.padding(horizontal = 14.dp).widthIn(max = if (look == TransportLook.TIMELINE) 380.dp else 560.dp).fillMaxWidth().height(48.dp).glass(RCShapes.Pill)
            .padding(start = if (look == TransportLook.TIMELINE) 16.dp else 5.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (look) {
            TransportLook.TIMELINE -> {
                Row(Modifier.weight(1f)) {
                    PlayClock(positionMs)
                    Text(" / " + Format.clock(total), style = RCType.Meta, color = RC.TextSecondary, maxLines = 1)
                }
                play()
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    history()
                    HeaderIconButton(Lucide.Maximize, "Full screen", onFull)
                }
            }
            TransportLook.TOOL -> {
                play()
                ScrubTrack(total, positionMs, onScrub, Modifier.weight(1f).padding(horizontal = 2.dp))
                PlayClock(positionMs)
                history()
            }
            TransportLook.FULL -> {
                play()
                ScrubTrack(total, positionMs, onScrub, Modifier.weight(1f).padding(horizontal = 2.dp))
                PlayClock(positionMs)
                Text(" / " + Format.clock(total), style = RCType.Meta, color = RC.TextSecondary, maxLines = 1)
                HeaderIconButton(Lucide.Minimize, "Leave full screen", onFull)
            }
        }
    }
}
