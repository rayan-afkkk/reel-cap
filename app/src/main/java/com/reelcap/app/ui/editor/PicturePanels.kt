package com.reelcap.app.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.Backdrop
import com.reelcap.app.data.BackdropKind
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Picture
import com.reelcap.app.data.Pictures
import com.reelcap.app.render.BackdropLight
import com.reelcap.app.render.Backdrops
import com.reelcap.app.ui.components.LabeledSlider
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TitleAction
import com.reelcap.app.ui.components.ToolSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import java.util.Locale

/** One of the person's pictures, small. A cut-out logo stands on grey, so a white one can be seen too. */
@Composable
internal fun PictureThumb(vm: EditorViewModel, pic: Picture, side: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(side).clip(RCShapes.SmallCard).background(if (pic.seeThrough) Color(0xFF8A8F98) else RC.SurfaceRaised), contentAlignment = Alignment.Center) {
        coil.compose.AsyncImage(
            vm.pictureFile(pic.file), null, contentScale = if (pic.seeThrough) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize().padding(if (pic.seeThrough) side / 8 else 0.dp),
        )
    }
}

private val Places = listOf("top-left" to "Top left", "top" to "Top", "top-right" to "Top right", "middle" to "Middle", "bottom-left" to "Bottom left", "bottom-right" to "Bottom right")

/** The person's own photos and logos on the video. With one picked, everything about it. */
@Composable
internal fun PicturesPanel(state: EditorState, vm: EditorViewModel, onPick: () -> Unit, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val g = state.selectedGraphic?.takeIf { it.isPicture }
    val adding by vm.addingPicture.collectAsStateWithLifecycle()
    ToolSheet("Pictures", onDismiss, action = { if (g != null) TitleAction("New", Lucide.Plus) { vm.selectGraphic(null) } }) {
        if (g != null) {
            PictureControls(project, g, vm)
            return@ToolSheet
        }
        PanelHint("Put your logo or a photo on the video. Drag it there to move it, pinch to resize.")
        VSpacer(14.dp)
        PrimaryButton(if (adding) "Adding…" else "Choose a picture", onPick, Modifier.padding(horizontal = PanelSide), enabled = !adding, icon = Lucide.Image)
        if (project.pictures.isNotEmpty()) {
            VSpacer(18.dp)
            PanelLabel("Your pictures", Modifier.padding(horizontal = PanelSide))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PanelSide), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                project.pictures.asReversed().forEach { pic ->
                    PictureThumb(vm, pic, 72.dp, Modifier.pressScale(scaleTo = 0.94f) { vm.placePicture(pic) }.semantics { contentDescription = "Add this picture" })
                }
            }
        }
        val used = project.graphics.filter { it.isPicture }
        if (used.isNotEmpty()) {
            VSpacer(18.dp)
            PanelLabel("In this video", Modifier.padding(horizontal = PanelSide))
            used.forEach { u ->
                Row(
                    Modifier.fillMaxWidth().pressScale(scaleTo = 0.99f) { vm.selectGraphic(u.id) }.padding(horizontal = PanelSide, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    project.pictures.firstOrNull { it.file == u.file }?.let { PictureThumb(vm, it, 40.dp) }
                    Text(
                        if (u.always) "Whole video" else if (state.timeMap.shows(u.atMs)) Format.clock(state.timeMap.toEdited(u.atMs)) else "In a cut part",
                        style = RCType.BodyRow.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    )
                    LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 18.dp)
                }
            }
        }
        VSpacer(10.dp)
    }
}

@Composable
private fun PictureControls(project: com.reelcap.app.data.Project, g: Graphic, vm: EditorViewModel) {
    PanelLabel("Look", Modifier.padding(horizontal = PanelSide))
    ChoiceRow(GraphicType.IMAGE.designs, GraphicType.IMAGE.designs[g.design.coerceIn(0, 3)], { it }, side = PanelSide) { vm.setPictureLook(g.id, GraphicType.IMAGE.designs.indexOf(it)) }
    VSpacer(14.dp)
    if (!g.fillsFrame) {
        PanelLabel("Place", Modifier.padding(horizontal = PanelSide))
        val aspect = com.reelcap.app.caption.CaptionTimeline.aspect(project)
        val (w, h) = Pictures.size(g.value, g.design, aspect)
        fun spot(place: String) = Pictures.spot(place, w * g.scale, h * g.scale, aspect)!!
        val now = Places.firstOrNull { (p, _) -> spot(p).let { (x, y) -> kotlin.math.abs(x - g.x) < 0.01f && kotlin.math.abs(y - g.y) < 0.01f } }
        ChoiceRow(Places, now, { it?.second.orEmpty() }, side = PanelSide) { p -> if (p != null) spot(p.first).let { (x, y) -> vm.updateGraphic(g.id) { it.copy(x = x, y = y) } } }
        VSpacer(14.dp)
    }
    ListRow(
        Lucide.Clock, "Whole video", subtitle = "Stays on from the first second to the last",
        trailing = RowTrailing.Toggle(g.always) { vm.setPictureAlways(g.id, it) }, divider = false,
    )
    Column(Modifier.padding(horizontal = PanelSide)) {
        if (!g.fillsFrame) LabeledSlider("Size", "${(g.scale * 100).toInt()}%", g.scale, 0.2f..3f, { v -> vm.transformGraphicLive(g.id) { it.copy(scale = v) } }, vm::commitLive)
        if (!g.always) {
            var dur by remember(g.id, g.durationMs) { mutableFloatStateOf(g.durationMs.toFloat()) }
            LabeledSlider(
                "Stays for", String.format(Locale.US, "%.1f s", dur / 1000f), dur, 600f..maxOf(15_000f, g.durationMs.toFloat()), { dur = it },
                { vm.updateGraphic(g.id) { it.copy(durationMs = dur.toLong()) } },
            )
        }
        VSpacer(8.dp)
    }
    ActionPills(
        Triple("Duplicate", Lucide.Copy) { vm.duplicateGraphic(g.id) },
        Triple("Move here", Lucide.LocateFixed) { vm.moveGraphicToPlayhead(g.id) },
        Triple("Delete", Lucide.Trash2) { vm.removeGraphic(g.id) },
        side = PanelSide,
    )
    VSpacer(8.dp)
}

// ------------------------------------------------------------------ background

/** What is behind the person: the room, a colour, or a picture, in all of the video or a part of it. Edio cuts them out by itself. */
@Composable
internal fun BackgroundPanel(state: EditorState, vm: EditorViewModel, onPick: () -> Unit, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val map = state.timeMap
    val adding by vm.addingPicture.collectAsStateWithLifecycle()
    val poster = remember(vm) { vm.thumb().takeIf { it.exists() } }
    val first = map.leadMs
    val last = map.videoEndMs
    // With a part under the playhead the tool opens on that one.
    val opened = remember { map.toSource(vm.editedPosition()).let { t -> project.backdropParts.lastOrNull { t >= it.startMs && t < it.endMs } } }
    var whole by remember { mutableStateOf(project.backdropParts.isEmpty()) }
    var span by remember {
        val here = vm.editedPosition().coerceIn(first, last)
        val from = here.coerceAtMost(maxOf(first, last - 4000))
        mutableStateOf(opened?.let { map.rangeOf(it.startMs, it.endMs) }?.let { it.first..it.second } ?: from..minOf(last, from + 4000))
    }
    DisposableEffect(whole, span) {
        vm.backdropFor = if (whole) null else span
        onDispose { vm.backdropFor = null }
    }
    val middle = map.toSource((span.first + span.last) / 2)
    val mine = if (whole) null else project.backdropParts.lastOrNull { middle >= it.startMs && middle < it.endMs }
    val b = if (whole || mine == null) project.backdrop else mine.backdrop
    val pick = { back: Backdrop? -> vm.setBackdrop(back, if (whole) null else span) }
    ToolSheet("Background", onDismiss) {
        PanelHint("Edio cuts you out by itself and puts something else behind you. For videos where a person talks to the camera.")
        VSpacer(14.dp)
        PillSegmented(listOf(true, false), whole, { whole = it }, Modifier.padding(horizontal = PanelSide), label = { if (it) "Whole video" else "Just a part" }, height = 42.dp)
        VSpacer(14.dp)
        if (!whole) {
            PartEnds(span, first, last, { vm.seekEdited(it) }) { next ->
                if (mine != null) vm.moveBackdropPart(mine, next)
                span = next
            }
            VSpacer(12.dp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PanelSide), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BackTile("Original", b == null, onClick = { pick(null) }) {
                if (poster != null) coil.compose.AsyncImage(poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) else TileIcon(Lucide.Video)
            }
            BackTile("Removed", b?.kind == BackdropKind.STUDIO, onClick = { pick(Backdrop(BackdropKind.STUDIO)) }) { Glow(Backdrop(BackdropKind.STUDIO)) }
            BackTile("Blurred", b?.kind == BackdropKind.BLUR, onClick = { pick(Backdrop(BackdropKind.BLUR)) }) { TileIcon(Lucide.Aperture) }
            // The ones already in the project, then a new one.
            project.pictures.filterNot { it.seeThrough }.asReversed().take(6).forEach { pic ->
                val own = Backdrop(BackdropKind.PICTURE, file = pic.file)
                BackTile("Picture", b == own, onClick = { pick(own) }) {
                    coil.compose.AsyncImage(vm.pictureFile(pic.file), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            BackTile(if (adding) "Adding…" else "Your picture", false, onClick = { if (!adding) onPick() }) { TileIcon(Lucide.Plus) }
        }
        VSpacer(16.dp)
        PanelLabel("Colour", Modifier.padding(horizontal = PanelSide))
        SwatchRow(PanelColors, b?.takeIf { it.kind == BackdropKind.COLOR }?.color, side = PanelSide) { c -> if (c != null) pick(Backdrop(BackdropKind.COLOR, c)) }
        VSpacer(16.dp)
        if (!whole && project.backdropParts.isNotEmpty()) {
            PanelLabel("Parts", Modifier.padding(horizontal = PanelSide))
            project.backdropParts.forEach { part ->
                val at = map.rangeOf(part.startMs, part.endMs)
                PartRow(
                    backName(part.backdrop), if (at == null) "In a cut part" else "${Format.clock(at.first)} to ${Format.clock(at.second)}", part == mine,
                    onClick = { if (at != null) { span = at.first..at.second; vm.seekEdited(at.first) } }, onRemove = { vm.removeBackdropPart(part) },
                )
            }
            VSpacer(14.dp)
        }
        val now by vm.backdropNow.collectAsStateWithLifecycle()
        now?.let { BackdropLine(it, vm::retryBackdrop, Modifier.padding(horizontal = PanelSide)) }
            ?: PanelHint("It's made on your phone, so a long video can take a few minutes. A short part is much faster, and you can keep editing meanwhile.")
        VSpacer(12.dp)
    }
}

private fun backName(b: Backdrop?): String = when (b?.kind) {
    null -> "Original"
    BackdropKind.STUDIO -> "Removed"
    BackdropKind.BLUR -> "Blurred"
    BackdropKind.PICTURE -> "Picture"
    BackdropKind.COLOR -> "Colour"
}

/** Where a part begins and ends. The video follows the finger, and [onDone] gets the new part when it lets go. */
@Composable
private fun PartEnds(span: LongRange, first: Long, last: Long, onSeek: (Long) -> Unit, onDone: (LongRange) -> Unit) {
    var from by remember(span) { mutableFloatStateOf(span.first.toFloat()) }
    var to by remember(span) { mutableFloatStateOf(span.last.toFloat()) }
    val least = 500f
    val end = maxOf(last.toFloat(), first + least)
    fun time(ms: Float) = String.format(Locale.US, "%d:%04.1f", (ms / 60_000).toInt(), ms % 60_000 / 1000)
    Column(Modifier.padding(horizontal = PanelSide)) {
        LabeledSlider("From", time(from), from, first.toFloat()..(end - least), { from = it; if (to < it + least) to = it + least; onSeek(it.toLong()) }, { onDone(from.toLong()..to.toLong()) })
        LabeledSlider("To", time(to), to, (first + least)..end, { to = it; if (from > it - least) from = it - least; onSeek((it - 40).toLong()) }, { onDone(from.toLong()..to.toLong()) }, from = from)
    }
}

@Composable
private fun PartRow(name: String, time: String, on: Boolean, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressScale(scaleTo = 0.99f, onClick = onClick).padding(horizontal = PanelSide, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = RCType.BodyRow, color = if (on) RC.AccentSoft else RC.TextPrimary, maxLines = 1)
            Text(time, style = RCType.Meta, maxLines = 1)
        }
        com.reelcap.app.ui.components.HeaderIconButton(Lucide.Trash2, "Remove this part", onRemove, tint = RC.Danger)
    }
}

@Composable
private fun BackTile(name: String, on: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.pressScale(scaleTo = 0.95f, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(70.dp, 96.dp).clip(RCShapes.SmallCard).background(RC.SurfaceRaised)
                .border(if (on) 2.5.dp else 1.dp, if (on) RC.Accent else RC.Border, RCShapes.SmallCard),
            contentAlignment = Alignment.Center,
        ) { content() }
        VSpacer(6.dp)
        Text(name, style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), color = if (on) RC.AccentSoft else RC.TextSecondary, maxLines = 1)
    }
}

@Composable
private fun TileIcon(icon: LucideIcon) = LIcon(icon, null, tint = RC.TextSecondary, size = 22.dp)

/** A background the way the video gets it: lighter behind the person, darker at the edges. */
@Composable
private fun Glow(b: Backdrop) {
    val (inner, outer) = remember(b) { BackdropLight.of(b) }
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(inner[0], inner[1], inner[2]), Color(outer[0], outer[1], outer[2])))))
}

private fun words(now: Backdrops.Now): String = now.error ?: when {
    now.setup -> "One-time setup to cut you out"
    now.cutting -> "Cutting you out for the scene"
    else -> "Changing the background"
}

/** How far the new background is, or what went wrong and a way to try again. */
@Composable
internal fun BackdropLine(now: Backdrops.Now, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RCShapes.SmallCard
    Column(modifier.fillMaxWidth().clip(shape).background(RC.Surface).border(1.dp, RC.Border, shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(words(now), style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = if (now.error != null) RC.Danger else RC.TextPrimary, modifier = Modifier.weight(1f))
            if (now.error == null) Text("${(now.progress * 100).toInt()}%", style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.TextSecondary)
            else Text("Try again", style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = onRetry).padding(start = 12.dp, top = 6.dp, bottom = 6.dp))
        }
        if (now.error == null) {
            VSpacer(9.dp)
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RCShapes.Pill).background(RC.Border)) {
                Box(Modifier.fillMaxWidth(now.progress.coerceIn(0.02f, 1f)).height(4.dp).clip(RCShapes.Pill).background(RC.Accent))
            }
        }
    }
}

/** The same over the preview, small enough to edit under. */
@Composable
internal fun BackdropPill(now: Backdrops.Now?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    // Keeps its words while it fades out.
    var last by remember { mutableStateOf<Backdrops.Now?>(null) }
    if (now != null) last = now
    AnimatedVisibility(now != null, modifier, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
        val shown = last ?: return@AnimatedVisibility
        Row(
            Modifier.padding(horizontal = 24.dp).widthIn(max = 380.dp).pressScale(enabled = shown.error != null, onClick = onRetry)
                .shadow(12.dp, RCShapes.Pill).clip(RCShapes.Pill).background(RC.TextPrimary).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (shown.error == null) androidx.compose.material3.CircularProgressIndicator(
                progress = { shown.progress.coerceIn(0.03f, 1f) }, modifier = Modifier.size(16.dp), color = RC.OnInk, trackColor = RC.OnInk.copy(alpha = 0.25f), strokeWidth = 2.dp,
            )
            Text(
                words(shown) + if (shown.error == null) "  ${(shown.progress * 100).toInt()}%" else "", style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = RC.OnInk,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (shown.error != null) Text("Try again", style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = RC.OnInk)
        }
    }
}
