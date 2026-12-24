package com.reelcap.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.caption.GraphicDetector
import com.reelcap.app.caption.SceneFrame
import com.reelcap.app.caption.Scenes
import com.reelcap.app.data.CardColors
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Project
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.Segment
import com.reelcap.app.data.TimeMap
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCSlider
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.bottomLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

/** A scene of [kind] with words to start from. */
fun newScene(kind: Int, id: String, atMs: Long, auto: Boolean = false): Graphic {
    val g = Graphic(id, GraphicType.SCENE, atMs, 2800, design = kind, auto = auto)
    return when (kind) {
        SceneKind.NUMBER -> g.copy(value = 50_000.0, prefix = "$", label = "in ninety days")
        SceneKind.CHART -> g.copy(value = 48_000.0, fromValue = 6_000.0, prefix = "$", label = "Revenue", durationMs = 3000)
        SceneKind.LIST -> g.copy(prefix = "My daily routine", label = "Wake up early\nPlan the day\nTrain hard", durationMs = 3600)
        SceneKind.VERSUS -> g.copy(value = 90_000.0, fromValue = 12_000.0, prefix = "$", label = "Last year | This year", durationMs = 3000)
        SceneKind.QUOTE -> g.copy(label = "Discipline beats talent every single day", durationMs = 3400)
        SceneKind.ICON -> g.copy(label = "Coffee", suffix = "coffee", durationMs = 2600)
        SceneKind.WITH_YOU -> g.copy(prefix = "The one thing nobody tells you", durationMs = 3200)
        else -> g.copy(label = "This changed everything for me")
    }
}

fun Graphic.sceneSummary(): String = when (Scenes.kind(this)) {
    SceneKind.NUMBER -> listOf(GraphicDetector.format(value, prefix, suffix).trim(), label).filter { it.isNotBlank() }.joinToString(" ")
    SceneKind.CHART -> (fromValue?.let { GraphicDetector.format(it, prefix, suffix) + " → " } ?: "") + GraphicDetector.format(value, prefix, suffix)
    SceneKind.VERSUS -> label.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" vs ").ifBlank { "Two sides" }
    SceneKind.LIST -> prefix.ifBlank { Scenes.items(label, 5).joinToString(", ").ifEmpty { "List" } }
    SceneKind.WITH_YOU -> prefix.ifBlank { Scenes.items(label, 3).firstOrNull() ?: "Title" }
    else -> label.replace('\n', ' ').ifBlank { "Text" }
}

@Composable
fun ScenesPanel(project: Project, state: EditorState, vm: EditorViewModel, onDraw: (String) -> Unit, onDismiss: () -> Unit) {
    val hasAi by vm.hasAi.collectAsStateWithLifecycle()
    val scenesLeft by vm.scenesLeft.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshAiUsage() }
    val scenes = project.graphics.filter { it.isScene }
    // One picked: the sheet is all about that scene, so its words are in reach without scrolling.
    scenes.firstOrNull { it.id == state.selectedGraphicId }?.let { g ->
        RCBottomSheet(onDismiss = onDismiss) {
            SheetTitle(if (g.art != null) g.label.ifBlank { "Drawn scene" } else GraphicType.SCENE.designs[Scenes.kind(g)] + " scene") {
                HeaderIconButton(Lucide.Trash2, "Remove scene", { vm.removeGraphic(g.id) }, tint = RC.Danger)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(start = 16.dp, bottom = 10.dp).pressScale { vm.selectGraphic(null) },
            ) {
                LIcon(Lucide.ChevronLeft, null, tint = RC.AccentSoft, size = 18.dp)
                Text("All scenes", style = RCType.Button, color = RC.AccentSoft)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
                androidx.compose.runtime.key(g.id) { SceneFields(g, vm) }
                VSpacer(16.dp)
            }
        }
        return
    }
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle("Full-screen scenes")
        // All of it scrolls, so the scenes in the video aren't squeezed in under the pickers.
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            item(key = "add") {
                Text(
                    "The whole screen turns into an animated scene for a moment while your voice keeps going.",
                    style = RCType.Meta, modifier = Modifier.padding(horizontal = 22.dp),
                )
                VSpacer(14.dp)
                ScenePicker(project, vm)
                VSpacer(6.dp)
                val live = com.reelcap.app.update.Live.current
                if (live.ai.on && live.flags.drawnScenes) {
                    ListRow(
                        Lucide.Sparkles, "Draw a new one", subtitle = when {
                            !hasAi -> "Describe any screen and ${live.ai.safeName} draws it for this moment"
                            scenesLeft == 0 -> "All ${live.ai.scenes} used this month. They come back on the 1st."
                            else -> "Describe any screen. $scenesLeft of ${live.ai.scenes} left this month."
                        },
                        trailing = RowTrailing.Chevron, onClick = { onDraw(vm.drawRequest()) },
                    )
                }
                if (com.reelcap.app.update.Live.current.flags.scenes) {
                    ListRow(
                        Lucide.WandSparkles, "Add them for me", subtitle = "At your strongest lines, topics, quotes and numbers",
                        trailing = RowTrailing.Toggle(project.autoScenes, vm::setAutoScenes),
                    )
                }
                if (scenes.isEmpty()) {
                    Text(
                        if (project.autoScenes) "No moment stood out enough in this video. Tap a scene above to add one at the playhead." else "Tap a scene above to add it at the playhead.",
                        style = RCType.Body, modifier = Modifier.padding(22.dp),
                    )
                }
            }
            items(scenes, key = { it.id }) { g -> SceneRow(g, state.timeMap, vm) }
        }
    }
}

/** Every scene playing small over the video's own picture; tap one to add it. */
@Composable
private fun ScenePicker(project: Project, vm: EditorViewModel) {
    val poster = remember(vm) { vm.thumb().takeIf { it.exists() } }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { now = it - start }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(GraphicType.SCENE.designs) { kind, name ->
            val sample = remember(kind) { newScene(kind, "sample$kind", LEAD_MS) }
            val timeline = remember(kind) {
                CaptionTimeline.build(emptyList(), emptyList(), TimeMap(listOf(Segment(0, LOOP_MS))), uppercase = false, romanize = false, graphics = listOf(sample.copy(durationMs = SHOW_MS)), frame = SceneFrame())
            }
            val renderer = remember { CaptionRenderer(vm.fonts) }
            val cam = remember { Camera() }
            // Each starts at its own point, so they don't all move at once.
            val time = { (now + kind * 640L) % LOOP_MS }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.pressScale(scaleTo = 0.96f) { vm.addSceneAtPlayhead(kind) }) {
                Box(Modifier.size(92.dp, 163.dp).clip(RCShapes.SmallCard).background(Color.Black).clipToBounds()) {
                    if (poster != null) coil.compose.AsyncImage(
                        poster, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            timeline.camera(time(), cam)
                            scaleX = cam.scale; scaleY = cam.scale
                            translationX = cam.dx * size.width; translationY = cam.dy * size.height
                            transformOrigin = TransformOrigin(Scenes.PIVOT_X, Scenes.PIVOT_Y)
                        },
                    )
                    Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas { c -> renderer.draw(c.nativeCanvas, size.width.toInt(), size.height.toInt(), time(), timeline, project.style, com.reelcap.app.data.Effects(graphicLook = project.effects.graphicLook)) }
                    }
                }
                VSpacer(6.dp)
                Text(name, style = RCType.NavLabel, color = RC.TextPrimary, maxLines = 1)
            }
        }
    }
}

private const val LEAD_MS = 250L
private const val SHOW_MS = 3400L
private const val LOOP_MS = 4000L

@Composable
private fun SceneRow(g: Graphic, timeMap: TimeMap, vm: EditorViewModel) {
    val cut = !timeMap.isKept(g.atMs, g.atMs + 1)
    val kind = Scenes.kind(g)
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).bottomLine(RC.Border).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pressScale(scaleTo = 0.99f) { vm.selectGraphic(g.id); vm.previewGraphic(g) }) {
            Box(
                Modifier.size(40.dp).clip(RCShapes.Tile).background(RC.SurfaceRaised),
                contentAlignment = Alignment.Center,
            ) { LIcon(sceneIcon(kind), null, tint = RC.TextPrimary, size = 18.dp) }
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(g.sceneSummary(), style = RCType.BodyRow, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(
                    (if (cut) "In a cut part · " else Format.clock(timeMap.toEdited(g.atMs)) + " · ") + (if (g.art != null) "Drawn for you" else GraphicType.SCENE.designs[kind]) + if (g.auto) " · Added for you" else "",
                    style = RCType.Meta, maxLines = 1,
                )
            }
            HeaderIconButton(Lucide.Trash2, "Remove scene", { vm.removeGraphic(g.id) }, tint = RC.Danger)
        }
    }
}

/** Everything about one scene: its words and amounts, its background and how long it lasts. */
@Composable
private fun SceneFields(g: Graphic, vm: EditorViewModel) {
    val kind = Scenes.kind(g)
    Column(Modifier.fillMaxWidth()) {
        val edit = { f: (Graphic) -> Graphic -> vm.updateGraphic(g.id, f) }
        when (kind) {
            SceneKind.NUMBER -> {
                Amounts(g, from = null, to = "Number", edit)
                GraphicField("Words under it", g.label, Modifier.fillMaxWidth(), maxLen = 40) { v -> edit { it.copy(label = v.trim()) } }
            }
            SceneKind.CHART -> {
                Amounts(g, from = "From", to = "To", edit)
                GraphicField("Title", g.label, Modifier.fillMaxWidth(), maxLen = 28) { v -> edit { it.copy(label = v.trim()) } }
            }
            SceneKind.VERSUS -> {
                val sides = g.label.split('|').map { it.trim() }
                val a = sides.getOrElse(0) { "" }
                val b = sides.getOrElse(1) { "" }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GraphicField("First", a, Modifier.weight(1f), maxLen = 24) { v -> edit { it.copy(label = "${v.replace("|", " ").trim()} | $b") } }
                    GraphicField("Second", b, Modifier.weight(1f), maxLen = 24) { v -> edit { it.copy(label = "$a | ${v.replace("|", " ").trim()}") } }
                }
                VSpacer(10.dp)
                Amounts(g, from = "First amount", to = "Second amount", edit, empty = true)
            }
            SceneKind.LIST, SceneKind.WITH_YOU -> {
                GraphicField("Title", g.prefix, Modifier.fillMaxWidth(), maxLen = 60) { v -> edit { it.copy(prefix = v.trim()) } }
                VSpacer(10.dp)
                GraphicField(if (kind == SceneKind.LIST) "Items (one per line, up to 5)" else "Points (one per line, up to 3)", g.label, Modifier.fillMaxWidth(), maxLen = 160, multiLine = true) { v -> edit { it.copy(label = v.trim()) } }
            }
            SceneKind.QUOTE -> {
                GraphicField("Quote", g.label, Modifier.fillMaxWidth(), maxLen = 160, multiLine = true) { v -> edit { it.copy(label = v.trim()) } }
                VSpacer(10.dp)
                GraphicField("Name", g.prefix, Modifier.fillMaxWidth(), maxLen = 30) { v -> edit { it.copy(prefix = v.trim()) } }
            }
            SceneKind.ICON -> {
                GraphicField("Name", g.label, Modifier.fillMaxWidth(), maxLen = 24) { v ->
                    val icon = com.reelcap.app.caption.TopicDetector.lookup(v)?.second
                    edit { it.copy(label = v.trim(), suffix = icon ?: it.suffix) }
                }
                VSpacer(10.dp)
                IconPicker(g.suffix) { key -> edit { it.copy(suffix = key) } }
            }
            SceneKind.DRAWN -> DrawnFields(g, edit)
            else -> GraphicField("Words", g.label, Modifier.fillMaxWidth(), maxLen = 90, multiLine = true) { v -> edit { it.copy(label = v.trim()) } }
        }
        // A drawing has its own colours.
        if (kind != SceneKind.DRAWN) {
            VSpacer(12.dp)
            Text("Background", style = RCType.Meta, color = RC.TextTertiary)
            VSpacer(6.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val auto = g.tint == null
                Box(
                    Modifier.pressScale { edit { it.copy(tint = null) } }.clip(RCShapes.Pill).background(if (auto) RC.Accent else RC.SurfaceRaised).padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("Auto", style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = if (auto) Color.White else RC.TextPrimary) }
                CardColors.SWATCHES.forEach { (_, argb) ->
                    val on = g.tint == argb
                    Box(
                        Modifier.size(32.dp).pressScale(scaleTo = 0.9f) { edit { it.copy(tint = argb) } }.clip(CircleShape)
                            .border(if (on) 2.dp else 1.dp, if (on) RC.Accent else RC.Border, CircleShape)
                            .padding(if (on) 4.dp else 0.dp).clip(CircleShape).background(Color(argb)),
                    )
                }
            }
        }
        VSpacer(12.dp)
        var dur by remember(g.durationMs) { mutableFloatStateOf(g.durationMs.toFloat()) }
        Row {
            Text("Length", style = RCType.Body, color = RC.TextPrimary, modifier = Modifier.weight(1f))
            Text("${"%.1f".format(java.util.Locale.US, dur / 1000f)} s", style = RCType.Body)
        }
        val range = Scenes.MIN_MS.toFloat()..Scenes.MAX_MS.toFloat()
        RCSlider(dur.coerceIn(range), { dur = it }, range, onFinished = { edit { it.copy(durationMs = dur.toLong()) } })
        VSpacer(6.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("Move to playhead", { vm.moveGraphicToPlayhead(g.id) }, Modifier.weight(1f), kind = ButtonKind.Surface)
            PrimaryButton("Preview", { vm.playGraphic(g) }, Modifier.weight(1f), kind = ButtonKind.Cream)
        }
    }
}

/** The words on a scene Spark drew; anything else about it is changed by asking. */
@Composable
private fun DrawnFields(g: Graphic, edit: ((Graphic) -> Graphic) -> Unit) {
    val art = g.art ?: return
    val words = remember(art) { com.reelcap.app.caption.SceneArt.texts(art) }
    words.take(8).forEachIndexed { i, w ->
        if (w.isBlank()) return@forEachIndexed
        GraphicField("Words", w, Modifier.fillMaxWidth(), maxLen = 40) { v ->
            if (v.isNotBlank()) edit { it.copy(art = it.art?.let { a -> com.reelcap.app.caption.SceneArt.withText(a, i, v.trim()) }) }
        }
        VSpacer(10.dp)
    }
    Text("To change the picture or its colours, ask for it in ${com.reelcap.app.update.Live.current.ai.safeName}.", style = RCType.Meta)
}

/** The amount fields of a scene: one or two numbers, with what goes before and after them. */
@Composable
private fun Amounts(g: Graphic, from: String?, to: String, edit: ((Graphic) -> Graphic) -> Unit, empty: Boolean = false) {
    // Two sides can also be just names: with no amounts at all the fields are empty.
    val none = empty && (g.fromValue == null || (g.fromValue == 0.0 && g.value == 0.0))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (from != null) GraphicField(from, g.fromValue?.takeUnless { none }?.let { GraphicDetector.format(it) } ?: "", Modifier.weight(1f), number = true) { v ->
            edit { it.copy(fromValue = parseNumber(v)) }
        }
        GraphicField(to, if (none) "" else GraphicDetector.format(g.value), Modifier.weight(1f), number = true) { v ->
            val n = parseNumber(v)
            if (n != null) edit { it.copy(value = n, fromValue = it.fromValue ?: if (empty) 0.0 else null) } else if (empty) edit { it.copy(value = 0.0, fromValue = null) }
        }
    }
    VSpacer(10.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GraphicField("Before it", g.prefix, Modifier.weight(1f), maxLen = 4) { v -> edit { it.copy(prefix = v) } }
        GraphicField("After it", g.suffix.trim(), Modifier.weight(1f), maxLen = 10) { v -> edit { it.copy(suffix = v.trim().let { s -> if (s.length > 2) " $s" else s }) } }
    }
    VSpacer(10.dp)
}

fun sceneIcon(kind: Int) = when (kind) {
    SceneKind.NUMBER -> Lucide.Hash
    SceneKind.CHART -> Lucide.TrendingUp
    SceneKind.LIST -> Lucide.ListOrdered
    SceneKind.VERSUS -> Lucide.Split
    SceneKind.QUOTE -> Lucide.MessageSquare
    SceneKind.WITH_YOU -> Lucide.ScanFace
    SceneKind.ICON -> Lucide.Lightbulb
    SceneKind.DRAWN -> Lucide.Sparkles
    else -> Lucide.Type
}
