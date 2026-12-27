package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.CaptionFont
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.NOTICE_DESIGN
import com.reelcap.app.data.STICKER_DESIGN
import com.reelcap.app.ui.components.LabeledSlider
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TitleAction
import com.reelcap.app.ui.components.ToolSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.keyboardOpen
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import java.util.Locale

/** The looks plain text can have; notifications and stickers share the type but not the tool. */
private val TextLooks: List<Pair<Int, String>> =
    GraphicType.TEXT.designs.mapIndexed { i, n -> i to n }.filter { it.first != NOTICE_DESIGN && it.first != STICKER_DESIGN }

private const val BOX_LOOK = 1

/** Looks that show a small line over the words. */
private val WithSmallLine = setOf(3, 4, 5)

/** Longest text, the same as [EditorViewModel.typeText] keeps. */
private const val MAX_TEXT = 160

/**
 * Words on the video: they show up on it letter by letter while they're typed, and everything about them is
 * changed right under the field.
 */
@Composable
fun TextPanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val g = state.selectedGraphic?.takeIf { it.isText }
    val texts = project.graphics.filter { it.isText }
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val typing = keyboardOpen()
    var words by remember { mutableStateOf(TextFieldValue(g?.label ?: "")) }
    // The field follows another text being picked, or an undo. The newest words are asked for, as what is drawn here
    // can be a letter behind a fast typer.
    LaunchedEffect(g?.id, g?.label) {
        val now = vm.state.value.selectedGraphic?.takeIf { it.isText }?.label ?: ""
        if (now != words.text) words = TextFieldValue(now, TextRange(now.length))
    }
    // Kept when another text is picked or the tool is closed.
    DisposableEffect(g?.id) { val id = g?.id; onDispose { if (id != null) vm.commitText(id) } }
    LaunchedEffect(Unit) { if (g == null && texts.isEmpty()) runCatching { field.requestFocus() } }

    ToolSheet("Text", { focus.clearFocus(); onDismiss() }, action = {
        if (g != null) TitleAction("New", Lucide.Plus) { vm.selectGraphic(null); runCatching { field.requestFocus() } }
    }) {
        Box(Modifier.padding(horizontal = PanelSide).fillMaxWidth().clip(RCShapes.SmallCard).background(RC.SurfaceRaised).padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (words.text.isEmpty()) Text("Type your words", style = RCType.BodyRow, color = RC.TextTertiary)
            BasicTextField(
                value = words,
                onValueChange = { v ->
                    val kept = if (v.text.length <= MAX_TEXT) v else words
                    val changed = kept.text != words.text
                    words = kept
                    if (changed) vm.typeText(kept.text)
                },
                textStyle = RCType.BodyRow, cursorBrush = SolidColor(RC.Accent), maxLines = 4,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
        }
        VSpacer(12.dp)
        if (g != null) TextLook(g, vm, short = typing)
        else if (texts.isEmpty()) PanelHint("It shows on the video at the playhead. Drag it there to move it, pinch to resize.")
        else if (!typing) {
            PanelLabel("In this video", Modifier.padding(horizontal = PanelSide))
            texts.forEach { t -> TextRow(t, state, vm) }
        }
    }
}

@Composable
private fun TextRow(t: Graphic, state: EditorState, vm: EditorViewModel) {
    Row(
        Modifier.fillMaxWidth().pressScale(scaleTo = 0.99f) { vm.selectGraphic(t.id) }.padding(horizontal = PanelSide, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RCShapes.Tile).background(RC.SurfaceRaised), contentAlignment = Alignment.Center) { LIcon(if (t.isSticker) Lucide.Smile else Lucide.Type, null, size = 16.dp) }
        Text(t.label.replace('\n', ' ').ifBlank { "Text" }, style = RCType.BodyRow.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        Text(if (state.timeMap.shows(t.atMs)) Format.clock(state.timeMap.toEdited(t.atMs)) else "In a cut part", style = RCType.Meta)
    }
}

/** How a text looks. While the keyboard is up only its style and colour show, as there's no room for more. */
@Composable
private fun TextLook(g: Graphic, vm: EditorViewModel, short: Boolean) {
    val edit = { f: (Graphic) -> Graphic -> vm.updateGraphic(g.id, f) }
    val look = if (g.design in TextLooks.indices || TextLooks.any { it.first == g.design }) g.design else 0
    ChoiceRow(TextLooks, TextLooks.firstOrNull { it.first == look } ?: TextLooks.first(), { it.second }, side = PanelSide) { l -> edit { it.copy(design = l.first) } }
    VSpacer(12.dp)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PanelSide),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChoicePill("Auto font", g.font == null) { edit { it.copy(font = null) } }
        CaptionFont.entries.forEach { f ->
            val on = g.font == f
            val face = remember(f) { FontFamily(vm.fonts.typeface(f)) }
            Box(
                Modifier.pressScale(scaleTo = 0.94f) { edit { it.copy(font = f) } }.clip(RCShapes.Pill).background(if (on) RC.Accent else RC.SurfaceRaised).padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(f.label, style = RCType.NavLabel.copy(fontFamily = face, fontSize = 15.sp, lineHeight = 18.sp), color = if (on) Color.White else RC.TextPrimary, maxLines = 1) }
        }
    }
    VSpacer(12.dp)
    PanelLabel("Colour", Modifier.padding(horizontal = PanelSide))
    SwatchRow(PanelColors, g.ink, "Auto", side = PanelSide) { c -> edit { it.copy(ink = c) } }
    if (short) { VSpacer(6.dp); return }
    if (look == BOX_LOOK || look == 4) {
        VSpacer(14.dp)
        PanelLabel("Background", Modifier.padding(horizontal = PanelSide))
        SwatchRow(PanelColors, g.tint, "Auto", side = PanelSide) { c -> edit { it.copy(tint = c) } }
    }
    VSpacer(14.dp)
    Column(Modifier.padding(horizontal = PanelSide)) {
        if (look in WithSmallLine) {
            GraphicField("Small line above", g.prefix, Modifier.fillMaxWidth(), maxLen = 40) { v -> edit { it.copy(prefix = v.trim()) } }
            VSpacer(12.dp)
        }
        SizeAndLength(g, vm)
        VSpacer(8.dp)
    }
    GraphicActions(g, vm)
}

/** The two sliders every text and sticker has. */
@Composable
private fun SizeAndLength(g: Graphic, vm: EditorViewModel) {
    LabeledSlider("Size", "${(g.scale * 100).toInt()}%", g.scale, 0.3f..3f, { v -> vm.transformGraphicLive(g.id) { it.copy(scale = v) } }, vm::commitLive)
    var dur by remember(g.id, g.durationMs) { mutableFloatStateOf(g.durationMs.toFloat()) }
    LabeledSlider(
        "Stays for", String.format(Locale.US, "%.1f s", dur / 1000f), dur, 600f..maxOf(10_000f, g.durationMs.toFloat()), { dur = it },
        { vm.updateGraphic(g.id) { it.copy(durationMs = dur.toLong()) } },
    )
}

@Composable
private fun GraphicActions(g: Graphic, vm: EditorViewModel) = ActionPills(
    Triple("Play", Lucide.Play) { vm.playGraphic(g) },
    Triple("Duplicate", Lucide.Copy) { vm.duplicateGraphic(g.id) },
    Triple("Move here", Lucide.LocateFixed) { vm.moveGraphicToPlayhead(g.id) },
    Triple("Delete", Lucide.Trash2) { vm.removeGraphic(g.id) },
    side = PanelSide,
)

// ------------------------------------------------------------------ Stickers

/** Things and signs only: no faces, people, hands or animals. */
private val StickerSets: List<Pair<String, List<String>>> = listOf(
    // 24 each: full rows, with 6 or with 8 in a row.
    "Popular" to listOf("🔥", "⭐", "✨", "💯", "⚡", "💥", "✅", "❌", "❗", "❓", "💡", "🚀", "🎯", "🏆", "🔔", "📌", "❤️", "💬", "💎", "👑", "🚨", "🥇", "📣", "🆕"),
    "Point at it" to listOf("⬇️", "⬆️", "➡️", "⬅️", "↘️", "↙️", "↗️", "↖️", "⤵️", "🔄", "➕", "➖", "✔️", "✖️", "⭕", "🚫", "⚠️", "🔴", "🟡", "🟢", "🔵", "‼️", "🔝", "🆓"),
    "Money and work" to listOf("💰", "💵", "💸", "💳", "📈", "📉", "📊", "💼", "💻", "📱", "📷", "🎥", "🎬", "📝", "📚", "📅", "⏰", "⏳", "✉️", "📦", "🔒", "🔑", "🔍", "🛒"),
    "Life" to listOf("🏠", "🚗", "✈️", "🌍", "☕", "🍔", "🍕", "🍎", "🥗", "⚽", "🏀", "🎮", "🎁", "🎉", "🎈", "🛏️", "👟", "⌚", "🚲", "🥤", "🍰", "🛍️", "🧳", "🕶️"),
    "Outdoors" to listOf("☀️", "🌙", "⛅", "🌧️", "⛈️", "❄️", "🌊", "🌱", "🌴", "🌲", "🌵", "🌹", "🌻", "🍂", "🍀", "🌈", "⛰️", "🌋", "🏖️", "🏕️", "🏙️", "🌅", "🌕", "🪐"),
)

/** Emoji to put on the video. With one picked, tapping another swaps it. */
@Composable
fun StickersPanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val g = state.selectedGraphic?.takeIf { it.isSticker }
    // An older phone may not know the newest ones: those are left out instead of showing an empty box.
    val sets = remember {
        val paint = android.graphics.Paint()
        StickerSets.map { (name, all) -> name to all.filter { paint.hasGlyph(it) } }.filter { it.second.isNotEmpty() }
    }
    ToolSheet("Stickers", onDismiss, scroll = false, action = {
        if (g != null) TitleAction("New", Lucide.Plus) { vm.selectGraphic(null) }
    }) {
        val inRow = if (LocalConfiguration.current.screenWidthDp >= 400) 8 else 6
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 460.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
            if (g != null) item(key = "picked") {
                Column {
                    Column(Modifier.padding(horizontal = PanelSide)) { SizeAndLength(g, vm); VSpacer(6.dp) }
                    GraphicActions(g, vm)
                    VSpacer(14.dp)
                    PanelHint("Tap another one to swap it.")
                    VSpacer(6.dp)
                }
            }
            sets.forEach { (name, all) ->
                item(key = name) { PanelLabel(name, Modifier.padding(start = PanelSide, top = 8.dp)) }
                items(all.chunked(inRow), key = { name + it.first() }) { row ->
                    // The first emoji lines up with the title, not its larger touch area.
                    Row(Modifier.fillMaxWidth().padding(horizontal = PanelSide - 8.dp)) {
                        row.forEach { e ->
                            val on = g?.label == e
                            Box(
                                Modifier.weight(1f).height(50.dp).pressScale(scaleTo = 0.85f) { vm.placeSticker(e) }.clip(RCShapes.Tile)
                                    .then(if (on) Modifier.background(RC.AccentTint).border(1.5.dp, RC.Accent, RCShapes.Tile) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) { androidx.compose.material3.Text(e, fontSize = 28.sp, fontWeight = FontWeight.Normal) }
                        }
                        repeat(inRow - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
