package com.reelcap.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.TransitionMotion
import com.reelcap.app.data.ClipLook
import com.reelcap.app.data.FrameMode
import com.reelcap.app.data.Framing
import com.reelcap.app.data.RenderTransition
import com.reelcap.app.data.Segment
import com.reelcap.app.data.TransitionKind
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.LabeledSlider
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TitleAction
import com.reelcap.app.ui.components.ToolSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

// ------------------------------------------------------------------ Trim

/** The whole video as a strip of frames with a grip at each end; what is outside them is left out of the reel. */
@Composable
internal fun TrimStrip(frames: List<Pair<Long, ImageBitmap>>, durationMs: Long, range: LongRange, onChange: (LongRange) -> Unit, onDone: () -> Unit) {
    val now by rememberUpdatedState(range)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val accent = RC.Accent
    val veil = RC.Bg.copy(alpha = 0.72f)
    val empty = RC.SurfaceRaised
    val total = durationMs.coerceAtLeast(1)
    Canvas(
        Modifier.fillMaxWidth().height(58.dp).clip(RCShapes.Tile).semantics { contentDescription = "Trim: drag either end" }
            .pointerInput(total) {
                val grip = 16.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val room = size.width - grip * 2
                    fun x(ms: Long) = grip + room * ms / total
                    // The nearer grip follows the finger, from anywhere on the strip.
                    val start = abs(down.position.x - x(now.first)) <= abs(down.position.x - x(now.last))
                    val shift = down.position.x - x(if (start) now.first else now.last)
                    var moved = false
                    // Close to the grip it's picked up where it is; further away nothing jumps until the finger moves.
                    val hold = if (abs(shift) < 28.dp.toPx()) shift else 0f
                    down.consume()
                    drag(down.id) { c ->
                        c.consume()
                        moved = true
                        val ms = (((c.position.x - hold - grip) / room) * total).toLong()
                        val least = 500L.coerceAtMost(total)
                        change(if (start) ms.coerceIn(0L, (now.last - least).coerceAtLeast(0L))..now.last else now.first..ms.coerceIn((now.first + least).coerceAtMost(total), total))
                    }
                    if (moved) done()
                }
            },
    ) {
        val grip = 16.dp.toPx()
        val room = size.width - grip * 2
        drawRect(empty)
        val n = (room / (size.height * 0.62f)).roundToInt().coerceAtLeast(1)
        val fw = room / n
        if (frames.isNotEmpty()) for (i in 0 until n) {
            val t = total * i / n
            val img = frames.minByOrNull { abs(it.first - t) }?.second ?: continue
            drawCover(img, Offset(grip + fw * i, 0f), Size(fw + 1f, size.height))
        }
        val a = grip + room * now.first / total
        val b = grip + room * now.last / total
        drawRect(veil, size = Size(a, size.height))
        drawRect(veil, Offset(b, 0f), Size(size.width - b, size.height))
        val line = 3.dp.toPx()
        drawRect(accent, Offset(a, 0f), Size(b - a, line))
        drawRect(accent, Offset(a, size.height - line), Size(b - a, line))
        for ((x, left) in listOf(a to true, b to false)) {
            val l = if (left) x - grip else x
            drawRoundRect(accent, Offset(l, 0f), Size(grip, size.height), CornerRadius(5.dp.toPx()))
            // Square on the side that meets the frames.
            drawRect(accent, Offset(if (left) l + grip / 2 else l, 0f), Size(grip / 2, size.height))
            drawRoundRect(Color.White, Offset(l + grip / 2 - 1.dp.toPx(), size.height * 0.34f), Size(2.dp.toPx(), size.height * 0.32f), CornerRadius(1.dp.toPx()))
        }
    }
}

/** [img] filling a box, cut to its shape. */
private fun DrawScope.drawCover(img: ImageBitmap, at: Offset, box: Size) {
    val k = max(box.width / img.width, box.height / img.height)
    val sw = (box.width / k).roundToInt().coerceIn(1, img.width)
    val sh = (box.height / k).roundToInt().coerceIn(1, img.height)
    drawImage(
        img, IntOffset((img.width - sw) / 2, (img.height - sh) / 2), IntSize(sw, sh),
        IntOffset(at.x.roundToInt(), at.y.roundToInt()), IntSize(box.width.roundToInt().coerceAtLeast(1), box.height.roundToInt().coerceAtLeast(1)),
    )
}

// ------------------------------------------------------------------ Volume

/** How loud the voice in a clip is. It changes while the slider moves, so it can be heard. */
@Composable
fun VolumePanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    LaunchedEffect(Unit) { vm.focusClip() }
    val clip = state.selectedClip
    val clips = project.clips()
    val kept = clip?.let { project.lookAt((it.startMs + it.endMs) / 2)?.volume } ?: 1f
    var v by remember(clip, kept) { mutableFloatStateOf(kept) }
    ToolSheet("Volume", onDismiss, action = { if (kept != 1f) TitleAction("Reset", Lucide.RotateCcw) { vm.setClipVolume(clip, 1f) } }) {
        Column(Modifier.padding(horizontal = PanelSide)) {
            if (clips.size > 1 && clip != null) PanelLabel(clipName(clips.indexOfFirst { it.startMs == clip.startMs }, clips.size))
            LabeledSlider(
                "Voice", if (v < 0.005f) "Muted" else "${(v * 100).roundToInt()}%", v, 0f..ClipLook.MAX_VOLUME,
                { v = if (abs(it - 1f) < 0.04f) 1f else it; vm.hearVolume(v) }, { vm.setClipVolume(clip, v) }, icon = if (v < 0.005f) Lucide.VolumeX else Lucide.Volume2,
            )
            if (!project.audio.keepOriginal) { VSpacer(4.dp); Text("The sound of this video is off, so nothing plays.", style = RCType.Meta) }
            VSpacer(8.dp)
        }
        ActionPills(
            *listOfNotNull(
                Triple(if (v < 0.005f) "Unmute" else "Mute", if (v < 0.005f) Lucide.Volume2 else Lucide.VolumeX) { vm.setClipVolume(clip, if (v < 0.005f) 1f else 0f) },
                if (clips.size > 1) Triple("Use on every clip", Lucide.Copy) { vm.setClipVolume(null, v); vm.say("Every clip is now this loud.") } else null,
            ).toTypedArray(),
            side = PanelSide,
        )
        VSpacer(8.dp)
    }
}

internal fun clipName(index: Int, of: Int) = if (index < 0) "Clip" else "Clip ${index + 1} of $of"

// ------------------------------------------------------------------ Crop

/** Moves, zooms, turns and mirrors a clip inside the frame; the fingers do the same right on the video. */
@Composable
fun CropPanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    LaunchedEffect(Unit) { vm.focusClip() }
    val clip = state.selectedClip
    val clips = project.clips()
    val look = clip?.let { project.lookAt((it.startMs + it.endMs) / 2) } ?: ClipLook(0, 0)
    // A turn is a number of quarters and what is left over, which the slider sets.
    val quarters = (look.rotation / 90f).roundToInt() * 90f
    val tilt = look.rotation - quarters
    val aspect = project.frameAspect
    ToolSheet("Crop", onDismiss, action = {
        if (clip != null && look.framed) TitleAction("Reset", Lucide.RotateCcw) { vm.setFrame(clip) { it.copy(zoom = 1f, x = 0f, y = 0f, rotation = 0f, flip = false) } }
    }) {
        PanelHint(if (clips.size > 1 && clip != null) clipName(clips.indexOfFirst { it.startMs == clip.startMs }, clips.size) + ". Drag the video to move it, pinch to zoom, twist to turn." else "Drag the video to move it, pinch to zoom, twist to turn.")
        VSpacer(12.dp)
        Column(Modifier.padding(horizontal = PanelSide)) {
            LabeledSlider(
                "Zoom", "${(look.zoom * 100).roundToInt()}%", ln(look.zoom), ln(ClipLook.MIN_ZOOM)..ln(ClipLook.MAX_ZOOM),
                { z -> if (clip != null) vm.frameLive(clip) { it.copy(zoom = if (abs(z) < 0.04f) 1f else exp(z)) } }, vm::commitLive, icon = Lucide.ZoomIn, from = 0f, enabled = clip != null,
            )
            LabeledSlider(
                "Straighten", "${tilt.roundToInt()}°", tilt, -45f..45f,
                { d -> if (clip != null) vm.frameLive(clip) { l -> l.turned(quarters + if (abs(d) < 0.8f) 0f else d, aspect) } }, vm::commitLive, icon = Lucide.RotateCw, from = 0f, enabled = clip != null,
            )
            VSpacer(6.dp)
        }
        ActionPills(
            *listOfNotNull(
                Triple("Turn", Lucide.RotateCw) { if (clip != null) vm.setFrame(clip) { it.turned(Snaps.angle(it.rotation + 90f), aspect) } },
                Triple("Mirror", Lucide.FlipHorizontal2) { if (clip != null) vm.setFrame(clip) { it.copy(flip = !it.flip) } },
                if (clips.size > 1) Triple("Use on every clip", Lucide.Copy) { if (clip != null) vm.useFrameEverywhere(clip) } else null,
            ).toTypedArray(),
            side = PanelSide,
        )
        VSpacer(8.dp)
    }
}

/** Turned to [degrees]. A clip that covered the frame keeps covering it: it grows with the turn, and shrinks back with it. */
internal fun ClipLook.turned(degrees: Float, frameAspect: Float): ClipLook {
    val before = Framing.coverZoom(rotation, frameAspect)
    val covering = zoom >= before - 0.01f
    return copy(rotation = degrees, zoom = if (covering) (zoom / before * Framing.coverZoom(degrees, frameAspect)).coerceIn(ClipLook.MIN_ZOOM, ClipLook.MAX_ZOOM) else zoom)
}

// ------------------------------------------------------------------ Ratio

private fun FrameMode.useFor(): String = when (this) {
    FrameMode.VERTICAL -> "Reels, Shorts"
    FrameMode.PORTRAIT -> "Feed post"
    FrameMode.SQUARE -> "Square"
    FrameMode.WIDE -> "YouTube"
    else -> "As filmed"
}

/** The shape of the finished video. */
@Composable
internal fun RatioTiles(selected: FrameMode, videoAspect: Float, side: androidx.compose.ui.unit.Dp, onPick: (FrameMode) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Framing.shapes.forEach { m ->
            val on = m == selected
            val aspect = when (m) { FrameMode.VERTICAL -> 9f / 16f; FrameMode.PORTRAIT -> 4f / 5f; FrameMode.SQUARE -> 1f; FrameMode.WIDE -> 16f / 9f; else -> videoAspect.coerceIn(0.4f, 2.4f) }
            Column(
                Modifier.width(86.dp).pressScale(scaleTo = 0.95f) { onPick(m) }.clip(RCShapes.SmallCard).background(if (on) RC.AccentTint else RC.SurfaceRaised)
                    .border(if (on) 1.5.dp else 1.dp, if (on) RC.Accent else Color.Transparent, RCShapes.SmallCard).padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Box(
                        (if (aspect >= 1f) Modifier.width(36.dp) else Modifier.height(36.dp)).aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 1f)
                            .border(2.dp, if (on) RC.Accent else RC.TextSecondary, SmoothCorners(4.dp)),
                    )
                }
                VSpacer(8.dp)
                Text(m.label, style = RCType.Button.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = RC.TextPrimary, maxLines = 1)
                Text(m.useFor(), style = RCType.NavLabel.copy(fontSize = 11.sp), color = RC.TextTertiary, maxLines = 1)
            }
        }
    }
}

@Composable
fun RatioPanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val canvas = project.canvas
    ToolSheet("Ratio", onDismiss) {
        RatioTiles(project.frameShape, project.videoAspect, PanelSide, vm::setFrameShape)
        VSpacer(14.dp)
        // With the same shape as the video there is nothing to choose.
        val differs = abs(project.videoAspect / project.frameAspect - 1f) > 0.02f
        if (differs) {
            PillSegmented(
                listOf(false, true), canvas.fit, { vm.setCanvas(canvas.copy(fit = it)) }, Modifier.padding(horizontal = PanelSide),
                label = { if (it) "Show all of it" else "Fill the frame" }, height = 42.dp,
            )
            VSpacer(14.dp)
        }
        if ((differs && canvas.fit) || project.looks.any { it.framed }) {
            PanelLabel("Behind the video", Modifier.padding(horizontal = PanelSide))
            SwatchRow(PanelColors, canvas.color, "Blur", side = PanelSide) { vm.setCanvas(canvas.copy(color = it)) }
            VSpacer(12.dp)
        }
    }
}

// ------------------------------------------------------------------ Transitions

/** How one clip gives way to the next. Every tile plays its transition over the two clips it would join. */
@Composable
fun TransitionsPanel(state: EditorState, vm: EditorViewModel, onDismiss: () -> Unit) {
    val project = state.project ?: return
    val frames by vm.filmstrip.collectAsStateWithLifecycle()
    val clips = project.orderedClips()
    val cuts = clips.drop(1)
    LaunchedEffect(cuts.isEmpty()) { if (cuts.isNotEmpty() && state.selectedCut == null) vm.selectCut(null) }
    val at = cuts.indexOfFirst { it.startMs == state.selectedCut }.coerceAtLeast(0)
    val cut = cuts.getOrNull(at)
    val kind = project.transitions.lastOrNull { it.atMs == cut?.startMs }?.kind ?: TransitionKind.NONE
    ToolSheet("Transitions", onDismiss) {
        if (cut == null) {
            PanelHint("A transition plays where one clip meets the next. Split your video or add a clip, and it goes on that cut.")
            VSpacer(16.dp)
            PrimaryButton("Split at the playhead", { vm.splitAtPlayhead() }, Modifier.padding(horizontal = PanelSide), kind = ButtonKind.Cream, icon = Lucide.Split)
            VSpacer(12.dp)
        } else CutTransitions(vm, frames, clips, at, kind)
    }
}

@Composable
private fun CutTransitions(vm: EditorViewModel, frames: List<Pair<Long, ImageBitmap>>, clips: List<Segment>, at: Int, kind: TransitionKind) {
    val cuts = clips.drop(1)
    val cut = cuts.getOrNull(at) ?: return
    Column {
        Row(Modifier.fillMaxWidth().padding(start = PanelSide, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (cuts.size == 1) "Between your two clips" else "Cut ${at + 1} of ${cuts.size}", style = RCType.BodyRow.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
            if (cuts.size > 1) {
                HeaderIconButton(Lucide.ChevronLeft, "Cut before", { cuts.getOrNull(at - 1)?.let { vm.selectCut(it.startMs); vm.playCut(it.startMs) } }, tint = if (at > 0) RC.TextPrimary else RC.TextTertiary)
                HeaderIconButton(Lucide.ChevronRight, "Next cut", { cuts.getOrNull(at + 1)?.let { vm.selectCut(it.startMs); vm.playCut(it.startMs) } }, tint = if (at < cuts.lastIndex) RC.TextPrimary else RC.TextTertiary)
            }
        }
        VSpacer(10.dp)
        val before = clips.getOrNull(at)
        val a = remember(frames, before) { before?.let { b -> frames.minByOrNull { abs(it.first - (b.endMs - 200)) }?.second } }
        val b = remember(frames, cut) { frames.minByOrNull { abs(it.first - (cut.startMs + 200)) }?.second }
        var now by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) {
            val start = withFrameMillis { it }
            while (true) withFrameMillis { now = it - start }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = PanelSide), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(TransitionKind.entries, key = { it.name }) { k ->
                TransitionTile(k, k == kind, a, b, { now + k.ordinal * 170L }) { vm.setTransition(cut.startMs, k) }
            }
        }
        VSpacer(14.dp)
        ActionPills(
            *listOfNotNull(
                Triple("Play", Lucide.Play) { vm.playCut(cut.startMs) },
                if (cuts.size > 1) Triple("Use on every cut", Lucide.Copy) { vm.setTransition(null, kind) } else null,
            ).toTypedArray(),
            side = PanelSide,
        )
        VSpacer(8.dp)
    }
}

private const val TILE_LOOP = 2200L
private const val TILE_HALF = 420L

@Composable
private fun TransitionTile(kind: TransitionKind, on: Boolean, a: ImageBitmap?, b: ImageBitmap?, time: () -> Long, onClick: () -> Unit) {
    val accent = RC.Accent
    val blank = RC.SurfaceRaised
    val tr = remember(kind) { RenderTransition(TILE_LOOP / 2, TILE_HALF, kind) }
    val cam = remember { Camera() }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Column(Modifier.pressScale(scaleTo = 0.95f, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(72.dp, 104.dp).clip(RCShapes.SmallCard).background(blank)
                .then(if (on) Modifier.border(2.5.dp, accent, RCShapes.SmallCard) else Modifier).padding(if (on) 5.dp else 0.dp)
                .clip(if (on) SmoothCorners(11.dp) else RCShapes.SmallCard).clipToBounds(),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val t = time() % TILE_LOOP
                cam.reset()
                TransitionMotion.move(tr, t, cam)
                withTransform({
                    translate(cam.dx * size.width, cam.dy * size.height)
                    rotate(cam.rotation, center)
                    scale(cam.scale, cam.scale, center)
                }) {
                    val img = if (t < tr.atMs) a else b
                    if (img != null) drawCover(img, Offset.Zero, size)
                    else drawRect(if (t < tr.atMs) Color(0xFF7A6A5C) else Color(0xFFB9A894))
                }
                drawIntoCanvas { c -> TransitionMotion.cover(c.nativeCanvas, size.width.toInt(), size.height.toInt(), paint, tr, t, accent.toArgb()) }
            }
        }
        VSpacer(6.dp)
        Text(kind.label, style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), color = if (on) RC.AccentSoft else RC.TextPrimary, maxLines = 1)
    }
}
