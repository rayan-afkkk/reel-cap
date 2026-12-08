package com.reelcap.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.components.glass
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.reelcap.app.data.Project
import com.reelcap.app.data.activeAt
import com.reelcap.app.ui.components.BackButton
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.TextInputDialog
import com.reelcap.app.ui.components.bottomLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.topLine
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.style.CaptionStyleSheet
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

private val SheetTop = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

private enum class Panel(val label: String, val icon: LucideIcon) {
    Captions("Captions", Lucide.Captions),
    Style("Style", Lucide.Palette),
    Graphics("Graphics", Lucide.ChartColumn),
    BRoll("B-roll", Lucide.Film),
    Zoom("Zoom", Lucide.ZoomIn),
    Trim("Trim", Lucide.Scissors),
    Effects("Effects", Lucide.Sparkles),
}

@Composable
fun EditorScreen(onBack: () -> Unit, onExport: (String) -> Unit, vm: EditorViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val waveform by vm.waveform.collectAsStateWithLifecycle()
    val filmstrip by vm.filmstrip.collectAsStateWithLifecycle()
    val brollThumbs by vm.brollThumbs.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val haptic = rememberHaptic()
    val context = androidx.compose.ui.platform.LocalContext.current
    val pickBRoll = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) vm.addBRoll(uri) }
    val addBRoll = {
        vm.pause()
        pickBRoll.launch(
            androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
    }
    LaunchedEffect(vm) {
        com.reelcap.app.ui.navigation.DebugNav.broll.collect { uri ->
            if (uri != null) { com.reelcap.app.ui.navigation.DebugNav.broll.value = null; vm.addBRoll(uri) }
        }
    }
    LaunchedEffect(vm) {
        com.reelcap.app.ui.navigation.DebugNav.clearSelection.collect { c ->
            if (c) { com.reelcap.app.ui.navigation.DebugNav.clearSelection.value = false; vm.clearSelection() }
        }
    }
    LaunchedEffect(vm) {
        com.reelcap.app.ui.navigation.DebugNav.graphic.collect { i ->
            if (i != null) {
                val p = vm.state.first { it.project != null }.project!!
                com.reelcap.app.ui.navigation.DebugNav.graphic.value = null
                android.util.Log.i("ReelCapGraphics", "graphics=" + p.graphics.joinToString { "${it.type}@${it.atMs} ${it.fromValue}->${it.value} '${it.label}'" })
                p.graphics.getOrNull(i)?.let { vm.selectGraphic(it.id); vm.previewGraphic(it) }
            }
        }
    }
    LaunchedEffect(vm) {
        com.reelcap.app.ui.navigation.DebugNav.autoBroll.collect { uris ->
            if (uris != null) { com.reelcap.app.ui.navigation.DebugNav.autoBroll.value = null; vm.autoBRoll(uris) }
        }
    }
    val pickMany = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(12),
    ) { uris -> if (uris.isNotEmpty()) vm.autoBRoll(uris) }
    val autoBRoll = {
        vm.pause()
        pickMany.launch(
            androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo),
        )
    }
    LaunchedEffect(message) {
        message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); vm.clearMessage() }
    }

    var position by remember { mutableLongStateOf(0L) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(vm) {
        while (true) withFrameMillis {
            position = vm.editedPosition()
            vm.syncBRoll(position)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.pause(); vm.flush() }

    val leave = { vm.pause(); vm.flush(); onBack() }
    BackHandler(onBack = leave)

    val project = state.project
    val dockMax = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.52f).dp
    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        com.reelcap.app.ui.components.BlurredBackdrop(remember(vm) { vm.thumb().takeIf { it.exists() } }, Modifier.fillMaxSize(), veil = 0.22f)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // ------------------------------------------------------------ glass top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).glass(CircleShape).pressScale(scaleTo = 0.9f, onClick = leave),
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.X, "Close", size = 20.dp) }
                Column(
                    Modifier.weight(1f).fillMaxHeight().glass(RCShapes.Pill).pressScale(enabled = project != null) { renaming = true }.padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(project?.name ?: "", style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (state.saving) "Saving…" else "Saved", style = RCType.NavLabel.copy(fontSize = 11.sp), color = RC.TextSecondary)
                }
                Text(
                    "Export",
                    style = RCType.Button.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = RC.OnInk,
                    modifier = Modifier.shadow(10.dp, RCShapes.Pill, ambientColor = RC.Accent, spotColor = RC.Accent).clip(RCShapes.Pill).background(RC.Accent)
                        .pressScale(enabled = project != null) { vm.pause(); vm.flush(); onExport(vm.id) }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }

            // ------------------------------------------------------------ preview
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                if (project == null) {
                    Shimmer(Modifier.size(maxHeight * 9f / 16f, maxHeight))
                } else {
                    Preview(
                        vm = vm, project = project, state = state, positionMs = { position },
                        maxW = maxWidth, maxH = maxHeight,
                        onTap = { haptic.tick(); vm.togglePlay() },
                        onDoubleTap = {
                            vm.pause()
                            state.timeline.groupAt(vm.editedPosition())?.first?.let { editingGroup = it.id }
                        },
                    )
                }
            }

            // ------------------------------------------------------------ glass transport
            Row(
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp).height(48.dp).width(316.dp)
                    .glass(RCShapes.Pill).padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f)) {
                    Text(Format.clock(position), style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary)
                    Text(" / " + Format.clock(state.timeMap.editedDurationMs), style = RCType.Meta, color = RC.TextSecondary)
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(RC.TextPrimary).pressScale(scaleTo = 0.9f) { haptic.tick(); vm.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) { LIcon(if (playing) Lucide.Pause else Lucide.Play, if (playing) "Pause" else "Play", tint = RC.OnInk, size = 18.dp, strokeWidth = 2.4f) }
                Box(Modifier.width(6.dp))
                HeaderIconButton(Lucide.Undo2, "Undo", { haptic.tick(); vm.undo() }, tint = if (state.canUndo) RC.TextPrimary else RC.TextTertiary.copy(alpha = 0.4f))
                HeaderIconButton(Lucide.Redo2, "Redo", { haptic.tick(); vm.redo() }, tint = if (state.canRedo) RC.TextPrimary else RC.TextTertiary.copy(alpha = 0.4f))
            }

            if (project != null && panel != null) {
                // ---------------------------------------------------------- docked tool panel
                Box(Modifier.fillMaxWidth().heightIn(max = dockMax)) {
                    androidx.compose.runtime.CompositionLocalProvider(com.reelcap.app.ui.components.LocalDockedSheet provides true) {
                        when (panel) {
                            Panel.Captions -> CaptionsPanel(project, state.timeMap, vm) { panel = null }
                            Panel.Style -> CaptionStyleSheet(
                                style = project.style,
                                sampleText = state.timeline.groupAt(position)?.first?.words?.joinToString(" ") { it.text } ?: "Your captions look like this",
                                renderer = vm.renderer,
                                onChange = vm::setStyle,
                                onDismiss = { panel = null },
                            )
                            Panel.BRoll -> BRollPanel(state, brollThumbs, vm, onAdd = addBRoll, onAuto = autoBRoll) { panel = null }
                            Panel.Trim -> TrimPanel(project, vm.silenceThreshold, vm) { panel = null }
                            Panel.Graphics -> GraphicsPanel(project, state, vm) { panel = null }
                            Panel.Zoom -> ZoomPanel(project, state.timeMap, vm) { panel = null }
                            Panel.Effects -> EffectsPanel(project.effects, vm) { panel = null }
                            null -> Unit
                        }
                    }
                }
            } else {
                // ---------------------------------------------------------- timeline sheet
                Column(
                    Modifier.fillMaxWidth()
                        .shadow(16.dp, SheetTop, ambientColor = RC.TextPrimary.copy(alpha = 0.1f), spotColor = RC.TextPrimary.copy(alpha = 0.12f))
                        .clip(SheetTop).background(RC.Bg).navigationBarsPadding().padding(top = 6.dp),
                ) {
                    EditorTimeline(
                        state = state,
                        positionMs = position,
                        waveform = waveform,
                        filmstrip = filmstrip,
                        onScrubStart = { vm.pause() },
                        onSeek = { vm.seekEdited(it); position = it },
                        onSelect = vm::select,
                        onRetime = vm::retimeGroup,
                        modifier = Modifier.fillMaxWidth().height(TIMELINE_HEIGHT),
                        brollThumbs = brollThumbs,
                        onSelectBRoll = { id -> haptic.tick(); vm.selectBRoll(id) },
                        onRetimeBRoll = vm::retimeBRoll,
                        onSelectGraphic = { id -> haptic.tick(); vm.selectGraphic(id) },
                        onEmptyLane = { lane ->
                            vm.pause()
                            panel = when (lane) {
                                Lane.CAPTIONS -> Panel.Captions
                                Lane.GRAPHICS -> Panel.Graphics
                                Lane.BROLL -> Panel.BRoll
                            }
                        },
                    )

                    // Toolbar: main tools when nothing is selected, otherwise that item's actions.
                    val selGroup = state.timeline.groups.firstOrNull { it.id == state.selectedGroupId }
                    val selB = state.brolls.firstOrNull { it.id == state.selectedBRollId }
                    val selG = project?.graphics?.firstOrNull { it.id == state.selectedGraphicId }
                    Box(Modifier.fillMaxWidth().height(72.dp).topLine(RC.Border)) {
                        when {
                            selB != null -> ContextBar("B-roll", { vm.clearSelection() }) {
                                ToolItem(Lucide.SlidersHorizontal, "Adjust") { vm.pause(); panel = Panel.BRoll }
                                ToolItem(Lucide.LocateFixed, "Move here") { haptic.tick(); vm.moveBRollToPlayhead(selB.id) }
                                ToolItem(Lucide.Eye, "Preview") { vm.seekEdited(selB.startMs); vm.togglePlay() }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeBRoll(selB.id); vm.clearSelection() }
                            }
                            selG != null -> ContextBar("Graphic", { vm.clearSelection() }) {
                                ToolItem(Lucide.Pencil, "Edit") { vm.pause(); panel = Panel.Graphics }
                                ToolItem(Lucide.LocateFixed, "Move here") { haptic.tick(); vm.moveGraphicToPlayhead(selG.id) }
                                ToolItem(Lucide.Eye, "Preview") { vm.seekEdited((state.timeMap.toEdited(selG.atMs) - 200).coerceAtLeast(0)); vm.togglePlay() }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeGraphic(selG.id) }
                            }
                            selGroup != null -> ContextBar("Caption", { vm.clearSelection() }) {
                                ToolItem(Lucide.Pencil, "Edit text") { vm.pause(); editingGroup = selGroup.id }
                                ToolItem(Lucide.Split, "Split") { haptic.tick(); vm.splitGroup(selGroup.id) }
                                ToolItem(Lucide.Merge, "Merge") { haptic.tick(); vm.mergeWithNext(selGroup.id) }
                                ToolItem(Lucide.Palette, "Style") { vm.pause(); panel = Panel.Style }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.deleteGroup(selGroup.id) }
                            }
                            else -> Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Panel.entries.forEach { p ->
                                    ToolItem(p.icon, p.label, active = panel == p, enabled = project != null) { haptic.tick(); vm.pause(); panel = p }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------- dialogs
    if (project != null) {
        if (renaming) {
            TextInputDialog("Rename project", project.name, onDismiss = { renaming = false }, onConfirm = { vm.rename(it); renaming = false })
        }
        editingGroup?.let { gid ->
            val g = project.groups.firstOrNull { it.id == gid }
            if (g == null) editingGroup = null else TextInputDialog(
                "Edit caption", g.text, singleLine = false,
                onDismiss = { editingGroup = null },
                onConfirm = { vm.setGroupText(gid, it); editingGroup = null },
            )
        }
    }
}

@Composable
private fun Preview(
    vm: EditorViewModel,
    project: Project,
    state: EditorState,
    positionMs: () -> Long,
    maxW: Dp,
    maxH: Dp,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    val vw = project.displayWidth.coerceAtLeast(1).toFloat()
    val vh = project.displayHeight.coerceAtLeast(1).toFloat()
    val videoAspect = vw / vh
    val frameAspect = if (project.export.fillVertical) 9f / 16f else videoAspect
    // Fit frame inside available box
    val (fw, fh) = if (maxW / maxH > frameAspect) (maxH * frameAspect) to maxH else maxW to (maxW / frameAspect)
    // Video fills (crops) the frame
    val (pw, ph) = if (videoAspect > frameAspect) (fh * videoAspect) to fh else fw to (fw / videoAspect)
    val playing by vm.playing.collectAsStateWithLifecycle()

    Box(
        Modifier.size(fw, fh).shadow(18.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(androidx.compose.ui.graphics.Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { onDoubleTap() }) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().clipToBounds().graphicsLayer {
                val z = state.timeline.zoomAt(positionMs())
                scaleX = z; scaleY = z
                transformOrigin = TransformOrigin(0.5f, 0.4f)
            },
            contentAlignment = Alignment.Center,
        ) {
            PlayerSurface(player = vm.player, modifier = Modifier.requiredSize(pw, ph), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
        }
        BRollLayer(vm, state, positionMs, fw, fh)
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { c ->
                vm.renderer.draw(c.nativeCanvas, size.width.toInt(), size.height.toInt(), positionMs(), state.timeline, project.style, project.effects)
            }
        }
        if (project.groups.isEmpty()) {
            Text(
                "No speech found. Add captions from the Captions tool.",
                style = RCType.Meta, color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).clip(RCShapes.Pill)
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Contextual toolbar: a back chip naming what is selected, then that item's actions. */
@Composable
private fun ContextBar(title: String, onBack: () -> Unit, items: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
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
        Row(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, content = items)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ToolItem(
    icon: LucideIcon,
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = when {
        danger -> RC.Danger
        active -> RC.AccentSoft
        else -> RC.TextPrimary
    }
    Column(
        Modifier.weight(1f).fillMaxHeight().pressScale(enabled = enabled, scaleTo = 0.92f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LIcon(icon, null, tint = tint, size = 22.dp)
        Box(Modifier.height(6.dp))
        Text(label, style = RCType.NavLabel, color = if (danger) RC.Danger else if (active) RC.TextPrimary else RC.TextSecondary, maxLines = 1)
    }
}

/** B-roll over the main video: a muted second player for clips, an image with a slow push-in for photos. */
@Composable
private fun BRollLayer(vm: EditorViewModel, state: EditorState, positionMs: () -> Long, fw: Dp, fh: Dp) {
    val t = positionMs()
    val active = state.brolls.activeAt(t)
    var lastVideo by remember { mutableStateOf<com.reelcap.app.data.BRoll?>(null) }
    if (active?.b?.kind == com.reelcap.app.data.BRollKind.VIDEO) lastVideo = active.b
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
                    alpha = if (active?.b?.kind == com.reelcap.app.data.BRollKind.VIDEO) active.alpha(positionMs()) else 0f
                },
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            )
        }
        if (active?.b?.kind == com.reelcap.app.data.BRollKind.IMAGE) {
            val img by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, active.id) { value = vm.brollImage(active.b) }
            img?.let {
                androidx.compose.foundation.Image(
                    it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val now = positionMs()
                        alpha = active.alpha(now)
                        scaleX = active.scale(now); scaleY = active.scale(now)
                    },
                )
            }
        }
    }
}
