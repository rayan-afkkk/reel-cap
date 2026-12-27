package com.reelcap.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.components.glass
import com.reelcap.app.ui.theme.SmoothCorners
import androidx.compose.material3.CircularProgressIndicator
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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

private val SheetTop = SmoothCorners(topStart = 24.dp, topEnd = 24.dp)
/** Main tools scroll sideways; about 6.5 fit so the cut-off one hints there is more. */
private val ToolWidth = 60.dp

private enum class Panel(val label: String, val icon: LucideIcon) {
    Brief("Brief", Lucide.ClipboardList),
    Chat("AI", Lucide.MessageCircle),
    Looks("Looks", Lucide.WandSparkles),
    Captions("Captions", Lucide.Captions),
    Style("Style", Lucide.Palette),
    Position("Position", Lucide.Move),
    Text("Text", Lucide.Type),
    Graphics("Graphics", Lucide.ChartColumn),
    Scenes("Scenes", Lucide.Fullscreen),
    BRoll("B-roll", Lucide.Film),
    Color("Color", Lucide.Contrast),
    Zoom("Zoom", Lucide.ZoomIn),
    Trim("Trim", Lucide.Scissors),
    Effects("Effects", Lucide.Sparkles),
    /** Not panels: Add clip picks another video, Split cuts at the playhead, Speed picks the clip there and shows its speeds. */
    AddClip("Add clip", Lucide.Plus),
    Split("Split", Lucide.Split),
    Speed("Speed", Lucide.Gauge),
    Sounds("Sounds", Lucide.AudioLines),
}

/** The tools the simple editor shows: what most people need. */
private val SimplePanels = setOf(Panel.Brief, Panel.Chat, Panel.Looks, Panel.Captions, Panel.Style, Panel.Position, Panel.Text, Panel.Scenes, Panel.BRoll, Panel.Sounds, Panel.AddClip, Panel.Split, Panel.Speed)

private val Speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
/** How fast a pop-up animates in, counts up and goes out. */
private val PopSpeeds = listOf(0.5f, 0.75f, 1f, 1.5f, 2f, 3f)

/** Lengths offered for the opening and ending screens, in seconds. */
private val CardLengths = listOf(1f, 1.5f, 2f, 2.5f, 3f, 4f, 5f)

private fun secs(s: Float): String = String.format(java.util.Locale.US, "%.1fs", s).replace(".0s", "s")

/** A scrolling row of speed chips with the current one lit. */
@Composable
private fun SpeedChips(speeds: List<Float>, current: Float, label: (Float) -> String = ::formatSpeed, onPick: (Float) -> Unit) {
    Row(
        Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        speeds.forEach { sp ->
            val on = kotlin.math.abs(current - sp) < 0.01f
            Text(
                label(sp),
                style = RCType.Button.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                color = if (on) RC.OnInk else RC.TextPrimary,
                modifier = Modifier
                    .pressScale(scaleTo = 0.92f) { onPick(sp) }.clip(RCShapes.Pill).background(if (on) RC.Accent else RC.Surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/** Colour dots for an opening or ending screen; the first is the built-in near-black. */
@Composable
private fun CardSwatches(current: Int, onPick: (Int?) -> Unit) {
    Row(
        Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        com.reelcap.app.data.CardColors.SWATCHES.forEachIndexed { i, (_, argb) ->
            val on = current == argb
            Box(
                Modifier.size(34.dp)
                    .pressScale(scaleTo = 0.9f) { onPick(if (i == 0) null else argb) }.clip(CircleShape)
                    .border(if (on) 2.dp else 1.dp, if (on) RC.Accent else RC.Border, CircleShape)
                    .padding(if (on) 4.dp else 0.dp).clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Color(argb)),
            )
        }
    }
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
    val pickClip = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) vm.addClip(uri) }
    val adding by vm.adding.collectAsStateWithLifecycle()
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
    val simple by vm.simpleEditor.collectAsStateWithLifecycle()
    // Time in each tool counts separately in usage insights.
    LaunchedEffect(panel) { com.reelcap.app.analytics.Analytics.screen(panel?.let { "Editor · ${it.label}" } ?: "Editor") }
    // The brief opens by itself the first time a project is opened, so a beginner sees what was done.
    LaunchedEffect(state.project?.id) {
        val p = state.project ?: return@LaunchedEffect
        if (!p.briefSeen) {
            kotlinx.coroutines.delay(700)
            if (panel == null) panel = Panel.Brief
            vm.markBriefSeen()
        }
    }
    var renaming by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<String?>(null) }
    var addingText by remember { mutableStateOf(false) }
    var chatOpen by rememberSaveable { mutableStateOf(false) }
    var chatDraft by rememberSaveable { mutableStateOf("") }
    var speedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedClip == null) { if (state.selectedClip == null) speedOpen = false }
    var popSpeedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedGraphicId) { popSpeedOpen = false }
    var cardLengthOpen by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<String?>(null) }
    var cardColorOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedCard) { cardLengthOpen = false; cardColorOpen = false }

    LaunchedEffect(vm) {
        // Every frame while it plays; a slow look now and then while it doesn't, so a paused editor lets the phone rest.
        while (true) {
            if (vm.moving) withFrameMillis { } else kotlinx.coroutines.delay(40)
            position = vm.editedPosition()
            vm.syncBRoll(position)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.pause(); vm.flush() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.pullExportSettings() }
    val gone by vm.gone.collectAsStateWithLifecycle()
    LaunchedEffect(gone) {
        if (gone) {
            android.widget.Toast.makeText(context, com.reelcap.app.update.LiveWords.of("This project isn't on your phone anymore."), android.widget.Toast.LENGTH_SHORT).show()
            kotlinx.coroutines.delay(600) // let the screen finish sliding in, or going back is ignored
            onBack()
        }
    }
    // While the editor is on screen, a finished chat answer shows here instead of as a notification.
    androidx.lifecycle.compose.LifecycleStartEffect(vm) {
        vm.setEditorVisible(true)
        onStopOrDispose { vm.setEditorVisible(false) }
    }

    val leave = { vm.pause(); vm.flush(); onBack() }
    BackHandler(onBack = leave)

    val project = state.project
    var sheetFrac by rememberSaveable { mutableFloatStateOf(0.44f) }
    BoxWithConstraints(Modifier.fillMaxSize().background(RC.Bg)) {
        val totalH = maxHeight
        // The editing area below the preview: drag its handle to trade preview size for timeline room.
        // minOf: a short window (split screen) can be under 250 dp tall, and an empty range would crash.
        val sheetH = (totalH * sheetFrac).coerceIn(minOf(250.dp, totalH * 0.74f), totalH * 0.74f)
        val dockMax = maxOf(sheetH, totalH * 0.5f)
        com.reelcap.app.ui.components.BlurredBackdrop(remember(vm) { vm.thumb().takeIf { it.exists() } }, Modifier.fillMaxSize(), veil = 0.22f)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // ------------------------------------------------------------ glass top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).pressScale(scaleTo = 0.9f, onClick = leave).glass(CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.X, "Close", size = 20.dp) }
                Column(
                    Modifier.weight(1f).fillMaxHeight().pressScale(enabled = project != null) { renaming = true }.glass(RCShapes.Pill).padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(project?.name ?: "", style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (state.saving) "Saving…" else "Saved", style = RCType.NavLabel.copy(fontSize = 11.sp), color = RC.TextSecondary)
                }
                Text(
                    "Export",
                    style = RCType.Button.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier
                        .pressScale(enabled = project != null) { vm.pause(); vm.flushThen { onExport(vm.id) } }.shadow(10.dp, RCShapes.Pill, ambientColor = RC.Accent, spotColor = RC.Accent).clip(RCShapes.Pill).background(RC.Accent)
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
                    PlayClock { position }
                    Text(" / " + Format.clock(state.timeMap.editedDurationMs), style = RCType.Meta, color = RC.TextSecondary)
                }
                Box(
                    Modifier.size(38.dp).pressScale(scaleTo = 0.9f) { haptic.tick(); vm.togglePlay() }.clip(CircleShape).background(RC.TextPrimary),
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
                            Panel.Brief -> BriefSheet(
                                project, state, vm, simple = simple,
                                onShowAllTools = { vm.setSimpleEditor(false); panel = null },
                                onOpenStyle = { panel = Panel.Style },
                            ) { panel = null }
                            Panel.Looks -> LooksPanel(project, vm) { panel = null }
                            Panel.Position -> PositionPanel(vm) { panel = null }
                            Panel.Captions -> CaptionsPanel(project, state.timeMap, vm) { panel = null }
                            Panel.Style -> CaptionStyleSheet(
                                style = project.style,
                                sampleText = state.timeline.groupAt(vm.editedPosition())?.first?.words?.joinToString(" ") { it.text } ?: "Your captions look like this",
                                renderer = vm.renderer,
                                onChange = vm::setStyle,
                                onDismiss = { panel = null },
                            )
                            Panel.BRoll -> BRollPanel(state, brollThumbs, vm, onAdd = addBRoll, onAuto = autoBRoll) { panel = null }
                            Panel.Trim -> TrimPanel(project, vm.silenceThreshold, vm) { panel = null }
                            Panel.Graphics -> GraphicsPanel(project, state, vm) { panel = null }
                            Panel.Scenes -> ScenesPanel(project, state, vm, onDraw = { panel = null; chatDraft = it; chatOpen = true }) { panel = null }
                            Panel.Zoom -> ZoomPanel(project, state.timeMap, vm) { panel = null }
                            Panel.Sounds -> SoundsPanel(project, state.timeMap, vm) { panel = null }
                            Panel.Effects -> EffectsPanel(project.effects, vm) { panel = null }
                            Panel.Color -> FiltersPanel(project.grade, vm) { panel = null }
                            Panel.Text, Panel.Chat, Panel.AddClip, Panel.Split, Panel.Speed, null -> Unit
                        }
                    }
                }
            } else {
                // ---------------------------------------------------------- timeline sheet
                Column(
                    Modifier.fillMaxWidth()
                        .shadow(16.dp, SheetTop, ambientColor = RC.TextPrimary.copy(alpha = 0.1f), spotColor = RC.TextPrimary.copy(alpha = 0.12f))
                        .clip(SheetTop).background(RC.Bg).navigationBarsPadding().height(sheetH),
                ) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    Box(
                        Modifier.fillMaxWidth().height(22.dp)
                            .pointerInput(totalH) {
                                detectVerticalDragGestures { change, dy ->
                                    change.consume()
                                    val dyDp = with(density) { dy.toDp() }
                                    sheetFrac = ((sheetH - dyDp) / totalH).coerceIn(minOf(250.dp / totalH, 0.74f), 0.74f)
                                }
                            }
                            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { sheetFrac = if (sheetFrac > 0.5f) 0.4f else 0.62f }) }
                            .semantics { contentDescription = "Resize editing area" },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.width(40.dp).height(5.dp).clip(RCShapes.Pill).background(RC.SwitchOff)) }
                    EditorTimeline(
                        state = state,
                        positionMs = { position },
                        waveform = waveform,
                        filmstrip = filmstrip,
                        onScrubStart = { vm.pause() },
                        onSeek = { vm.seekEdited(it); position = it },
                        onSelect = vm::select,
                        onRetime = vm::retimeGroup,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        brollThumbs = brollThumbs,
                        onSelectBRoll = { id -> haptic.tick(); vm.selectBRoll(id) },
                        onRetimeBRoll = vm::retimeBRoll,
                        onSelectGraphic = { id -> haptic.tick(); vm.selectGraphic(id) },
                        onSelectClip = { t -> haptic.tick(); vm.selectClipAt(t) },
                        onClipEdge = { clip, start, src -> vm.moveClipEdge(clip, start, src) },
                        onRetimeGraphic = vm::retimeGraphic,
                        onSelectCard = { which -> haptic.tick(); vm.selectCard(which) },
                        onMoveClip = vm::moveClip,
                        onAddClip = {
                            vm.pause()
                            pickClip.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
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
                    val selClip = state.selectedClip
                    val selCard = state.selectedCard
                    val card = selCard?.let { if (it == INTRO) project?.intro else project?.outro }
                    Box(Modifier.fillMaxWidth().height(72.dp).topLine(RC.Border)) {
                        when {
                            selCard != null && card != null && cardLengthOpen -> ContextBar("Length", { cardLengthOpen = false }) {
                                SpeedChips(CardLengths, card.durationMs / 1000f, label = ::secs) { sec ->
                                    haptic.tick(); vm.setCardLength(selCard, (sec * 1000).toLong())
                                }
                            }
                            selCard != null && card != null && cardColorOpen -> ContextBar("Colour", { cardColorOpen = false }) {
                                CardSwatches(card.background) { c -> haptic.tick(); vm.setCardColor(selCard, c) }
                            }
                            selCard != null && card != null -> ContextBar(if (selCard == INTRO) "Intro" else "End", { vm.clearSelection() }) {
                                ToolItem(Lucide.Pencil, "Edit text") { vm.pause(); editingCard = selCard }
                                ToolItem(Lucide.Palette, "Colour") { haptic.tick(); cardColorOpen = true }
                                ToolItem(Lucide.Timer, secs(card.durationMs / 1000f)) { haptic.tick(); cardLengthOpen = true }
                                ToolItem(Lucide.Eye, "Preview") { vm.showCard(selCard) }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeCard(selCard) }
                            }
                            selClip != null && speedOpen -> ContextBar("Speed", { speedOpen = false }) {
                                SpeedChips(Speeds, selClip.speed) { sp -> haptic.tick(); vm.setClipSpeed(selClip, sp) }
                            }
                            selClip != null -> ContextBar("Clip", { vm.clearSelection() }) {
                                ToolItem(Lucide.Split, "Split") { haptic.tick(); vm.splitAtPlayhead() }
                                ToolItem(Lucide.Gauge, if (selClip.speed == 1f) "Speed" else formatSpeed(selClip.speed), active = selClip.speed != 1f) { haptic.tick(); speedOpen = true }
                                ToolItem(Lucide.Eye, "Preview") { vm.seekEdited(state.timeMap.rangeOf(selClip.startMs, selClip.endMs)?.first ?: state.timeMap.toEdited(selClip.startMs)); vm.togglePlay() }
                                if (project?.removed?.isNotEmpty() == true) ToolItem(Lucide.RotateCcw, "Restore") { haptic.tick(); vm.restoreClips() }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.deleteClip(selClip) }
                            }
                            selB != null -> ContextBar("B-roll", { vm.clearSelection() }) {
                                ToolItem(Lucide.SlidersHorizontal, "Adjust") { vm.pause(); panel = Panel.BRoll }
                                ToolItem(Lucide.LocateFixed, "Move here") { haptic.tick(); vm.moveBRollToPlayhead(selB.id) }
                                ToolItem(Lucide.Eye, "Preview") { vm.seekEdited(selB.startMs); vm.togglePlay() }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeBRoll(selB.id); vm.clearSelection() }
                            }
                            selG != null && popSpeedOpen -> ContextBar("Speed", { popSpeedOpen = false }) {
                                SpeedChips(PopSpeeds, selG.animSpeed) { sp -> haptic.tick(); vm.setGraphicSpeed(selG.id, sp) }
                            }
                            selG != null -> ContextBar(if (selG.isScene) "Scene" else "Graphic", { vm.clearSelection() }) {
                                ToolItem(Lucide.Pencil, "Edit") { vm.pause(); panel = if (selG.isScene) Panel.Scenes else Panel.Graphics }
                                ToolItem(Lucide.Gauge, if (selG.animSpeed == 1f) "Speed" else formatSpeed(selG.animSpeed), active = selG.animSpeed != 1f) { haptic.tick(); popSpeedOpen = true }
                                ToolItem(Lucide.LocateFixed, "Move here") { haptic.tick(); vm.moveGraphicToPlayhead(selG.id) }
                                ToolItem(Lucide.Eye, "Preview") { vm.seekEdited((state.timeMap.toEdited(selG.atMs) - 200).coerceAtLeast(0)); vm.togglePlay() }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeGraphic(selG.id) }
                            }
                            selGroup != null -> ContextBar("Caption", { vm.clearSelection() }) {
                                ToolItem(Lucide.Pencil, "Edit text") { vm.pause(); editingGroup = selGroup.id }
                                ToolItem(Lucide.Split, "Split") { haptic.tick(); vm.splitGroup(selGroup.id) }
                                ToolItem(Lucide.Merge, "Merge") { haptic.tick(); vm.mergeWithNext(selGroup.id) }
                                ToolItem(Lucide.Move, "Move") { vm.pause(); vm.setPlaceScope(PlaceScope.ONE); panel = Panel.Position }
                                ToolItem(Lucide.Palette, "Style") { vm.pause(); panel = Panel.Style }
                                ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.deleteGroup(selGroup.id) }
                            }
                            else -> Row(
                                Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val liveUi = com.reelcap.app.update.Live.current.ui
                                val simpleSet = liveUi.simpleTools.mapNotNull { n -> Panel.entries.firstOrNull { com.reelcap.app.ui.update.toolKey(it.name) == com.reelcap.app.ui.update.toolKey(n) } }
                                    .toSet().ifEmpty { SimplePanels }
                                val hidden = liveUi.hideTools.map { com.reelcap.app.ui.update.toolKey(it) }.toSet()
                                com.reelcap.app.ui.update.orderedByLive(Panel.entries, liveUi.toolOrder) { it.name }
                                    .filter { (!simple || it in simpleSet) && com.reelcap.app.ui.update.toolKey(it.name) !in hidden && (it != Panel.Chat || (com.reelcap.app.update.Live.current.ai.on && com.reelcap.app.update.Live.current.ai.safeEndpoint != null)) }.forEach { p ->
                                    ToolItem(p.icon, if (p == Panel.Chat) com.reelcap.app.update.Live.current.ai.safeName.substringAfterLast(' ') else p.label, active = panel == p, enabled = project != null, width = ToolWidth) {
                                        haptic.tick(); vm.pause()
                                        com.reelcap.app.analytics.Analytics.event("tool_open", p.name)
                                        if (p == Panel.Position) vm.setPlaceScope(PlaceScope.ALL)
                                        when (p) {
                                            Panel.Text -> addingText = true
                                            Panel.Chat -> chatOpen = true
                                            Panel.Split -> vm.splitAtPlayhead()
                                            Panel.AddClip -> pickClip.launch(
                                                androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly),
                                            )
                                            Panel.Speed -> { vm.selectClipAt(position); speedOpen = true }
                                            else -> panel = p
                                        }
                                    }
                                }
                                // Simple editor: the other tools are one tap away.
                                if (simple) ToolItem(Lucide.LayoutGrid, "All tools", enabled = project != null, width = ToolWidth) {
                                    haptic.tick(); vm.setSimpleEditor(false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------- dialogs
    val ideasOpen by vm.brollIdeasOpen.collectAsStateWithLifecycle()
    if (project != null && ideasOpen) BRollIdeasSheet(vm, brollThumbs)
    LaunchedEffect(vm) {
        // Screenshot runs open a tool by its name, however the toolbar is ordered or scrolled.
        com.reelcap.app.ui.navigation.DebugNav.panel.collect { name ->
            if (name == null) return@collect
            com.reelcap.app.ui.navigation.DebugNav.panel.value = null
            val key = com.reelcap.app.ui.update.toolKey(name)
            chatOpen = false; addingText = false
            when (val p = Panel.entries.firstOrNull { com.reelcap.app.ui.update.toolKey(it.name) == key }) {
                null -> panel = null
                Panel.Text -> { panel = null; addingText = true }
                Panel.Chat -> { panel = null; chatOpen = true }
                Panel.Split -> { panel = null; vm.splitAtPlayhead() }
                Panel.Speed -> { panel = null; vm.selectClipAt(vm.editedPosition()); speedOpen = true }
                Panel.AddClip -> Unit
                else -> panel = p
            }
        }
    }
    LaunchedEffect(vm) {
        com.reelcap.app.ui.navigation.DebugNav.closeIdeas.collect { c ->
            if (c) { com.reelcap.app.ui.navigation.DebugNav.closeIdeas.value = false; vm.closeBRollIdeas(); if (panel == Panel.Brief) panel = null }
        }
    }
    LaunchedEffect(vm, project != null) {
        if (project == null) return@LaunchedEffect
        launch {
            com.reelcap.app.ui.navigation.DebugNav.addGraphic.collect { spec ->
                if (spec == null) return@collect
                com.reelcap.app.ui.navigation.DebugNav.addGraphic.value = null
                val type = com.reelcap.app.data.GraphicType.entries.firstOrNull { it.name.equals(spec.substringBefore(':'), true) } ?: return@collect
                // "TYPE:design", "TYPE:design@ms" to stop that far into the graphic, "#Label" to name a topic.
                val rest = spec.substringAfter(':', "0").substringBefore('#')
                vm.debugAddGraphic(
                    type, rest.substringBefore('@').toIntOrNull() ?: 0, rest.substringAfter('@', "1600").toLongOrNull() ?: 1600,
                    label = spec.substringAfter('#', ""),
                )
            }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.seek.collect { ms ->
                if (ms != null) { com.reelcap.app.ui.navigation.DebugNav.seek.value = null; vm.pause(); vm.seekEdited(ms.toLong()) }
            }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.place.collect { spec ->
                if (spec != null) { com.reelcap.app.ui.navigation.DebugNav.place.value = null; vm.debugPlace(spec) }
            }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.follow.collect { go ->
                if (go) { com.reelcap.app.ui.navigation.DebugNav.follow.value = false; vm.setFollow(true) }
            }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.clearBroll.collect { go ->
                if (go) { com.reelcap.app.ui.navigation.DebugNav.clearBroll.value = false; vm.debugClearBroll() }
            }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.chat.collect { t ->
                if (t != null) { com.reelcap.app.ui.navigation.DebugNav.chat.value = null; chatOpen = true; vm.sendChat(t) }
            }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.chatModels.collect { if (it) chatOpen = true }
        }
        launch {
            com.reelcap.app.ui.navigation.DebugNav.text.collect { t ->
                if (t != null) { com.reelcap.app.ui.navigation.DebugNav.text.value = null; vm.addTextAtPlayhead(t) }
            }
        }
        com.reelcap.app.ui.navigation.DebugNav.grade.collect { g ->
            if (g != null) {
                com.reelcap.app.ui.navigation.DebugNav.grade.value = null
                val k = com.reelcap.app.data.ColorFilterKind.entries.firstOrNull { it.name.equals(g, true) } ?: com.reelcap.app.data.ColorFilterKind.NONE
                vm.setGrade(com.reelcap.app.data.ColorGrade(filter = k))
            }
        }
    }
    if (project != null) {
        if (chatOpen) ChatScreen(vm, chatDraft) { chatOpen = false; chatDraft = "" }
        // An added clip had music: say it was taken out, as a proper pop-up.
        val musicNotice by vm.musicRemovedNotice.collectAsStateWithLifecycle()
        com.reelcap.app.ui.components.AppAlert(
            visible = musicNotice,
            title = com.reelcap.app.ui.update.liveText("clip.music.title", "Music removed"),
            message = com.reelcap.app.ui.update.liveText(
                "clip.music.body",
                "The clip you added had music, so Edio took it out and kept the voice. Edio is for voice videos, without music.",
            ),
            actions = listOf(com.reelcap.app.ui.components.AlertAction("OK", vm::dismissMusicRemovedNotice, preferred = true)),
            onDismiss = vm::dismissMusicRemovedNotice,
            icon = com.reelcap.app.ui.icons.Lucide.AudioLines,
        )
        if (addingText) {
            TextInputDialog(
                "Add text", "", singleLine = false,
                onDismiss = { addingText = false },
                onConfirm = { t -> addingText = false; if (t.isNotBlank()) { haptic.tick(); vm.addTextAtPlayhead(t.trim()) } },
            )
        }
        if (renaming) {
            TextInputDialog("Rename project", project.name, onDismiss = { renaming = false }, onConfirm = { vm.rename(it); renaming = false })
        }
        adding?.let { (f, what) -> AddingClipDialog(f, what) { vm.cancelAddClip() } }
        editingCard?.let { which ->
            val c = if (which == INTRO) project.intro else project.outro
            if (c == null) editingCard = null else TextInputDialog(
                if (which == INTRO) "Opening screen" else "Ending screen",
                listOf(c.title, c.sub).filter { it.isNotBlank() }.joinToString("\n"), singleLine = false,
                onDismiss = { editingCard = null },
                onConfirm = { vm.setCardText(which, it); editingCard = null },
            )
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
    val frameAspect = if (project.fillsVertical) 9f / 16f else videoAspect
    // Fit frame inside available box
    val (fw, fh) = if (maxW / maxH > frameAspect) (maxH * frameAspect) to maxH else maxW to (maxW / frameAspect)
    // Video fills (crops) the frame
    val (pw, ph) = if (videoAspect > frameAspect) (fh * videoAspect) to fh else fw to (fw / videoAspect)
    val playing by vm.playing.collectAsStateWithLifecycle()
    val guides by vm.guides.collectAsStateWithLifecycle()
    val snapHaptic = rememberHaptic()
    LaunchedEffect(vm) { vm.snaps.collect { if (it > 0) snapHaptic.tick() } }

    Box(
        Modifier.size(fw, fh).shadow(18.dp, SmoothCorners(14.dp)).clip(SmoothCorners(14.dp)).background(androidx.compose.ui.graphics.Color.Black)
            .pointerInput(vm) { previewGestures(vm, onTap, onDoubleTap) },
        contentAlignment = Alignment.Center,
    ) {
        val liveGrade by vm.liveGrade.collectAsStateWithLifecycle()
        val grade = liveGrade ?: project.grade
        val gradeMatrix = remember(grade) { if (grade.isIdentity) null else com.reelcap.app.render.ColorMath.forAndroid(com.reelcap.app.render.ColorMath.matrix(grade)) }
        val gradeEffect = remember(gradeMatrix) { gradeMatrix?.let(::colorEffect) }
        val cam = remember { com.reelcap.app.caption.Camera() }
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
                    val paint = androidx.compose.ui.graphics.Paint().apply {
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(gradeMatrix))
                    }
                    drawIntoCanvas { it.saveLayer(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size), paint) }
                    drawContent()
                    drawIntoCanvas { it.restore() }
                } else Modifier
            ),
            contentAlignment = Alignment.Center,
        ) {
            // Camera follow pans the whole video under the frame (and the viral camera moves on top).
            val follow = remember(project.effects.follow, project.track, project.export.frame) { com.reelcap.app.caption.followPathFor(project) }
            val pan = remember { com.reelcap.app.caption.Pan() }
            // The thumbnail until the video draws its first frame, so opening never shows a black box.
            val framed by vm.framed.collectAsStateWithLifecycle()
            if (!framed) {
                val poster = remember(vm) { vm.thumb().takeIf { it.exists() } }
                if (poster != null) coil.compose.AsyncImage(
                    poster, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.requiredSize(pw, ph),
                )
            }
            PlayerSurface(
                player = vm.player,
                modifier = Modifier.requiredSize(pw, ph).graphicsLayer {
                    if (follow != null) {
                        follow.at(state.timeMap.toSource(positionMs()), pan)
                        scaleX = pan.zoom; scaleY = pan.zoom
                        translationX = (0.5f - pan.cx) * size.width * pan.zoom
                        translationY = (0.5f - pan.cy) * size.height * pan.zoom
                    }
                },
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            )
        }
        BRollLayer(vm, state, positionMs, fw, fh)
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { c ->
                vm.renderer.draw(c.nativeCanvas, size.width.toInt(), size.height.toInt(), positionMs(), state.timeline, project.style, project.effects)
            }
            // CapCut-style selection frame around the selected graphic, with a resize/rotate handle.
            val box = vm.renderer.lastGraphicBox
            if (box != null && box.id == state.selectedGraphicId) {
                // A scene fills the frame: an edge around it is enough, there's nothing to resize.
                if (project.graphics.any { it.id == box.id && it.isScene }) drawRoundRect(
                    RC.Accent, androidx.compose.ui.geometry.Offset(1.dp.toPx(), 1.dp.toPx()),
                    androidx.compose.ui.geometry.Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                    androidx.compose.ui.geometry.CornerRadius(13.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                ) else drawSelection(box)
            }
            // The caption being worked on gets a light frame (selected, or the Position tool is open).
            val cap = vm.renderer.lastCaptionBox
            if (cap != null && (cap.groupId == state.selectedGroupId || guides != null)) drawCaptionFrame(cap)
        }
        guides?.let { PlacementGuides(it) }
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
    width: Dp = Dp.Unspecified,
    onClick: () -> Unit,
) {
    val tint = when {
        danger -> RC.Danger
        active -> RC.AccentSoft
        else -> RC.TextPrimary
    }
    Column(
        (if (width == Dp.Unspecified) Modifier.weight(1f) else Modifier.width(width)).fillMaxHeight().pressScale(enabled = enabled, scaleTo = 0.92f, onClick = onClick),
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
    // Only recompose when the B-roll on screen changes, not on every frame of playback.
    val brolls by androidx.compose.runtime.rememberUpdatedState(state.brolls)
    val active by remember { androidx.compose.runtime.derivedStateOf { brolls.activeAt(positionMs()) } }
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
            val img by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, still.id) { value = vm.brollImage(still.b) }
            img?.let {
                androidx.compose.foundation.Image(
                    it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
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


/** Playhead clock; recomposes only when the tenth of a second changes. */
@Composable
private fun PlayClock(positionMs: () -> Long) {
    val tenth by remember { androidx.compose.runtime.derivedStateOf { positionMs() / 100 } }
    Text(Format.clock(tenth * 100), style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary)
}

/** A soft rounded frame around the caption being moved or selected. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCaptionFrame(b: com.reelcap.app.caption.CaptionBox) {
    val tl = androidx.compose.ui.geometry.Offset(b.left, b.top)
    val sz = androidx.compose.ui.geometry.Size(b.right - b.left, b.bottom - b.top)
    val r = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx())
    drawRoundRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f), tl, sz, r, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
    drawRoundRect(androidx.compose.ui.graphics.Color.White, tl, sz, r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 7f))))
}

/**
 * While a caption is dragged: snap lines, and the areas that TikTok, Reels and Shorts cover with their
 * own buttons and text (keep captions out of them).
 */
@Composable
private fun PlacementGuides(g: PlaceGuides) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Canvas(Modifier.fillMaxSize()) {
        if (g.showSafe) {
            val shade = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.32f)
            // Top bar, bottom caption/description area, right-hand buttons.
            drawRect(shade, size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.1f))
            drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * 0.82f), size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.18f))
            drawRect(shade, topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.86f, size.height * 0.38f), size = androidx.compose.ui.geometry.Size(size.width * 0.14f, size.height * 0.44f))
            val edge = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            drawRect(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f), androidx.compose.ui.geometry.Offset(0f, size.height * 0.1f), androidx.compose.ui.geometry.Size(size.width * 0.86f, size.height * 0.72f), style = edge)
        }
        val line = androidx.compose.ui.graphics.Color(0xFFFFC94A)
        val xs = g.xs + if (g.centerX) listOf(0.5f) else emptyList()
        val ys = g.ys + listOfNotNull(g.lineY)
        xs.distinct().forEach { x -> drawLine(line, androidx.compose.ui.geometry.Offset(size.width * x, 0f), androidx.compose.ui.geometry.Offset(size.width * x, size.height), 1.5.dp.toPx()) }
        ys.distinct().forEach { y -> drawLine(line, androidx.compose.ui.geometry.Offset(0f, size.height * y), androidx.compose.ui.geometry.Offset(size.width, size.height * y), 1.5.dp.toPx()) }
    }
    g.label?.let {
        Text(
            it,
            style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.padding(top = if (g.showSafe) 36.dp else 10.dp).clip(RCShapes.Pill)
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
    if (g.showSafe) Text(
        "Keep captions out of the shaded areas, where apps put their buttons",
        style = RCType.NavLabel.copy(fontSize = 10.sp), color = androidx.compose.ui.graphics.Color.White,
        modifier = Modifier.padding(top = 10.dp).clip(RCShapes.Pill).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Dashed frame + corner handles around a selected graphic; the bottom-right handle resizes and rotates. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSelection(box: com.reelcap.app.caption.GraphicBox) {
    val pad = 3.dp.toPx() / box.scale
    val r = box.rect
    val corners = listOf(
        box.toScreen(r.left - pad, r.top - pad), box.toScreen(r.right + pad, r.top - pad),
        box.toScreen(r.right + pad, r.bottom + pad), box.toScreen(r.left - pad, r.bottom + pad),
    ).map { androidx.compose.ui.geometry.Offset(it.first, it.second) }
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(corners[0].x, corners[0].y); corners.drop(1).forEach { lineTo(it.x, it.y) }; close()
    }
    drawPath(path, androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
    drawPath(path, androidx.compose.ui.graphics.Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
    corners.take(3).forEach { c ->
        drawCircle(androidx.compose.ui.graphics.Color.White, 4.5.dp.toPx(), c)
        drawCircle(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.25f), 4.5.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
    val h = corners[2]
    drawCircle(androidx.compose.ui.graphics.Color.White, 12.dp.toPx(), h)
    drawCircle(RC.Accent, 10.dp.toPx(), h)
    // Two little arcs = "rotate / resize".
    val rr = 5.dp.toPx()
    drawArc(androidx.compose.ui.graphics.Color.White, 200f, 120f, false, androidx.compose.ui.geometry.Offset(h.x - rr, h.y - rr), androidx.compose.ui.geometry.Size(rr * 2, rr * 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    drawArc(androidx.compose.ui.graphics.Color.White, 20f, 120f, false, androidx.compose.ui.geometry.Offset(h.x - rr, h.y - rr), androidx.compose.ui.geometry.Size(rr * 2, rr * 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
}

/**
 * Preview touch handling. Tap a graphic to select it; drag it to move; pinch and twist (or drag the
 * corner handle) to resize and rotate. Tapping empty video clears the selection, or plays/pauses.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.previewGestures(
    vm: EditorViewModel,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    var lastTap = 0L
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val st = vm.state.value
        val box = vm.renderer.lastGraphicBox
        val selId = st.selectedGraphicId
        val slop = 12.dp.toPx()
        // A full-screen scene can be tapped, but not dragged or resized.
        val scene = box != null && st.project?.graphics?.any { it.id == box.id && it.isScene } == true
        val handleAt = box?.takeIf { it.id == selId && !scene }?.let { b -> b.toScreen(b.rect.right, b.rect.bottom) }
        val onHandle = handleAt != null && kotlin.math.hypot(down.position.x - handleAt.first, down.position.y - handleAt.second) < 26.dp.toPx()
        val onGraphic = box != null && (onHandle || box.contains(down.position.x, down.position.y, slop))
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
                st.selectedGraphicId != null || st.selectedGroupId != null || st.selectedBRollId != null || st.selectedCard != null -> vm.clearSelection()
                now - lastTap < 300 -> { lastTap = 0; onDoubleTap() }
                else -> { lastTap = now; onTap() }
            }
        }
    }
}

/** Snap lines for captions: centred across, and the three classic heights. */
private val SnapYs = floatArrayOf(0.22f, 0.5f, 0.72f)
private const val SNAP = 0.018f

/**
 * Moves captions on the preview. With "All captions" every caption moves together; with "This caption"
 * only the one under the finger. Pinch resizes. Snaps to the centre line and the classic heights.
 */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.dragCaption(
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

/** Shown while a clip is joined and captioned; the editor waits under it. */
@Composable
private fun AddingClipDialog(progress: Float, status: String, onCancel: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RCShapes.Card).background(RC.Card).padding(20.dp),
        ) {
            Text("Adding clip", style = RCType.Button.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = RC.TextPrimary)
            Box(Modifier.height(6.dp))
            Text(status, style = RCType.Meta, color = RC.TextSecondary)
            Box(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RCShapes.Pill).background(RC.SwitchOff)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).fillMaxHeight().clip(RCShapes.Pill).background(RC.Accent))
            }
            Box(Modifier.height(8.dp))
            Text("${(progress * 100).toInt()}%  ·  Keep Edio open", style = RCType.Meta, color = RC.TextTertiary)
            Box(Modifier.height(12.dp))
            Text(
                "Cancel",
                style = RCType.Button,
                color = RC.TextPrimary,
                modifier = Modifier.align(Alignment.End).pressScale(onClick = onCancel).clip(RCShapes.Pill).background(RC.Surface).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}
