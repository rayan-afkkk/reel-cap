package com.reelcap.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.theme.Geist
import com.reelcap.app.ui.theme.RC
import kotlin.math.abs
import kotlin.math.roundToInt

// Lanes, top to bottom: time ruler, video (with its waveform), captions, graphics, B-roll.
private val RULER_H = 18.dp
private val VID_TOP = 22.dp
private val VID_H = 50.dp
private val CAP_TOP = 78.dp
private val CAP_H = 26.dp
private val GFX_TOP = 108.dp
private val GFX_H = 22.dp
private val BROLL_TOP = 134.dp
private val BROLL_H = 26.dp
val TIMELINE_HEIGHT = 166.dp

enum class Lane { CAPTIONS, GRAPHICS, BROLL }

/** A drag on a video clip's edge: the clip, which edge, and how far it moved in edited ms. */
private data class EdgeDrag(val clip: com.reelcap.app.data.Segment, val start: Boolean, val deltaMs: Long)

private val GfxFill get() = RC.GfxFill
private val GfxBorder get() = RC.GfxBorder
private val GfxText get() = RC.GfxText

/**
 * Horizontally scrolling multi-track timeline in EDITED time. The playhead stays centred and
 * content scrolls under it. Pinch to zoom, drag to scrub, tap an item to select it and drag the
 * selected item's edges to change when it starts and ends. A picked video clip's edges trim it.
 */
@Composable
fun EditorTimeline(
    state: EditorState,
    positionMs: () -> Long,
    waveform: FloatArray,
    filmstrip: List<Pair<Long, ImageBitmap>>,
    onScrubStart: () -> Unit,
    onSeek: (Long) -> Unit,
    onSelect: (String?) -> Unit,
    onRetime: (String, Long, Long) -> Unit,
    modifier: Modifier = Modifier,
    brollThumbs: Map<String, ImageBitmap> = emptyMap(),
    onSelectBRoll: (String?) -> Unit = {},
    onRetimeBRoll: (String, Long, Long) -> Unit = { _, _, _ -> },
    onSelectGraphic: (String?) -> Unit = {},
    onEmptyLane: (Lane) -> Unit = {},
    onSelectClip: (Long) -> Unit = {},
    onClipEdge: (com.reelcap.app.data.Segment, Boolean, Long) -> Unit = { _, _, _ -> },
    onRetimeGraphic: (String, Long, Long) -> Unit = { _, _, _ -> },
    onSelectCard: (String) -> Unit = {},
    onMoveClip: (com.reelcap.app.data.Segment, Int) -> Unit = { _, _ -> },
    /** The "+" after the last clip; null hides it. */
    onAddClip: (() -> Unit)? = null,
    /** The button between two clips: the SOURCE start of the clip that comes in. */
    onCut: (Long) -> Unit = {},
) {
    val density = LocalDensity.current
    val haptic = rememberHaptic()
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val ppm = remember { mutableFloatStateOf(with(density) { 72.dp.toPx() } / 1000f) }
    val minPpm = with(density) { 12.dp.toPx() } / 1000f
    val maxPpm = with(density) { 420.dp.toPx() } / 1000f
    var drag by remember { mutableStateOf<Triple<String, Long, Long>?>(null) }
    var bdrag by remember { mutableStateOf<Triple<String, Long, Long>?>(null) }
    var gdrag by remember { mutableStateOf<Triple<String, Long, Long>?>(null) }
    var cdrag by remember { mutableStateOf<EdgeDrag?>(null) }
    // A clip picked up with a long press, and where the finger is (x) while it is carried.
    var rdrag by remember { mutableStateOf<Triple<com.reelcap.app.data.Segment, Float, Float>?>(null) }
    val addFn by rememberUpdatedState(onAddClip)
    val cutFn by rememberUpdatedState(onCut)
    var canvasW by remember { mutableFloatStateOf(0f) }
    // Where the carried clip would land, eased so the other clips glide out of its way.
    val carryN = state.project?.orderedClips()?.size ?: 0
    val carryTo = rdrag?.let { if (canvasW > 0f && carryN > 1) reorderSlot(canvasW, carryN, it.second, reorderTileW(canvasW, carryN, density.density)) else null }
    val slotAnim = remember { androidx.compose.animation.core.Animatable(-1f) }
    LaunchedEffect(carryTo) {
        when {
            carryTo == null -> slotAnim.snapTo(-1f)
            slotAnim.value < 0f -> slotAnim.snapTo(carryTo.toFloat())
            else -> slotAnim.animateTo(carryTo.toFloat(), androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 520f))
        }
    }
    val liftAnim by androidx.compose.animation.core.animateFloatAsState(if (rdrag != null) 1f else 0f, androidx.compose.animation.core.tween(170), label = "lift")
    val feedback = androidx.compose.ui.platform.LocalHapticFeedback.current
    val hapticsOn = com.reelcap.app.ui.components.LocalHapticsEnabled.current
    fun lift() { if (hapticsOn) feedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
    var scrubbing by remember { mutableStateOf(false) }
    val textMeasurer = rememberTextMeasurer(cacheSize = 96) // every label on screen, so playing doesn't measure text again each frame
    val labelStyle = remember(RC.dark) { TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 11.sp, color = RC.TextPrimary) }

    val stateRef by rememberUpdatedState(state)
    val posFn by rememberUpdatedState(positionMs)

    // Derived so the timeline recomposes only when the caption under the playhead changes.
    val currentGroup by remember { derivedStateOf { stateRef.timeline.groupAt(posFn())?.second } }
    LaunchedEffect(currentGroup) { if (scrubbing && currentGroup != null) haptic.tick() }

    Canvas(
        modifier
            .fillMaxWidth()
            .heightIn(min = TIMELINE_HEIGHT)
            .onSizeChanged { canvasW = it.width.toFloat() }
            .semantics { contentDescription = "Timeline. Drag to scrub, pinch to zoom." }
            .pointerInput(Unit) {
                val edgePx = 16.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Lanes grow with the timeline when the editing area is made taller.
                    val k = (size.height / TIMELINE_HEIGHT.toPx()).coerceAtLeast(1f)
                    val capTop = CAP_TOP.toPx() * k
                    val capBottom = capTop + CAP_H.toPx() * k
                    val brTop = BROLL_TOP.toPx() * k
                    val brBottom = brTop + BROLL_H.toPx() * k
                    val gTop = GFX_TOP.toPx() * k
                    val gBottom = gTop + GFX_H.toPx() * k
                    val vTop = VID_TOP.toPx() * k
                    val vBottom = vTop + VID_H.toPx() * k
                    val s = stateRef
                    val duration = s.timeline.durationMs
                    val center = size.width / 2f
                    fun xOf(t: Long) = center + (t - posFn()) * ppm.floatValue
                    fun tOf(x: Float) = posFn() + ((x - center) / ppm.floatValue).toLong()

                    // 0 scrub, 1/2 caption edges, 3/4 B-roll edges, 5 move B-roll, 6/7 clip edges, 8/9 graphic edges,
                    // 10 move graphic, 11 carry a clip to a new place
                    var mode = 0
                    // -1: the "+" after the last clip.
                    val plusW = 30.dp.toPx()
                    val plusL = (xOf(duration) + 10.dp.toPx()).coerceAtMost(size.width - plusW - 10.dp.toPx())
                    if (addFn != null && down.position.y in vTop..vBottom && down.position.x in plusL..(plusL + plusW)) mode = -1
                    // -2: the button between two clips.
                    var cutAt = 0L
                    if (mode == 0 && down.position.y in vTop..vBottom) joints(s, ::xOf, 28.dp.toPx()).minByOrNull { abs(it.second - down.position.x) }?.let { (at, x) ->
                        if (abs(x - down.position.x) < 17.dp.toPx() && abs(down.position.y - (vTop + vBottom) / 2) < 20.dp.toPx()) { cutAt = at; mode = -2 }
                    }
                    val selId = s.selectedGroupId
                    var selB = s.selectedBRollId
                    var dStart = 0L
                    var dEnd = 0L
                    var bMax = Long.MAX_VALUE
                    if (selB != null && down.position.y in brTop..brBottom) {
                        s.brolls.firstOrNull { it.id == selB }?.let { r ->
                            dStart = r.startMs; dEnd = r.endMs; bMax = r.b.maxDurationMs
                            mode = when {
                                abs(down.position.x - xOf(r.startMs)) < edgePx -> 3
                                abs(down.position.x - xOf(r.endMs)) < edgePx -> 4
                                down.position.x in xOf(r.startMs)..xOf(r.endMs) -> 5
                                else -> 0
                            }
                        }
                    }
                    val selC = s.selectedClip
                    if (mode == 0 && selC != null && down.position.y in vTop..vBottom) {
                        val (cs, ce) = s.timeMap.rangeOf(selC.startMs, selC.endMs) ?: (s.timeMap.toEdited(selC.startMs) to s.timeMap.toEdited(selC.endMs))
                        mode = when {
                            abs(down.position.x - xOf(cs)) < edgePx * 1.4f -> 6
                            abs(down.position.x - xOf(ce)) < edgePx * 1.4f -> 7
                            else -> 0
                        }
                    }
                    var selG = s.selectedGraphicId
                    if (mode == 0 && selG != null && down.position.y in gTop..gBottom) {
                        s.timeline.timed.firstOrNull { it.g.id == selG }?.let { g ->
                            dStart = g.startMs; dEnd = g.endMs
                            mode = when {
                                abs(down.position.x - xOf(g.startMs)) < edgePx -> 8
                                abs(down.position.x - xOf(g.endMs)) < edgePx -> 9
                                down.position.x in xOf(g.startMs)..xOf(g.endMs) -> 10
                                else -> 0
                            }
                        }
                    }
                    var edgeDelta = 0f
                    if (mode == 0 && selId != null && down.position.y in capTop..capBottom) {
                        s.timeline.groups.firstOrNull { it.id == selId }?.let { g ->
                            dStart = g.startMs; dEnd = g.endMs
                            mode = when {
                                abs(down.position.x - xOf(g.startMs)) < edgePx -> 1
                                abs(down.position.x - xOf(g.endMs)) < edgePx -> 2
                                else -> 0
                            }
                        }
                    }
                    var moved = false
                    var totalDx = 0f
                    var pos = posFn().toFloat()
                    var carried: com.reelcap.app.data.Segment? = null

                    // Long press picks up what is under the finger, CapCut style: pop-ups, text and B-roll
                    // then slide in time, and a clip can be carried to another place in the video.
                    var lifted = false
                    if (mode == 0) {
                        val t0 = tOf(down.position.x)
                        val y0 = down.position.y
                        val m = s.timeMap
                        val pickG = if (y0 in gTop..gBottom) s.timeline.timed.lastOrNull { t0 in it.startMs..it.endMs } else null
                        val pickB = if (y0 in brTop..brBottom) s.brolls.lastOrNull { t0 in it.startMs..it.endMs } else null
                        val pickC = if (y0 in vTop..vBottom && t0 >= m.leadMs && t0 < m.videoEndMs && (s.project?.clips()?.size ?: 0) > 1) {
                            val src = m.toSource(t0)
                            s.project?.clips()?.firstOrNull { src >= it.startMs && src < it.endMs }
                        } else null
                        if (pickG != null || pickB != null || pickC != null) {
                            val res = insteadOfLongPress(down, touchSlop)
                            when {
                                res?.up == true -> lifted = true
                                res != null -> totalDx = res.dx
                                pickG != null -> {
                                    lift(); onSelectGraphic(pickG.g.id)
                                    selG = pickG.g.id; dStart = pickG.startMs; dEnd = pickG.endMs; mode = 10
                                    gdrag = Triple(pickG.g.id, dStart, dEnd)
                                }
                                pickB != null -> {
                                    lift(); onSelectBRoll(pickB.id)
                                    selB = pickB.id; dStart = pickB.startMs; dEnd = pickB.endMs; mode = 5
                                    bdrag = Triple(pickB.id, dStart, dEnd)
                                }
                                pickC != null -> {
                                    lift(); onSelectClip(t0)
                                    carried = pickC; mode = 11
                                    rdrag = Triple(pickC, down.position.x, down.position.y)
                                    moved = true // it follows the finger every way from here, and drops where let go
                                }
                            }
                        }
                    }
                    if (!lifted) while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            val z = event.calculateZoom()
                            ppm.floatValue = (ppm.floatValue * z).coerceIn(minPpm, maxPpm)
                            moved = true
                        } else {
                            val dx = pressed.first().positionChange().x
                            totalDx += dx
                            if (!moved && abs(totalDx) > touchSlop) {
                                moved = true
                                if (mode < 0) mode = 0
                                if (mode == 0) { scrubbing = true; onScrubStart() }
                            }
                            if (moved) when (mode) {
                                0 -> {
                                    pos = (pos - dx / ppm.floatValue).coerceIn(0f, duration.toFloat())
                                    onSeek(pos.toLong())
                                }
                                1 -> { dStart = (dStart + (dx / ppm.floatValue).toLong()).clampOr(0, dEnd - 120, dStart); drag = Triple(selId!!, dStart, dEnd) }
                                2 -> { dEnd = (dEnd + (dx / ppm.floatValue).toLong()).clampOr(dStart + 120, duration, dEnd); drag = Triple(selId!!, dStart, dEnd) }
                                3 -> { dStart = (dStart + (dx / ppm.floatValue).toLong()).clampOr(maxOf(0, dEnd - bMax), dEnd - 300, dStart); bdrag = Triple(selB!!, dStart, dEnd) }
                                4 -> { dEnd = (dEnd + (dx / ppm.floatValue).toLong()).clampOr(dStart + 300, minOf(duration, dStart + bMax), dEnd); bdrag = Triple(selB!!, dStart, dEnd) }
                                5 -> {
                                    val len = dEnd - dStart
                                    dStart = (dStart + (dx / ppm.floatValue).toLong()).coerceIn(0, (duration - len).coerceAtLeast(0))
                                    dEnd = dStart + len
                                    bdrag = Triple(selB!!, dStart, dEnd)
                                }
                                6, 7 -> {
                                    edgeDelta += dx / ppm.floatValue
                                    cdrag = EdgeDrag(selC!!, mode == 6, edgeDelta.toLong())
                                }
                                8 -> { dStart = (dStart + (dx / ppm.floatValue).toLong()).clampOr(0, dEnd - 600, dStart); gdrag = Triple(selG!!, dStart, dEnd) }
                                9 -> { dEnd = (dEnd + (dx / ppm.floatValue).toLong()).clampOr(dStart + 600, duration, dEnd); gdrag = Triple(selG!!, dStart, dEnd) }
                                10 -> {
                                    val len = dEnd - dStart
                                    dStart = (dStart + (dx / ppm.floatValue).toLong()).coerceIn(0, (duration - len).coerceAtLeast(0))
                                    dEnd = dStart + len
                                    gdrag = Triple(selG!!, dStart, dEnd)
                                }
                                11 -> {
                                    val at = pressed.first().position
                                    val n = s.project?.orderedClips()?.size ?: 1
                                    val tw = reorderTileW(size.width.toFloat(), n, density.density)
                                    val before = rdrag?.let { reorderSlot(size.width.toFloat(), n, it.second, tw) }
                                    rdrag = Triple(carried!!, at.x, at.y)
                                    if (before != reorderSlot(size.width.toFloat(), n, at.x, tw)) haptic.tick()
                                }
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    if (!moved && mode == -1) {
                        haptic.tick(); addFn?.invoke()
                    } else if (!moved && mode == -2) {
                        cutFn(cutAt)
                    } else if (!moved) {
                        val y = down.position.y
                        val t = tOf(down.position.x)
                        if (y in capTop..capBottom) {
                            if (s.timeline.groups.isEmpty()) onEmptyLane(Lane.CAPTIONS)
                            else onSelect(s.timeline.groups.firstOrNull { t in it.startMs..it.endMs }?.id)
                        } else if (y in gTop..gBottom) {
                            if (s.timeline.timed.isEmpty()) onEmptyLane(Lane.GRAPHICS)
                            else onSelectGraphic(s.timeline.timed.lastOrNull { t in it.startMs..it.endMs }?.g?.id)
                        } else if (y in brTop..brBottom) {
                            if (s.brolls.isEmpty()) onEmptyLane(Lane.BROLL)
                            else onSelectBRoll(s.brolls.lastOrNull { t in it.startMs..it.endMs }?.id)
                        } else if (y in vTop..vBottom) {
                            val m = s.timeMap
                            when {
                                s.project?.intro != null && t < m.leadMs -> onSelectCard(INTRO)
                                s.project?.outro != null && t >= m.videoEndMs -> onSelectCard(OUTRO)
                                else -> onSelectClip(t.coerceIn(m.leadMs, (m.videoEndMs - 1).coerceAtLeast(m.leadMs)))
                            }
                        } else onSelect(null)
                    } else if (mode == 11) {
                        val c = carried!!
                        val n = s.project?.orderedClips()?.size ?: 1
                        val to = reorderSlot(size.width.toFloat(), n, rdrag?.second ?: down.position.x, reorderTileW(size.width.toFloat(), n, density.density))
                        onMoveClip(c, to)
                        lift()
                    } else if (mode == 6 || mode == 7) {
                        cdrag?.let { d ->
                            val src = (if (d.start) d.clip.startMs else d.clip.endMs) + (d.deltaMs * d.clip.speed).toLong()
                            onClipEdge(d.clip, d.start, src)
                        }
                        haptic.tick()
                    } else if (mode >= 8 && selG != null) {
                        onRetimeGraphic(selG, dStart, dEnd)
                        haptic.tick()
                    } else if (mode >= 3 && selB != null) {
                        onRetimeBRoll(selB, dStart, dEnd)
                        haptic.tick()
                    } else if (mode != 0 && selId != null) {
                        onRetime(selId, dStart, dEnd)
                        haptic.tick()
                    }
                    drag = null
                    bdrag = null
                    gdrag = null
                    cdrag = null
                    rdrag = null
                    scrubbing = false
                }
            },
    ) {
        val positionMs = posFn()
        val w = size.width
        val center = w / 2f
        val p = ppm.floatValue
        fun xOf(t: Long) = center + (t - positionMs) * p
        val duration = state.timeline.durationMs
        val visStart = positionMs - (center / p).toLong()
        val visEnd = positionMs + (center / p).toLong()

        val k = (size.height / TIMELINE_HEIGHT.toPx()).coerceAtLeast(1f)
        val capTop = CAP_TOP.toPx() * k
        val capH = CAP_H.toPx() * k
        val vidTop = VID_TOP.toPx() * k
        val vidH = VID_H.toPx() * k
        val r = 6.dp.toPx()

        // --- Time ruler: labels at a step that keeps them ~64dp apart, dots in between.
        run {
            val steps = longArrayOf(1000, 2000, 5000, 10_000, 30_000, 60_000)
            val step = steps.firstOrNull { it * p >= 64.dp.toPx() } ?: 60_000
            var t = (maxOf(0, visStart) / step) * step
            val rulerStyle = labelStyle.copy(color = RC.TextTertiary, fontSize = 9.sp)
            while (t <= minOf(duration, visEnd + step)) {
                val x = xOf(t)
                val lbl = textMeasurer.measure("%d:%02d".format(t / 60_000, (t / 1000) % 60), rulerStyle)
                drawText(lbl, topLeft = Offset(x - lbl.size.width / 2f, ((RULER_H.toPx() * k) - lbl.size.height) / 2))
                val half = t + step / 2
                if (half <= duration) drawCircle(RC.TextTertiary.copy(alpha = 0.6f), 1.2.dp.toPx(), Offset(xOf(half), (RULER_H.toPx() * k) / 2))
                t += step
            }
        }

        fun emptyHint(text: String, top: Float, h: Float) {
            val layout = textMeasurer.measure(text, labelStyle.copy(color = RC.TextSecondary, fontSize = 10.sp))
            val left = maxOf(xOf(0), 0f) + 2.dp.toPx()
            val right = minOf(xOf(duration), w)
            if (right - left < 20f) return
            drawRoundRect(RC.Surface, Offset(left, top), Size(right - left, h), CornerRadius(r))
            drawText(layout, topLeft = Offset(maxOf(left, center + 10.dp.toPx()).coerceAtMost(right - layout.size.width - 8.dp.toPx()), top + (h - layout.size.height) / 2))
        }

        // --- Video filmstrip per kept segment (cuts show as gaps).
        val map = state.timeMap
        val tileW = vidH * 0.62f
        map.segments.forEachIndexed { i, seg ->
            val segStart = map.offsetOf(i)
            val segEnd = segStart + map.editedLengthOf(i)
            if (segEnd < visStart || segStart > visEnd) return@forEachIndexed
            val gap = if (map.segments.size > 1) 1.5.dp.toPx() else 0f
            val left = xOf(segStart) + (if (i > 0) gap else 0f)
            val right = xOf(segEnd) - (if (i < map.segments.lastIndex) gap else 0f)
            if (right <= left) return@forEachIndexed
            val clip = Path().apply { addRoundRect(RoundRect(left, vidTop, right, vidTop + vidH, CornerRadius(r))) }
            clipPath(clip) {
                drawRect(RC.SurfaceRaised, Offset(left, vidTop), Size(right - left, vidH))
                if (filmstrip.isNotEmpty()) {
                    var x = left
                    while (x < right) {
                        if (x + tileW >= 0 && x <= w) {
                            val tEdited = positionMs + ((x + tileW / 2 - center) / p).toLong()
                            val src = map.toSource(tEdited.coerceIn(segStart, segEnd))
                            val frame = nearestFrame(filmstrip, src)
                            val img = frame.second
                            val srcH = (img.width / 0.62f).roundToInt().coerceAtMost(img.height)
                            val srcY = ((img.height - srcH) / 2).coerceAtLeast(0)
                            drawImage(
                                img,
                                srcOffset = IntOffset(0, srcY),
                                srcSize = IntSize(img.width, srcH),
                                dstOffset = IntOffset(x.roundToInt(), vidTop.roundToInt()),
                                dstSize = IntSize(tileW.roundToInt() + 1, vidH.roundToInt()),
                            )
                        }
                        x += tileW
                    }
                }
            }
            drawRoundRect(RC.Border, Offset(left, vidTop), Size(right - left, vidH), CornerRadius(r), style = Stroke(1.dp.toPx()))
        }
        // Zoom markers along the top of the video track.
        state.timeline.zooms.forEach { z ->
            val l = xOf(z.startMs)
            val rr = xOf(z.endMs)
            if (rr < 0 || l > w) return@forEach
            drawRoundRect(RC.Accent, Offset(l, vidTop + 3.dp.toPx()), Size((rr - l).coerceAtLeast(4.dp.toPx()), 3.dp.toPx()), CornerRadius(2.dp.toPx()))
        }

        // --- The user's clips: a thin gap where the video was split, the speed on sped-up clips,
        // and a frame with handles around the picked clip.
        state.project?.let { proj ->
            val clips = proj.orderedClips()
            clips.forEachIndexed { _, c ->
                val (cs, ce) = map.rangeOf(c.startMs, c.endMs) ?: return@forEachIndexed
                if (ce < visStart || cs > visEnd) return@forEachIndexed
                if (cs > map.leadMs) drawLine(RC.Bg, Offset(xOf(cs), vidTop), Offset(xOf(cs), vidTop + vidH), 2.5.dp.toPx())
                if (c.speed != 1f && xOf(ce) - xOf(cs) > 30.dp.toPx()) {
                    val txt = textMeasurer.measure(formatSpeed(c.speed), labelStyle.copy(color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold))
                    val bx = maxOf(xOf(cs), 0f) + 4.dp.toPx()
                    val by = vidTop + 4.dp.toPx()
                    drawRoundRect(Color.Black.copy(alpha = 0.6f), Offset(bx, by), Size(txt.size.width + 8.dp.toPx(), txt.size.height + 2.dp.toPx()), CornerRadius(4.dp.toPx()))
                    drawText(txt, topLeft = Offset(bx + 4.dp.toPx(), by + 1.dp.toPx()))
                }
            }
        }

        // --- Graphics lane.
        val gTop = GFX_TOP.toPx() * k
        val gH = GFX_H.toPx() * k
        if (state.timeline.timed.isEmpty()) emptyHint("+  Add graphic", gTop, gH)
        // A logo that stays for the whole video is a thin line along the lane, so there is room for the rest.
        state.timeline.steadyPictures.firstOrNull()?.let { s ->
            val on = state.timeline.steadyPictures.any { it.g.id == state.selectedGraphicId }
            val l = maxOf(xOf(s.startMs), -20f)
            val e = minOf(xOf(s.endMs), w + 20f)
            if (e > l) drawRoundRect(if (on) RC.TextPrimary else RC.Accent, Offset(l, gTop + gH + 1.dp.toPx()), Size(e - l, 2.5.dp.toPx()), CornerRadius(2.dp.toPx()))
        }
        state.timeline.timed.forEach { rg ->
            val gd = gdrag?.takeIf { it.first == rg.g.id }
            val gs = gd?.second ?: rg.startMs
            val ge = gd?.third ?: rg.endMs
            if (ge < visStart || gs > visEnd) return@forEach
            val left = xOf(gs) + 1.dp.toPx()
            val right = xOf(ge) - 1.dp.toPx()
            if (right - left < 2f) return@forEach
            val sel = rg.g.id == state.selectedGraphicId
            drawRoundRect(GfxFill, Offset(left, gTop), Size(right - left, gH), CornerRadius(r))
            drawRoundRect(if (sel) RC.TextPrimary else GfxBorder, Offset(left, gTop), Size(right - left, gH), CornerRadius(r), style = Stroke(if (sel) 2.dp.toPx() else 1.dp.toPx()))
            val textW = (right - left - 12.dp.toPx()).toInt()
            if (textW > 12) {
                val txt = when (rg.g.type) {
                    com.reelcap.app.data.GraphicType.CALLOUT, com.reelcap.app.data.GraphicType.STEP, com.reelcap.app.data.GraphicType.TEXT, com.reelcap.app.data.GraphicType.TITLE -> rg.g.summary()
                    com.reelcap.app.data.GraphicType.IMAGE -> rg.g.summary()
                    else -> rg.g.type.label + " · " + rg.g.summary()
                }
                val layout = textMeasurer.measure(txt, labelStyle.copy(color = GfxText, fontSize = 10.sp), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = textW))
                drawText(layout, topLeft = Offset(left + 6.dp.toPx(), gTop + (gH - layout.size.height) / 2))
            }
            if (sel) {
                val hw = 4.dp.toPx()
                val hh = gH * 0.55f
                drawRoundRect(RC.TextPrimary, Offset(left - hw / 2, gTop + (gH - hh) / 2), Size(hw, hh), CornerRadius(hw))
                drawRoundRect(RC.TextPrimary, Offset(right - hw / 2, gTop + (gH - hh) / 2), Size(hw, hh), CornerRadius(hw))
            }
        }

        // --- B-roll lane.
        val brTop = BROLL_TOP.toPx() * k
        val brH = BROLL_H.toPx() * k
        if (state.brolls.isEmpty()) emptyHint("+  Add B-roll", brTop, brH)
        state.brolls.forEach { rb ->
            val d = bdrag?.takeIf { it.first == rb.id }
            val bs = d?.second ?: rb.startMs
            val be = d?.third ?: rb.endMs
            if (be < visStart || bs > visEnd) return@forEach
            val left = xOf(bs) + 1.dp.toPx()
            val right = xOf(be) - 1.dp.toPx()
            if (right - left < 2f) return@forEach
            val selected = rb.id == state.selectedBRollId
            val clip = Path().apply { addRoundRect(RoundRect(left, brTop, right, brTop + brH, CornerRadius(r))) }
            clipPath(clip) {
                drawRect(RC.BrollFill, Offset(left, brTop), Size(right - left, brH))
                brollThumbs[rb.id]?.let { img ->
                    val tw = brH * 0.8f
                    var x = left
                    while (x < right) {
                        if (x + tw >= 0 && x <= w) {
                            val srcH = (img.width / 0.8f).roundToInt().coerceAtMost(img.height)
                            val srcY = ((img.height - srcH) / 2).coerceAtLeast(0)
                            drawImage(
                                img, srcOffset = IntOffset(0, srcY), srcSize = IntSize(img.width, srcH),
                                dstOffset = IntOffset(x.roundToInt(), brTop.roundToInt()), dstSize = IntSize(tw.roundToInt() + 1, brH.roundToInt()),
                                alpha = 0.85f,
                            )
                        }
                        x += tw
                    }
                }
            }
            drawRoundRect(if (selected) RC.TextPrimary else RC.BrollBorder, Offset(left, brTop), Size(right - left, brH), CornerRadius(r), style = Stroke(if (selected) 2.dp.toPx() else 1.dp.toPx()))
            if (selected) {
                val hw = 4.dp.toPx()
                val hh = brH * 0.5f
                drawRoundRect(RC.TextPrimary, Offset(left - hw / 2, brTop + (brH - hh) / 2), Size(hw, hh), CornerRadius(hw))
                drawRoundRect(RC.TextPrimary, Offset(right - hw / 2, brTop + (brH - hh) / 2), Size(hw, hh), CornerRadius(hw))
            }
        }

        // --- Captions.
        if (state.timeline.groups.isEmpty()) emptyHint("+  Add captions", capTop, capH)
        state.timeline.groups.forEach { g ->
            val d = drag?.takeIf { it.first == g.id }
            val gs = d?.second ?: g.startMs
            val ge = d?.third ?: g.endMs
            if (ge < visStart || gs > visEnd) return@forEach
            val left = xOf(gs) + 1.dp.toPx()
            val right = xOf(ge) - 1.dp.toPx()
            if (right - left < 2f) return@forEach
            val selected = g.id == state.selectedGroupId
            drawRoundRect(if (selected) RC.Bg else RC.Surface, Offset(left, capTop), Size(right - left, capH), CornerRadius(r))
            drawRoundRect(if (selected) RC.TextPrimary else RC.ChipEdge, Offset(left, capTop), Size(right - left, capH), CornerRadius(r), style = Stroke(if (selected) 2.dp.toPx() else 1.dp.toPx()))
            val textW = (right - left - 14.dp.toPx()).toInt()
            if (textW > 12) {
                val layout = textMeasurer.measure(
                    g.words.joinToString(" ") { it.text }, labelStyle, overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = textW),
                )
                drawText(layout, topLeft = Offset(left + 7.dp.toPx(), capTop + (capH - layout.size.height) / 2))
            }
            if (selected) {
                val hw = 4.dp.toPx()
                val hh = capH * 0.5f
                drawRoundRect(RC.TextPrimary, Offset(left - hw / 2, capTop + (capH - hh) / 2), Size(hw, hh), CornerRadius(hw))
                drawRoundRect(RC.TextPrimary, Offset(right - hw / 2, capTop + (capH - hh) / 2), Size(hw, hh), CornerRadius(hw))
            }
        }

        // --- Waveform along the bottom of the video track.
        if (waveform.isNotEmpty() && duration > 0) {
            val waveH = 16.dp.toPx()
            val base = vidTop + vidH - 2.dp.toPx()
            val step = 3.dp.toPx()
            val barW = 1.6.dp.toPx()
            var x = maxOf(xOf(map.leadMs), 0f)
            val end = minOf(xOf(map.videoEndMs), w)
            drawRect(Color.Black.copy(alpha = 0.45f), Offset(x, vidTop + vidH - waveH - 4.dp.toPx()), Size((end - x).coerceAtLeast(0f), waveH + 4.dp.toPx()))
            while (x < end) {
                val t = positionMs + ((x - center) / p).toLong()
                val src = map.toSource(t.coerceIn(0, duration))
                val amp = waveform.getOrElse((src / 20).toInt()) { 0f }
                val h = (amp * waveH).coerceAtLeast(1.dp.toPx())
                drawLine(Color.White.copy(alpha = 0.75f), Offset(x, base - h), Offset(x, base), barW)
                x += step
            }
        }

        // --- Opening and ending screens: solid blocks before and after the video.
        fun cardBlock(from: Long, to: Long, card: com.reelcap.app.data.TitleCard, name: String, selected: Boolean) {
            if (to <= from || to < visStart || from > visEnd) return
            val left = xOf(from) + 1.dp.toPx()
            val right = xOf(to) - 1.dp.toPx()
            if (right - left < 2f) return
            drawRoundRect(Color(card.background), Offset(left, vidTop), Size(right - left, vidH), CornerRadius(r))
            if (card.bg == null) drawRoundRect(RC.Accent.copy(alpha = 0.22f), Offset(left, vidTop), Size(right - left, vidH), CornerRadius(r))
            drawRoundRect(if (selected) RC.TextPrimary else RC.Accent, Offset(left, vidTop), Size(right - left, vidH), CornerRadius(r), style = Stroke(if (selected) 2.dp.toPx() else 1.dp.toPx()))
            if (right - left > 24.dp.toPx()) {
                val txt = textMeasurer.measure(name, labelStyle.copy(color = Color(card.textColor), fontWeight = FontWeight.Bold), overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = (right - left - 8.dp.toPx()).roundToInt().coerceAtLeast(1)))
                drawText(txt, topLeft = Offset(left + 4.dp.toPx(), vidTop + (vidH - txt.size.height) / 2))
            }
        }
        state.project?.intro?.let { cardBlock(0, map.leadMs, it, it.title.ifBlank { "Intro" }, state.selectedCard == INTRO) }
        state.project?.outro?.let { cardBlock(map.videoEndMs, map.editedDurationMs, it, it.title.ifBlank { "End" }, state.selectedCard == OUTRO) }

        // --- Start/end shading outside the timeline.
        val startX = xOf(0)
        if (startX > 0) drawRect(RC.Bg.copy(alpha = 0.7f), Offset.Zero, Size(startX, size.height))
        val endX = xOf(duration)
        if (endX < w) drawRect(RC.Bg.copy(alpha = 0.7f), Offset(endX, 0f), Size(w - endX, size.height))

        // --- The picked clip, on top of everything in its lane.
        state.selectedClip?.let { c ->
            val d = cdrag
            val range = map.rangeOf(c.startMs, c.endMs) ?: (map.toEdited(c.startMs) to map.toEdited(c.endMs))
            var cs = xOf(range.first)
            var ce = xOf(range.second)
            if (d != null) { if (d.start) cs += d.deltaMs * p else ce += d.deltaMs * p }
            if (ce > cs) {
                val stroke = 2.5.dp.toPx()
                drawRoundRect(RC.TextPrimary, Offset(cs, vidTop), Size(ce - cs, vidH), CornerRadius(r), style = Stroke(stroke))
                val hw = 9.dp.toPx()
                for (x in listOf(cs, ce)) {
                    val hx = x - hw / 2
                    drawRoundRect(RC.TextPrimary, Offset(hx, vidTop), Size(hw, vidH), CornerRadius(3.dp.toPx()))
                    drawLine(RC.Bg, Offset(hx + hw / 2, vidTop + vidH * 0.35f), Offset(hx + hw / 2, vidTop + vidH * 0.65f), 1.5.dp.toPx())
                }
            }
        }

        // --- A button on every cut between two clips: how one gives way to the next.
        if (rdrag == null && cdrag == null) joints(state, ::xOf, 28.dp.toPx()).forEach { (at, x) ->
            if (x < -20.dp.toPx() || x > w + 20.dp.toPx()) return@forEach
            val on = state.project?.transitions?.any { it.atMs == at && it.kind != com.reelcap.app.data.TransitionKind.NONE } == true
            val bw = 24.dp.toPx()
            val c = Offset(x, vidTop + vidH / 2)
            val box = Offset(c.x - bw / 2, c.y - bw / 2)
            drawRoundRect(RC.Bg, Offset(box.x - 1.5.dp.toPx(), box.y - 1.5.dp.toPx()), Size(bw + 3.dp.toPx(), bw + 3.dp.toPx()), CornerRadius(8.5.dp.toPx()))
            drawRoundRect(if (on) RC.Accent else RC.TextPrimary, box, Size(bw, bw), CornerRadius(7.dp.toPx()))
            // Two triangles that meet: one clip going into the other.
            val a = 6.2.dp.toPx()
            val hh = 4.6.dp.toPx()
            drawPath(
                Path().apply {
                    moveTo(c.x - a, c.y - hh); lineTo(c.x - 0.6.dp.toPx(), c.y); lineTo(c.x - a, c.y + hh); close()
                    moveTo(c.x + a, c.y - hh); lineTo(c.x + 0.6.dp.toPx(), c.y); lineTo(c.x + a, c.y + hh); close()
                },
                if (on) Color.White else RC.Bg,
            )
        }

        // --- "+" after the last clip, pinned to the right edge while the end is off screen.
        if (onAddClip != null && rdrag == null) {
            val pw = 30.dp.toPx()
            val pl = (xOf(duration) + 10.dp.toPx()).coerceAtMost(w - pw - 10.dp.toPx())
            if (pl + pw > 0f) {
                if (pl < xOf(duration)) drawRect(Brush.horizontalGradient(listOf(RC.Bg.copy(alpha = 0f), RC.Bg), startX = pl - 24.dp.toPx(), endX = pl), Offset(pl - 24.dp.toPx(), vidTop), Size(w - pl + 24.dp.toPx(), vidH))
                drawRoundRect(RC.TextPrimary, Offset(pl, vidTop + (vidH - pw) / 2), Size(pw, pw), CornerRadius(8.dp.toPx()))
                val c = Offset(pl + pw / 2, vidTop + vidH / 2)
                val arm = pw * 0.24f
                drawLine(RC.Bg, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), 2.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(RC.Bg, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
        }

        // --- Playhead.
        drawLine(RC.TextPrimary, Offset(center, (RULER_H.toPx() * k) - 2.dp.toPx()), Offset(center, size.height), 2.dp.toPx())
        drawCircle(RC.TextPrimary, 4.5.dp.toPx(), Offset(center, (RULER_H.toPx() * k) - 2.dp.toPx()))

        // --- A clip being carried: every clip shrinks to a tile in play order, the others make room
        // where it would land, and the carried one follows the finger.
        val carry = rdrag
        val ordered = state.project?.orderedClips().orEmpty()
        if (carry != null && ordered.size > 1) {
            val (clip, fx, fy) = carry
            val n = ordered.size
            val tw = reorderTileW(w, n, this.density)
            val x0 = (w - tw * n) / 2f
            val from = ordered.indexOfFirst { it.startMs == clip.startMs }
            val to = reorderSlot(w, n, fx, tw)
            val top = vidTop - 4.dp.toPx()
            val th = vidH + 8.dp.toPx()
            drawRect(RC.Bg.copy(alpha = 0.94f * liftAnim), Offset(0f, top - 4.dp.toPx()), Size(w, th + 8.dp.toPx()))
            fun tile(c: com.reelcap.app.data.Segment, x: Float, y: Float, lifted: Boolean) {
                val inset = if (lifted) 0f else 3.dp.toPx()
                val l = x + 2.dp.toPx()
                val tileW = tw - 4.dp.toPx()
                val box = RoundRect(l, y + inset, l + tileW, y + th - inset, CornerRadius(r))
                if (lifted) {
                    // A soft shadow under the lifted clip.
                    for (i in 1..4) {
                        val g = i * 2.dp.toPx()
                        drawRoundRect(Color.Black.copy(alpha = 0.07f), Offset(box.left - g / 2, box.top + g), Size(box.width + g, box.height + g / 2), CornerRadius(r + g))
                    }
                }
                clipPath(Path().apply { addRoundRect(box) }) {
                    drawRect(RC.SurfaceRaised, Offset(box.left, box.top), Size(box.width, box.height))
                    if (filmstrip.isNotEmpty()) {
                        val img = nearestFrame(filmstrip, (c.startMs + c.endMs) / 2).second
                        val srcW = (img.height * box.width / box.height).roundToInt().coerceIn(1, img.width)
                        drawImage(
                            img,
                            srcOffset = IntOffset((img.width - srcW) / 2, 0),
                            srcSize = IntSize(srcW, img.height),
                            dstOffset = IntOffset(box.left.roundToInt(), box.top.roundToInt()),
                            dstSize = IntSize(box.width.roundToInt(), box.height.roundToInt()),
                        )
                    }
                    val len = map.rangeOf(c.startMs, c.endMs)?.let { it.second - it.first } ?: c.durationMs
                    val txt = textMeasurer.measure(String.format(java.util.Locale.US, "%.1fs", len / 1000f), labelStyle.copy(color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold))
                    drawRect(Color.Black.copy(alpha = 0.5f), Offset(box.left, box.bottom - txt.size.height - 2.dp.toPx()), Size(box.width, txt.size.height + 2.dp.toPx()))
                    drawText(txt, topLeft = Offset(box.left + (box.width - txt.size.width) / 2, box.bottom - txt.size.height - 1.dp.toPx()))
                }
                drawRoundRect(if (lifted) Color.White else RC.Border, Offset(box.left, box.top), Size(box.width, box.height), CornerRadius(r), style = Stroke(if (lifted) 2.5.dp.toPx() else 1.dp.toPx()))
            }
            // The others glide apart to open a gap where the clip would land.
            val ta = slotAnim.value.takeIf { it >= 0f } ?: to.toFloat()
            drawRoundRect(RC.Accent.copy(alpha = 0.16f), Offset(x0 + ta * tw + 2.dp.toPx(), top), Size(tw - 4.dp.toPx(), th), CornerRadius(r))
            drawRoundRect(RC.Accent.copy(alpha = 0.7f), Offset(x0 + ta * tw + 2.dp.toPx(), top), Size(tw - 4.dp.toPx(), th), CornerRadius(r), style = Stroke(1.5.dp.toPx()))
            var k2 = 0
            ordered.forEachIndexed { i, c ->
                if (i == from) return@forEachIndexed
                val shift = (k2 + 1 - ta).coerceIn(0f, 1f)
                tile(c, x0 + (k2 + shift) * tw, top, lifted = false)
                k2++
            }
            if (from >= 0) {
                // The carried clip floats under the finger, a little bigger, free to move up and down too.
                val sc = 1f + 0.14f * liftAnim
                val cx = fx.coerceIn(tw / 2, w - tw / 2)
                val cy = (fy - th / 2).coerceIn(0f, (size.height - th).coerceAtLeast(0f))
                withTransform({ scale(sc, sc, Offset(cx, cy + th / 2)) }) {
                    tile(clip, cx - tw / 2, cy, lifted = true)
                }
            }
        }
    }
}

/**
 * The cuts between the user's clips that get a button, as the SOURCE start of the clip that comes in and its x. The picked
 * clip's own edges are left to its handles, and a button that would touch the one before it is left out.
 */
private fun joints(s: EditorState, xOf: (Long) -> Float, apart: Float): List<Pair<Long, Float>> {
    val clips = s.project?.orderedClips() ?: return emptyList()
    if (clips.size < 2) return emptyList()
    var last = Float.NEGATIVE_INFINITY
    return clips.zipWithNext().mapNotNull { (a, b) ->
        val sel = s.selectedClip?.startMs
        if (sel == a.startMs || sel == b.startMs) return@mapNotNull null
        val x = xOf(s.timeMap.rangeOf(b.startMs, b.endMs)?.first ?: return@mapNotNull null)
        if (x - last < apart) null else { last = x; b.startMs to x }
    }
}

/** Width of one clip tile while a clip is carried: up to 64dp, smaller when there are many clips. */
private fun reorderTileW(width: Float, n: Int, density: Float): Float =
    minOf(64f * density, (width - 24f * density) / n.coerceAtLeast(1))

/** Which place (0 until [n]) a clip carried at finger [x] would land in. */
private fun reorderSlot(width: Float, n: Int, x: Float, tileW: Float): Int {
    val x0 = (width - tileW * n) / 2f
    return ((x - x0) / tileW).toInt().coerceIn(0, n - 1)
}

private fun nearestFrame(frames: List<Pair<Long, ImageBitmap>>, src: Long): Pair<Long, ImageBitmap> {
    var lo = 0
    var hi = frames.lastIndex
    while (lo < hi) {
        val mid = (lo + hi + 1) ushr 1
        if (frames[mid].first <= src) lo = mid else hi = mid - 1
    }
    return frames[lo]
}

/** "2x", "0.5x", "1.25x". */
fun formatSpeed(speed: Float): String {
    val s = "%.2f".format(java.util.Locale.US, speed).trimEnd('0').trimEnd('.')
    return "${s}x"
}

/** Like coerceIn, but keeps [keep] when the range is empty (an item too short or too close to the end to move). */
private fun Long.clampOr(min: Long, max: Long, keep: Long): Long = if (min > max) keep else coerceIn(min, max)

/** What a finger did in place of resting: let go ([up]), or moved by [dx] (also 0, when a second finger came). [at]: when. */
private class FingerMove(val up: Boolean, val dx: Float, val at: Long)

/**
 * Waits as long as a long press takes. Null: the finger rested, so it is one. A busy phone reports what the finger did only after the
 * time is up, and a quick swipe then looked like a long press and picked a clip up. So what comes in just after counts by its own time.
 */
private suspend fun AwaitPointerEventScope.insteadOfLongPress(down: PointerInputChange, slop: Float): FingerMove? {
    val limit = viewConfiguration.longPressTimeoutMillis
    withTimeoutOrNull(limit) { nextFingerMove(down, slop) }?.let { return it }
    repeat(2) {
        withTimeoutOrNull(24) { nextFingerMove(down, slop) }?.let { late ->
            return late.takeIf { it.up || it.dx == 0f || it.at - down.uptimeMillis < limit }
        }
    }
    return null
}

private suspend fun AwaitPointerEventScope.nextFingerMove(down: PointerInputChange, slop: Float): FingerMove {
    while (true) {
        val e = awaitPointerEvent()
        val c = e.changes.firstOrNull { it.id == down.id } ?: e.changes.first()
        when {
            e.changes.none { it.pressed } -> return FingerMove(true, 0f, c.uptimeMillis)
            e.changes.count { it.pressed } > 1 -> return FingerMove(false, 0f, c.uptimeMillis)
            (c.position - down.position).getDistance() > slop -> return FingerMove(false, c.position.x - down.position.x, c.uptimeMillis)
        }
    }
}
