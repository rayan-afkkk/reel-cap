package com.reelcap.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.CanvasPainter
import com.reelcap.app.caption.FramePlan
import com.reelcap.app.data.Framing
import com.reelcap.app.data.Project
import com.reelcap.app.data.VideoPose
import com.reelcap.app.data.activeAt
import com.reelcap.app.render.FrameBackground.Companion.follow
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What a finger on the video does besides moving pop-ups and captions. */
internal enum class PreviewTouch {
    /** A tap lets go of what is picked. */
    USUAL,
    /** A tool is working on the picked clip, so a tap leaves it picked. */
    KEEP,
    /** The Crop tool: the clip itself moves. */
    CLIP,
}

/** The reel as it will be exported, frame for frame: the video in its frame, then B-roll, then captions and graphics. */
@Composable
internal fun EditorPreview(
    vm: EditorViewModel,
    project: Project,
    state: EditorState,
    positionMs: () -> Long,
    maxW: Dp,
    maxH: Dp,
    touch: PreviewTouch,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    val frameAspect = project.frameAspect
    val videoAspect = project.videoAspect
    // The frame as large as fits in the room there is, and the video covering it.
    val (fw, fh) = if (maxW / maxH > frameAspect) (maxH * frameAspect) to maxH else maxW to (maxW / frameAspect)
    val (cw, ch) = Framing.cover(videoAspect, frameAspect)
    val guides by vm.guides.collectAsStateWithLifecycle()
    val snapHaptic = rememberHaptic()
    LaunchedEffect(vm) { vm.snaps.collect { if (it > 0) snapHaptic.tick() } }
    val touchNow by rememberUpdatedState(touch)
    val tapNow by rememberUpdatedState(onTap)
    val doubleNow by rememberUpdatedState(onDoubleTap)

    val tracked = remember(project.effects.follow, project.track, project.export.frame) { com.reelcap.app.caption.followPathFor(project) }
    val plan = remember(project.looks, project.canvas, project.export.frame, project.effects, project.displayWidth, project.displayHeight, tracked) { FramePlan(project, tracked) }
    val effects = remember(plan) { FramePlan.effects(project) }
    val map by rememberUpdatedState(state.timeMap)
    val poster = remember(vm) { vm.thumb().takeIf { it.exists() } }

    Box(
        Modifier.size(fw, fh).shadow(18.dp, SmoothCorners(14.dp)).clip(SmoothCorners(14.dp)).background(Color.Black)
            .pointerInput(vm) { previewGestures(vm, { touchNow }, { tapNow() }, { doubleNow() }) },
        contentAlignment = Alignment.Center,
    ) {
        val liveGrade by vm.liveGrade.collectAsStateWithLifecycle()
        val grade = liveGrade ?: project.grade
        val gradeMatrix = remember(grade) { if (grade.isIdentity) null else com.reelcap.app.render.ColorMath.forAndroid(com.reelcap.app.render.ColorMath.matrix(grade)) }
        val gradeEffect = remember(gradeMatrix) { gradeMatrix?.let(::colorEffect) }
        val cam = remember { Camera() }
        Box(
            Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                state.timeline.camera(positionMs(), cam)
                scaleX = cam.scale; scaleY = cam.scale
                translationX = cam.dx * size.width; translationY = cam.dy * size.height
                rotationZ = cam.rotation
                transformOrigin = TransformOrigin(0.5f, 0.4f)
                renderEffect = gradeEffect
            }.then(
                // Before Android 12 there is no RenderEffect: tint the frame through a filtered layer instead.
                if (gradeMatrix != null && gradeEffect == null) Modifier.drawWithContent {
                    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix(gradeMatrix)) }
                    drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), paint) }
                    drawContent()
                    drawIntoCanvas { it.restore() }
                } else Modifier
            ),
            contentAlignment = Alignment.Center,
        ) {
            val pose = remember { VideoPose() }
            Box(
                Modifier.requiredSize(fw * cw, fh * ch).graphicsLayer {
                    plan.pose(map.toSource(positionMs()), pose)
                    scaleX = if (pose.flip) -pose.scale else pose.scale
                    scaleY = pose.scale
                    rotationZ = pose.rotation
                    translationX = pose.x * fw.toPx()
                    translationY = pose.y * fh.toPx()
                },
            ) {
                // The thumbnail lies under the video, which covers it once it draws: opening never shows a black box.
                if (poster != null) coil.compose.AsyncImage(poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                PlayerSurface(player = vm.player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
            }
        }
        // What shows where the video doesn't reach. The colour look doesn't touch it, in the export neither.
        if (plan.mayLeaveGaps) {
            val painter by produceState<CanvasPainter?>(null, poster) {
                value = withContext(Dispatchers.IO) { CanvasPainter(poster?.let { f -> runCatching { android.graphics.BitmapFactory.decodeFile(f.absolutePath) }.getOrNull() }) }
            }
            val pose = remember { VideoPose() }
            val bgCam = remember { Camera() }
            Canvas(Modifier.fillMaxSize().clipToBounds()) {
                val t = positionMs()
                val brush = painter
                if (brush == null || map.onCard(t)) return@Canvas
                plan.pose(map.toSource(t), pose)
                state.timeline.camera(t, bgCam)
                val w = size.width.toInt()
                val h = size.height.toInt()
                drawIntoCanvas { c ->
                    val canvas = c.nativeCanvas
                    canvas.save()
                    canvas.follow(bgCam, w, h)
                    brush.draw(canvas, w, h, pose, plan.videoAspect, project.canvas)
                    canvas.restore()
                }
            }
        }
        BRollLayer(vm, state, positionMs, fw, fh)
        val outline = remember { VideoPose() }
        val gradeFilter = remember(gradeMatrix) { gradeMatrix?.let { android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(it)) } }
        Canvas(Modifier.fillMaxSize()) {
            val at = positionMs()
            drawIntoCanvas { c ->
                vm.renderer.draw(
                    c.nativeCanvas, size.width.toInt(), size.height.toInt(), at, state.timeline, project.style, effects, vm::pictureFor,
                    personOf = {
                        // Drawn again when the frame that was missing is there.
                        vm.cutouts.ticks.intValue
                        val ms = map.toSource(at)
                        vm.cutouts.at(ms)?.let { com.reelcap.app.caption.SpeakerCut(it.bitmap, it.box, it.body, it.aspect, project.lookAt(ms)?.flip == true, gradeFilter) }
                    },
                )
            }
            if (touch == PreviewTouch.CLIP) {
                plan.pose(map.toSource(positionMs()), outline)
                drawClipEdge(Framing.corners(outline, videoAspect, size.width, size.height))
            }
            // CapCut-style selection frame around the selected graphic, with a resize/rotate handle.
            val box = state.selectedGraphicId?.let { id -> vm.renderer.graphicBoxes.firstOrNull { it.id == id } }
            if (box != null) {
                // A scene fills the frame: an edge around it is enough, there's nothing to resize.
                if (project.graphics.any { it.id == box.id && it.wholeFrame }) drawRoundRect(
                    RC.Accent, Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), CornerRadius(13.dp.toPx()), style = Stroke(2.dp.toPx()),
                ) else drawSelection(box)
            }
            // The caption being worked on gets a light frame (selected, or the Position tool is open).
            val cap = vm.renderer.lastCaptionBox
            if (cap != null && touch != PreviewTouch.CLIP && (cap.groupId == state.selectedGroupId || guides != null)) drawCaptionFrame(cap)
        }
        guides?.let { PlacementGuides(it) }
        if (project.groups.isEmpty() && touch != PreviewTouch.CLIP) {
            Text(
                "No speech found. Add captions from the Captions tool.",
                style = RCType.Meta, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).clip(RCShapes.Pill).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** The edge of the clip being cropped, wherever it is in the frame, or outside it. */
private fun DrawScope.drawClipEdge(c: FloatArray) {
    val path = Path().apply {
        moveTo(c[0], c[1]); lineTo(c[2], c[3]); lineTo(c[4], c[5]); lineTo(c[6], c[7]); close()
    }
    drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(4.dp.toPx()))
    drawPath(path, RC.Accent, style = Stroke(2.dp.toPx()))
    // Thirds, to line things up by.
    val line = Color.White.copy(alpha = 0.35f)
    for (i in 1..2) {
        drawLine(line, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1f)
        drawLine(line, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1f)
    }
}

/** B-roll over the main video: a muted second player for clips, an image with a slow push-in for photos. */
@Composable
private fun BRollLayer(vm: EditorViewModel, state: EditorState, positionMs: () -> Long, fw: Dp, fh: Dp) {
    // Only recompose when the B-roll on screen changes, not on every frame of playback.
    val brolls by rememberUpdatedState(state.brolls)
    val active by remember { derivedStateOf { brolls.activeAt(positionMs()) } }
    var lastVideo by remember { mutableStateOf<com.reelcap.app.data.BRoll?>(null) }
    active?.b?.takeIf { it.kind == com.reelcap.app.data.BRollKind.VIDEO }?.let { lastVideo = it }
    val vb = lastVideo
    val (bw, bh) = if (vb != null && vb.width > 0 && vb.height > 0) {
        val a = vb.width.toFloat() / vb.height
        if (a > fw / fh) (fh * a) to fh else fw to (fw / a)
    } else fw to fh
    Box(Modifier.size(fw, fh).clipToBounds(), contentAlignment = Alignment.Center) {
        if (vb != null) {
            PlayerSurface(
                player = vm.brollPlayer,
                modifier = Modifier.requiredSize(bw, bh).graphicsLayer {
                    val cur = active?.takeIf { it.b.kind == com.reelcap.app.data.BRollKind.VIDEO }
                    val now = positionMs()
                    alpha = cur?.alpha(now) ?: 0f
                    if (cur != null) {
                        scaleX = cur.scale(now); scaleY = scaleX
                        translationX = cur.offsetX(now) * fw.toPx()
                    }
                },
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            )
        }
        val still = active?.takeIf { it.b.kind == com.reelcap.app.data.BRollKind.IMAGE }
        if (still != null) {
            val img by produceState<ImageBitmap?>(null, still.id) { value = vm.brollImage(still.b) }
            img?.let {
                Image(
                    it, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val now = positionMs()
                        alpha = still.alpha(now)
                        scaleX = still.scale(now); scaleY = scaleX
                        translationX = still.offsetX(now) * size.width
                    },
                )
            }
        }
    }
}


/** A soft rounded frame around the caption being moved or selected. */
private fun DrawScope.drawCaptionFrame(b: com.reelcap.app.caption.CaptionBox) {
    val tl = Offset(b.left, b.top)
    val sz = Size(b.right - b.left, b.bottom - b.top)
    val r = CornerRadius(10.dp.toPx())
    drawRoundRect(Color.Black.copy(alpha = 0.3f), tl, sz, r, style = Stroke(3.dp.toPx()))
    drawRoundRect(Color.White, tl, sz, r, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))))
}

/**
 * While a caption is dragged: snap lines, and the areas that TikTok, Reels and Shorts cover with their
 * own buttons and text (keep captions out of them).
 */
@Composable
private fun PlacementGuides(g: PlaceGuides) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Canvas(Modifier.fillMaxSize()) {
        if (g.showSafe) {
            val shade = Color.Black.copy(alpha = 0.32f)
            // Top bar, bottom caption/description area, right-hand buttons.
            drawRect(shade, size = Size(size.width, size.height * 0.1f))
            drawRect(shade, topLeft = Offset(0f, size.height * 0.82f), size = Size(size.width, size.height * 0.18f))
            drawRect(shade, topLeft = Offset(size.width * 0.86f, size.height * 0.38f), size = Size(size.width * 0.14f, size.height * 0.44f))
            val edge = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            drawRect(Color.White.copy(alpha = 0.5f), Offset(0f, size.height * 0.1f), Size(size.width * 0.86f, size.height * 0.72f), style = edge)
        }
        val line = Color(0xFFFFC94A)
        val xs = g.xs + if (g.centerX) listOf(0.5f) else emptyList()
        val ys = g.ys + listOfNotNull(g.lineY)
        xs.distinct().forEach { x -> drawLine(line, Offset(size.width * x, 0f), Offset(size.width * x, size.height), 1.5.dp.toPx()) }
        ys.distinct().forEach { y -> drawLine(line, Offset(0f, size.height * y), Offset(size.width, size.height * y), 1.5.dp.toPx()) }
    }
    g.label?.let {
        Text(
            it,
            style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = Color.White,
            modifier = Modifier.padding(top = if (g.showSafe) 36.dp else 10.dp).clip(RCShapes.Pill)
                .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
    if (g.showSafe) Text(
        "Keep captions out of the shaded areas, where apps put their buttons",
        style = RCType.NavLabel.copy(fontSize = 10.sp), color = Color.White,
        modifier = Modifier.padding(top = 10.dp).clip(RCShapes.Pill).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Dashed frame + corner handles around a selected graphic; the bottom-right handle resizes and rotates. */
private fun DrawScope.drawSelection(box: com.reelcap.app.caption.GraphicBox) {
    val pad = 3.dp.toPx() / box.scale
    val r = box.rect
    val corners = listOf(
        box.toScreen(r.left - pad, r.top - pad), box.toScreen(r.right + pad, r.top - pad),
        box.toScreen(r.right + pad, r.bottom + pad), box.toScreen(r.left - pad, r.bottom + pad),
    ).map { Offset(it.first, it.second) }
    val path = Path().apply {
        moveTo(corners[0].x, corners[0].y); corners.drop(1).forEach { lineTo(it.x, it.y) }; close()
    }
    drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(3.dp.toPx()))
    drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
    corners.take(3).forEach { c ->
        drawCircle(Color.White, 4.5.dp.toPx(), c)
        drawCircle(Color.Black.copy(alpha = 0.25f), 4.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
    }
    val h = corners[2]
    drawCircle(Color.White, 12.dp.toPx(), h)
    drawCircle(RC.Accent, 10.dp.toPx(), h)
    // Two little arcs = "rotate / resize".
    val rr = 5.dp.toPx()
    drawArc(Color.White, 200f, 120f, false, Offset(h.x - rr, h.y - rr), Size(rr * 2, rr * 2), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
    drawArc(Color.White, 20f, 120f, false, Offset(h.x - rr, h.y - rr), Size(rr * 2, rr * 2), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
}

/**
 * Preview touch handling. Tap a graphic to select it; drag it to move; pinch and twist (or drag the
 * corner handle) to resize and rotate. Tapping empty video clears the selection, or plays/pauses.
 */
private suspend fun PointerInputScope.previewGestures(
    vm: EditorViewModel,
    touch: () -> PreviewTouch,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    var lastTap = 0L
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val st = vm.state.value
        // The Crop tool is open: the fingers move the clip itself.
        val clip = if (touch() == PreviewTouch.CLIP) vm.workingClip() else null
        if (clip != null) { frameClip(vm, clip, onTap); return@awaitEachGesture }
        val boxes = vm.renderer.graphicBoxes
        val selId = st.selectedGraphicId
        val slop = 12.dp.toPx()
        // A full-screen scene or picture can be tapped, but not dragged or resized.
        fun whole(b: com.reelcap.app.caption.GraphicBox?) = b != null && st.project?.graphics?.any { it.id == b.id && it.wholeFrame } == true
        val held = boxes.firstOrNull { it.id == selId }
        val handleAt = held?.takeIf { !whole(it) }?.let { b -> b.toScreen(b.rect.right, b.rect.bottom) }
        val onHandle = handleAt != null && kotlin.math.hypot(down.position.x - handleAt.first, down.position.y - handleAt.second) < 26.dp.toPx()
        val under = boxes.filter { it.contains(down.position.x, down.position.y, slop) }
        // The picked one keeps the finger, then whatever lies on top. Captions lie over pictures.
        val onCaption = vm.renderer.lastCaptionBox?.contains(down.position.x, down.position.y, slop) == true
        val hit = when {
            onHandle || (held in under && !whole(held)) -> held
            else -> under.firstOrNull { b -> !onCaption || st.project?.graphics?.any { it.id == b.id && it.isPicture } != true }
        }
        val box = hit ?: held
        val scene = whole(box)
        val onGraphic = hit != null
        // Pinching anywhere works once a graphic is selected and on screen.
        val target = when {
            scene -> null
            onGraphic -> box!!.id
            selId != null && box?.id == selId -> selId
            else -> null
        }
        // Captions: drag to move (every caption, or just this one), pinch to resize.
        val capBox = vm.renderer.lastCaptionBox
        if (target == null && capBox != null && capBox.contains(down.position.x, down.position.y, slop)) {
            dragCaption(vm, capBox, onDoubleTap)
            return@awaitEachGesture
        }
        val g0 = target?.let { id -> st.project?.graphics?.firstOrNull { it.id == id } }
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        var x = (box?.cx ?: 0f) / w
        var y = (box?.cy ?: 0f) / h
        var scale = (g0?.scale ?: 1f) * (box?.fit ?: 1f) // carry on from the size on screen
        var rot = g0?.rotation ?: 0f
        val c0x = box?.cx ?: 0f
        val c0y = box?.cy ?: 0f
        val d0 = kotlin.math.hypot(down.position.x - c0x, down.position.y - c0y).coerceAtLeast(1f)
        val a0 = kotlin.math.atan2(down.position.y - c0y, down.position.x - c0x)
        var travel = 0f
        var moved = false
        var multi = false
        // Sticky snapping: centre lines, safe-area edges, straight angles and the original size.
        val magX = Magnet(); val magY = Magnet(); val magRot = Magnet(); val magScale = Magnet()
        var turned = false
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size > 1) multi = true
            val pan = event.calculatePan()
            travel += kotlin.math.hypot(pan.x, pan.y)
            if (!moved && (travel > viewConfiguration.touchSlop || multi)) {
                moved = true
                if (target != null) {
                    vm.pause()
                    if (vm.state.value.selectedGraphicId != target) vm.selectGraphic(target)
                }
            }
            if (moved && target != null && g0 != null) {
                if (onHandle && pressed.size == 1) {
                    val p = pressed[0].position
                    val cx = x * w; val cy = y * h
                    val d = kotlin.math.hypot(p.x - cx, p.y - cy)
                    val a = kotlin.math.atan2(p.y - cy, p.x - cx)
                    scale = (g0.scale * d / d0).coerceIn(0.3f, 4f)
                    rot = g0.rotation + Math.toDegrees((a - a0).toDouble()).toFloat()
                    turned = true
                } else {
                    x += pan.x / w
                    y += pan.y / h
                    scale = (scale * event.calculateZoom()).coerceIn(0.3f, 4f)
                    rot += event.calculateRotation()
                    if (pressed.size > 1) turned = true
                }
                val shownScale = magScale.pull(scale, Snaps.scales)
                val shownRot = magRot.pull(Snaps.angle(rot), Snaps.angles)
                // Edges line up only while the graphic is straight (its box is then its real outline).
                val straight = kotlin.math.abs(Snaps.angle(shownRot)) < 0.5f
                val b = box
                // The box was measured at the size the gesture started with; scale it to the new size.
                val k = if (b != null) b.scale * shownScale / g0.scale.coerceAtLeast(0.01f) else shownScale
                val (l, rgt, t, btm) = if (b != null && straight) listOf(
                    (b.rect.left - b.cx) * k / w, (b.rect.right - b.cx) * k / w,
                    (b.rect.top - b.cy) * k / h, (b.rect.bottom - b.cy) * k / h,
                ) else listOf(0f, 0f, 0f, 0f)
                val tx = if (straight) Snaps.xs(l, rgt) else Snaps.xs(0f, 0f).take(1)
                val ty = if (straight) Snaps.ys(t, btm) else Snaps.ys(0f, 0f).take(1)
                val fx = magX.pull(x, tx).coerceIn(0.03f, 0.97f)
                val fy = magY.pull(y, ty).coerceIn(0.03f, 0.97f)
                if (magX.justSnapped || magY.justSnapped || magRot.justSnapped || magScale.justSnapped) vm.snapTick()
                vm.showGuides(
                    PlaceGuides(
                        centerX = false, lineY = null, showSafe = false,
                        xs = listOfNotNull(Snaps.lineX(magX.held)), ys = listOfNotNull(Snaps.lineY(magY.held)),
                        label = if (turned) "${(shownScale * 100).roundToInt()}%  ·  ${Snaps.angle(shownRot).roundToInt()}°" else null,
                    ),
                )
                vm.transformGraphicLive(target) { it.copy(x = fx, y = fy, scale = shownScale, rotation = shownRot) }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })

        if (moved) {
            vm.endGuides()
            if (target != null) vm.commitGraphicTransform()
        } else {
            val now = System.currentTimeMillis()
            when {
                scene && selId == box!!.id -> vm.clearSelection()
                onGraphic -> vm.selectGraphic(box!!.id)
                st.anySelected && touch() != PreviewTouch.KEEP -> vm.clearSelection()
                now - lastTap < 300 -> { lastTap = 0; onDoubleTap() }
                else -> { lastTap = now; onTap() }
            }
        }
    }
}

private val ClipCentre = listOf(SnapTarget(0f, 0.018f, "c"))
private val ClipTurns = listOf(-180f, -90f, 0f, 90f, 180f).map { SnapTarget(it, 3f, "a$it") }
private val ClipSizes = listOf(SnapTarget(1f, 0.04f, "s1"))

/** Moves, resizes and turns [clip] inside the frame. It sticks to the middle, to straight angles and to its own size. */
private suspend fun AwaitPointerEventScope.frameClip(vm: EditorViewModel, clip: com.reelcap.app.data.Segment, onTap: () -> Unit) {
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val look = vm.state.value.project?.lookAt((clip.startMs + clip.endMs) / 2)
    var x = look?.x ?: 0f
    var y = look?.y ?: 0f
    var zoom = look?.zoom ?: 1f
    var rot = look?.rotation ?: 0f
    val magX = Magnet(); val magY = Magnet(); val magRot = Magnet(); val magZoom = Magnet()
    var travel = 0f
    var moved = false
    var two = false
    do {
        val event = awaitPointerEvent()
        val pan = event.calculatePan()
        travel += kotlin.math.hypot(pan.x, pan.y)
        if (event.changes.count { it.pressed } > 1) two = true
        if (!moved && (travel > viewConfiguration.touchSlop || two)) { moved = true; vm.pause() }
        if (!moved) continue
        val z = event.calculateZoom()
        // Grows from between the fingers, not from the middle of the clip.
        val c = event.calculateCentroid(useCurrent = false)
        if (z != 1f && c != Offset.Unspecified) {
            val ox = c.x / w - 0.5f
            val oy = c.y / h - 0.5f
            x = ox + (x - ox) * z
            y = oy + (y - oy) * z
        }
        x = (x + pan.x / w).coerceIn(-1.5f, 1.5f)
        y = (y + pan.y / h).coerceIn(-1.5f, 1.5f)
        zoom = (zoom * z).coerceIn(com.reelcap.app.data.ClipLook.MIN_ZOOM, com.reelcap.app.data.ClipLook.MAX_ZOOM)
        rot += event.calculateRotation()
        val sx = magX.pull(x, ClipCentre)
        val sy = magY.pull(y, ClipCentre)
        val sz = magZoom.pull(zoom, ClipSizes)
        val sr = magRot.pull(Snaps.angle(rot), ClipTurns)
        if (magX.justSnapped || magY.justSnapped || magZoom.justSnapped || magRot.justSnapped) vm.snapTick()
        vm.showGuides(
            PlaceGuides(
                centerX = false, lineY = null, showSafe = false,
                xs = if (magX.held != null) listOf(0.5f) else emptyList(), ys = if (magY.held != null) listOf(0.5f) else emptyList(),
                label = if (two) "${(sz * 100).roundToInt()}%  ·  ${sr.roundToInt()}°" else null,
            ),
        )
        vm.frameLive(clip) { it.copy(x = sx, y = sy, zoom = sz, rotation = sr) }
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
    if (moved) { vm.endGuides(); vm.commitLive() } else onTap()
}

/** Snap lines for captions: centred across, and the three classic heights. */
private val SnapYs = floatArrayOf(0.22f, 0.5f, 0.72f)
private const val SNAP = 0.018f

/**
 * Moves captions on the preview. With "All captions" every caption moves together; with "This caption"
 * only the one under the finger. Pinch resizes. Snaps to the centre line and the classic heights.
 */
private suspend fun AwaitPointerEventScope.dragCaption(
    vm: EditorViewModel,
    box: com.reelcap.app.caption.CaptionBox,
    onDoubleTap: () -> Unit,
) {
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val scope = vm.placeScope.value
    val groupId = box.groupId
    val start = vm.placeOf(if (scope == PlaceScope.ONE) groupId else null)
    // The finger moves the caption's centre; keep the offset between them.
    var x = start.x
    var y = start.y
    var scale = start.scale
    var travel = 0f
    var moved = false
    val magX = Magnet()
    val magY = Magnet()
    val capXs = listOf(SnapTarget(0.5f, SNAP, "cx"))
    val capYs = SnapYs.map { SnapTarget(it, SNAP, "y$it") }
    do {
        val event = awaitPointerEvent()
        val pan = event.calculatePan()
        travel += kotlin.math.hypot(pan.x, pan.y)
        val multi = event.changes.count { it.pressed } > 1
        if (!moved && (travel > viewConfiguration.touchSlop || multi)) {
            moved = true
            vm.pause()
            if (scope == PlaceScope.ONE) vm.select(groupId)
        }
        if (moved) {
            x += pan.x / w
            y += pan.y / h
            scale = (scale * event.calculateZoom()).coerceIn(com.reelcap.app.data.CaptionPlace.MIN_SCALE, com.reelcap.app.data.CaptionPlace.MAX_SCALE)
            val sx = magX.pull(x, capXs)
            val sy = magY.pull(y, capYs)
            if (magX.justSnapped || magY.justSnapped) vm.snapTick()
            vm.showGuides(PlaceGuides(centerX = magX.held != null, lineY = magY.held?.at, showSafe = true))
            vm.placeLive(scope, groupId, com.reelcap.app.data.CaptionPlace(sx, sy, scale))
            event.changes.forEach { it.consume() }
        }
    } while (event.changes.any { it.pressed })
    vm.endGuides()
    if (moved) vm.commitLive()
    else {
        // A tap on a caption selects it; a second tap opens its text.
        if (vm.state.value.selectedGroupId == groupId) onDoubleTap() else vm.select(groupId)
    }
}

private fun colorEffect(m: FloatArray): androidx.compose.ui.graphics.RenderEffect? =
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(m)).asComposeRenderEffect()
    } else null
