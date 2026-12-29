package com.reelcap.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.TransitionKind
import com.reelcap.app.ui.components.LocalDockedSheet
import com.reelcap.app.ui.components.MessagePill
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TextInputDialog
import com.reelcap.app.ui.components.fadingSides
import com.reelcap.app.ui.components.glass
import com.reelcap.app.ui.components.keyboardOpen
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.topLine
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.navigation.DebugNav
import com.reelcap.app.ui.style.CaptionStyleSheet
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val SheetTop = SmoothCorners(topStart = 24.dp, topEnd = 24.dp)

/** The least the video keeps of the screen while words are typed under it. */
private val TypingPreview = 124.dp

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
                    .background(Color(argb)),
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
    val savingFrame by vm.savingFrame.collectAsStateWithLifecycle()
    val adding by vm.adding.collectAsStateWithLifecycle()
    val simple by vm.simpleEditor.collectAsStateWithLifecycle()
    val haptic = rememberHaptic()
    val context = androidx.compose.ui.platform.LocalContext.current

    var position by remember { mutableLongStateOf(0L) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<String?>(null) }
    var editingCard by remember { mutableStateOf<String?>(null) }
    var chatOpen by rememberSaveable { mutableStateOf(false) }
    var chatDraft by rememberSaveable { mutableStateOf("") }
    // Rows of choices that take the place of the actions for what is picked.
    var speedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedClip == null) { if (state.selectedClip == null) speedOpen = false }
    var popSpeedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedGraphicId) { popSpeedOpen = false }
    var cardLengthOpen by remember { mutableStateOf(false) }
    var cardColorOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.selectedCard) { cardLengthOpen = false; cardColorOpen = false }

    // ------------------------------------------------------------ media from the phone
    val pickBRoll = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) vm.addBRoll(uri) }
    val pickClip = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) vm.addClip(uri) }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { uris -> if (uris.isNotEmpty()) vm.autoBRoll(uris) }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    val pickReplace = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        val id = replacing
        replacing = null
        if (uri != null && id != null) vm.replaceBRoll(id, uri)
    }
    val pickPicture = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) vm.addPicture(uri) }
    val pickBackdrop = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) vm.setBackdropPicture(uri) }
    // A phone without any gallery app would throw here.
    fun pick(open: () -> Unit) { vm.pause(); runCatching(open).onFailure { vm.say("No gallery app was found on this phone.") } }
    val addBRoll = { pick { pickBRoll.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) } }
    val autoBRoll = { pick { pickMany.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) } }
    val addPicture = { pick { pickPicture.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } }
    val backdropPicture = { pick { pickBackdrop.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } }
    val addClip = { pick { pickClip.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) } }
    val replaceBRoll = { id: String -> replacing = id; pick { pickReplace.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) } }
    // Android 8 and 9 need a yes before a picture can go in the gallery; newer ones don't.
    val askStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.saveFrame() else vm.say("Allow storage access to save pictures to your gallery.")
    }
    val saveFrame = {
        val needs = android.os.Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needs) askStorage.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.saveFrame()
    }

    /** Opens a tool, or does what it does at once. */
    fun open(p: Panel) {
        vm.pause()
        toolsOpen = false
        com.reelcap.app.analytics.Analytics.event("tool_open", p.name)
        when (p) {
            Panel.Chat -> { panel = null; chatOpen = true }
            Panel.Split -> { panel = null; vm.splitAtPlayhead() }
            Panel.AddClip -> addClip()
            Panel.Speed -> { panel = null; vm.selectClipAt(vm.editedPosition()); speedOpen = true }
            Panel.SaveFrame -> saveFrame()
            else -> {
                if (p == Panel.Position) vm.setPlaceScope(PlaceScope.ALL)
                // These open on what is picked, but only when it is theirs.
                val g = vm.state.value.selectedGraphic
                if (p in GraphicTools && g != null && toolFor(g) != p) vm.clearSelection()
                panel = p
            }
        }
    }

    // Time in each tool counts separately in usage insights.
    LaunchedEffect(panel) { com.reelcap.app.analytics.Analytics.screen(panel?.let { "Editor · ${it.label}" } ?: "Editor") }
    // The brief opens by itself the first time a project is opened, so a beginner sees what was done.
    LaunchedEffect(state.project?.id) {
        val p = state.project ?: return@LaunchedEffect
        if (!p.briefSeen) {
            kotlinx.coroutines.delay(700)
            if (panel == null && !toolsOpen && !fullScreen) panel = Panel.Brief
            vm.markBriefSeen()
        }
    }
    // Something else tapped on the video while one of the tools for things on it is open: its own tool takes over.
    LaunchedEffect(state.selectedGraphicId) {
        val own = state.selectedGraphic?.let(::toolFor)
        if (own != null && panel in GraphicTools) panel = own
    }
    // Volume and Crop work on one clip: the one the playhead is moved to.
    val clipTool = panel == Panel.Volume || panel == Panel.Crop
    LaunchedEffect(clipTool) {
        if (clipTool) snapshotFlow {
            val s = state
            if (playing) null else s.project?.let { p -> val src = s.timeMap.toSource(position); p.clips().firstOrNull { src >= it.startMs && src < it.endMs }?.startMs }
        }.distinctUntilChanged().drop(1).collect { if (it != null) vm.pickClipHere() }
    }

    LaunchedEffect(vm) {
        // Every frame while it plays; a slow look now and then while it doesn't, so a paused editor lets the phone rest.
        while (true) {
            if (vm.moving) withFrameMillis { } else kotlinx.coroutines.delay(40)
            position = vm.editedPosition()
            vm.syncBRoll(position)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.sleep(); vm.flush() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.wake(); vm.pullExportSettings() }
    // Going on to the export can take this screen away before it is told to stop.
    DisposableEffect(vm) { onDispose { vm.sleep() } }
    val gone by vm.gone.collectAsStateWithLifecycle()
    LaunchedEffect(gone) {
        if (gone) {
            // This screen is about to close, so the note has to outlive it.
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
    if (fullScreen) BackHandler { fullScreen = false }

    val project = state.project
    val docked = project != null && !fullScreen && (toolsOpen || panel?.opens == true)
    val typing = docked && keyboardOpen()
    var sheetFrac by rememberSaveable { mutableFloatStateOf(0.44f) }
    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        com.reelcap.app.ui.components.BlurredBackdrop(remember(vm) { vm.thumb().takeIf { it.exists() } }, Modifier.fillMaxSize(), veil = 0.22f)
        // The keyboard pushes a tool up; the pop-ups with a field of their own make room themselves.
        BoxWithConstraints(Modifier.fillMaxSize().then(if (docked) Modifier.imePadding() else Modifier)) {
            val totalH = maxHeight
            // The editing area below the preview: drag its handle to trade preview size for timeline room.
            // minOf: a short window (split screen) can be under 250 dp tall, and an empty range would crash.
            val sheetH = (totalH * sheetFrac).coerceIn(minOf(250.dp, totalH * 0.74f), totalH * 0.74f)
            val dockMax = if (typing) maxOf(totalH - TypingPreview - 40.dp, totalH * 0.55f) else maxOf(sheetH, totalH * 0.5f)
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                if (!fullScreen && !typing) TopBar(
                    name = project?.name, saving = state.saving, onClose = leave, onRename = { renaming = true },
                    onExport = { vm.pause(); vm.flushThen { onExport(vm.id) } },
                )

                // ------------------------------------------------------------ preview
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                    if (project == null) {
                        Shimmer(Modifier.size(maxHeight * 9f / 16f, maxHeight))
                    } else {
                        EditorPreview(
                            vm = vm, project = project, state = state, positionMs = { position },
                            maxW = maxWidth, maxH = maxHeight,
                            touch = when { docked && panel == Panel.Crop && !toolsOpen -> PreviewTouch.CLIP; docked && panel == Panel.Volume -> PreviewTouch.KEEP; else -> PreviewTouch.USUAL },
                            onTap = { haptic.tick(); vm.togglePlay() },
                            onDoubleTap = {
                                vm.pause()
                                state.timeline.groupAt(vm.editedPosition())?.first?.let { editingGroup = it.id }
                            },
                        )
                    }
                }

                if (!typing) Transport(
                    look = when { fullScreen -> TransportLook.FULL; docked -> TransportLook.TOOL; else -> TransportLook.TIMELINE },
                    state = state, playing = playing, positionMs = { position },
                    onPlay = { haptic.tick(); vm.togglePlay() }, onScrub = { vm.scrub(it); position = it },
                    onUndo = { haptic.tick(); vm.undo() }, onRedo = { haptic.tick(); vm.redo() },
                    onFull = { haptic.tick(); fullScreen = !fullScreen },
                    modifier = Modifier.align(Alignment.CenterHorizontally).then(if (fullScreen) Modifier.navigationBarsPadding() else Modifier).padding(bottom = 10.dp),
                )

                when {
                    project == null || fullScreen -> Unit
                    docked -> Dock(if (toolsOpen) "tools" else panel?.name ?: "", dockMax) {
                        val close = { panel = null }
                        if (toolsOpen) AllToolsSheet(simple, vm::setSimpleEditor, ::open) { toolsOpen = false }
                        else when (panel) {
                            Panel.Brief -> BriefSheet(
                                project, state, vm, simple = simple,
                                onShowAllTools = { panel = null; toolsOpen = true },
                                onOpenStyle = { panel = Panel.Style }, onDismiss = close,
                            )
                            Panel.Looks -> LooksPanel(project, vm, close)
                            Panel.Position -> PositionPanel(vm, close)
                            Panel.Captions -> CaptionsPanel(state, playing, { position }, vm, close)
                            Panel.Style -> CaptionStyleSheet(
                                style = project.style,
                                sampleText = remember { state.timeline.groupAt(vm.editedPosition())?.first?.words?.joinToString(" ") { it.text } } ?: "Your captions look like this",
                                renderer = vm.renderer,
                                onChange = vm::setStyle,
                                onDismiss = close,
                            )
                            Panel.Text -> TextPanel(state, vm, close)
                            Panel.Stickers -> StickersPanel(state, vm, close)
                            Panel.BRoll -> BRollPanel(state, brollThumbs, vm, onAdd = addBRoll, onAuto = autoBRoll, onReplace = replaceBRoll, onDismiss = close)
                            Panel.Pictures -> PicturesPanel(state, vm, onPick = addPicture, onDismiss = close)
                            Panel.Background -> BackgroundPanel(state, vm, onPick = backdropPicture, onDismiss = close)
                            Panel.Trim -> TrimPanel(project, vm.silenceThreshold, vm, close)
                            Panel.Transitions -> TransitionsPanel(state, vm, close)
                            Panel.Volume -> VolumePanel(state, vm, close)
                            Panel.Crop -> CropPanel(state, vm, close)
                            Panel.Ratio -> RatioPanel(state, vm, close)
                            Panel.Graphics -> GraphicsPanel(state, vm, close)
                            Panel.Scenes -> ScenesPanel(project, state, vm, onDraw = { panel = null; chatDraft = it; chatOpen = true }, onDismiss = close)
                            Panel.Zoom -> ZoomPanel(project, state.timeMap, vm, close)
                            Panel.Sounds -> SoundsPanel(project, state.timeMap, vm, close)
                            Panel.Effects -> EffectsPanel(project.effects, vm, close)
                            Panel.Color -> FiltersPanel(project.grade, vm, close)
                            Panel.Chat, Panel.AddClip, Panel.Split, Panel.Speed, Panel.SaveFrame, null -> Unit
                        }
                    }
                    else -> Column(
                        // ------------------------------------------------------ timeline sheet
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
                                        val now = (totalH * sheetFrac).coerceIn(minOf(250.dp, totalH * 0.74f), totalH * 0.74f)
                                        sheetFrac = ((now - with(density) { dy.toDp() }) / totalH).coerceIn(minOf(250.dp / totalH, 0.74f), 0.74f)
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
                            onAddClip = addClip,
                            onCut = { at -> haptic.tick(); vm.selectCut(at); panel = Panel.Transitions },
                            onEmptyLane = { lane ->
                                open(when (lane) { Lane.CAPTIONS -> Panel.Captions; Lane.GRAPHICS -> Panel.Graphics; Lane.BROLL -> Panel.BRoll })
                            },
                        )
                        Box(Modifier.fillMaxWidth().height(72.dp).topLine(RC.Border)) {
                            Toolbar(
                                state = state, vm = vm, simple = simple,
                                onTool = { haptic.tick(); open(it) }, onAllTools = { haptic.tick(); vm.pause(); toolsOpen = true },
                                onPanel = { vm.pause(); panel = it },
                                speedOpen = speedOpen, onSpeed = { speedOpen = it }, popSpeedOpen = popSpeedOpen, onPopSpeed = { popSpeedOpen = it },
                                cardLengthOpen = cardLengthOpen, onCardLength = { cardLengthOpen = it }, cardColorOpen = cardColorOpen, onCardColor = { cardColorOpen = it },
                                onEditCaption = { vm.pause(); editingGroup = it }, onEditCard = { vm.pause(); editingCard = it }, onReplaceBRoll = replaceBRoll,
                            )
                        }
                    }
                }
            }
        }
        val backdrop by vm.backdropNow.collectAsStateWithLifecycle()
        BackdropPill(
            // The tool says it itself, and a message goes first.
            backdrop?.takeIf { panel != Panel.Background && message == null && !savingFrame }, vm::retryBackdrop,
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (typing || fullScreen) 8.dp else 62.dp),
        )
        MessagePill(
            message ?: if (savingFrame) "Saving this frame…" else null,
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (typing || fullScreen) 8.dp else 62.dp), onGone = vm::clearMessage,
        )
    }

    // -------------------------------------------------------------------- dialogs
    val ideasOpen by vm.brollIdeasOpen.collectAsStateWithLifecycle()
    if (project != null && ideasOpen) BRollIdeasSheet(vm, brollThumbs)
    DebugHooks(
        vm, ready = project != null,
        onPanel = { p, all -> chatOpen = false; fullScreen = false; toolsOpen = all; if (p == null) panel = null else open(p) },
        onCloseBrief = { if (panel == Panel.Brief) panel = null }, onChat = { chatOpen = true },
    )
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
            icon = Lucide.AudioLines,
        )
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
private fun TopBar(name: String?, saving: Boolean, onClose: () -> Unit, onRename: () -> Unit, onExport: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(44.dp).pressScale(scaleTo = 0.9f, onClick = onClose).glass(CircleShape),
            contentAlignment = Alignment.Center,
        ) { LIcon(Lucide.X, "Close", size = 20.dp) }
        Column(
            Modifier.weight(1f).fillMaxHeight().pressScale(enabled = name != null, onClick = onRename).glass(RCShapes.Pill).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(name ?: "", style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (saving) "Saving…" else "Saved", style = RCType.NavLabel.copy(fontSize = 11.sp), color = RC.TextSecondary)
        }
        Text(
            "Export",
            style = RCType.Button.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = Color.White,
            modifier = Modifier
                .pressScale(enabled = name != null, onClick = onExport).shadow(10.dp, RCShapes.Pill, ambientColor = RC.Accent, spotColor = RC.Accent).clip(RCShapes.Pill).background(RC.Accent)
                .padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

/** Where a tool shows, under the preview. Each one that opens rises into place. */
@Composable
private fun Dock(name: String, max: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    val rise = remember(name) { Animatable(0f) }
    LaunchedEffect(name) { rise.animateTo(1f, tween(220)) }
    Box(
        Modifier.fillMaxWidth().heightIn(max = max).graphicsLayer {
            alpha = 0.3f + 0.7f * rise.value
            translationY = (1f - rise.value) * 26.dp.toPx()
        },
    ) { CompositionLocalProvider(LocalDockedSheet provides true, content = content) }
}

/** The main tools when nothing is picked, otherwise what can be done with the thing that is. */
@Composable
private fun Toolbar(
    state: EditorState, vm: EditorViewModel, simple: Boolean, onTool: (Panel) -> Unit, onAllTools: () -> Unit, onPanel: (Panel) -> Unit,
    speedOpen: Boolean, onSpeed: (Boolean) -> Unit, popSpeedOpen: Boolean, onPopSpeed: (Boolean) -> Unit,
    cardLengthOpen: Boolean, onCardLength: (Boolean) -> Unit, cardColorOpen: Boolean, onCardColor: (Boolean) -> Unit,
    onEditCaption: (String) -> Unit, onEditCard: (String) -> Unit, onReplaceBRoll: (String) -> Unit,
) {
    val project = state.project
    val haptic = rememberHaptic()
    val group = project?.groups?.firstOrNull { it.id == state.selectedGroupId }
    val broll = state.brolls.firstOrNull { it.id == state.selectedBRollId }
    val graphic = state.selectedGraphic
    val clip = state.selectedClip
    val which = state.selectedCard
    val card = which?.let { if (it == INTRO) project?.intro else project?.outro }
    val done = { vm.clearSelection() }
    when {
        which != null && card != null && cardLengthOpen -> ContextBar("Length", { onCardLength(false) }, scroll = false) {
            SpeedChips(CardLengths, card.durationMs / 1000f, label = ::secs) { sec -> haptic.tick(); vm.setCardLength(which, (sec * 1000).toLong()) }
        }
        which != null && card != null && cardColorOpen -> ContextBar("Colour", { onCardColor(false) }, scroll = false) {
            CardSwatches(card.background) { c -> haptic.tick(); vm.setCardColor(which, c) }
        }
        which != null && card != null -> ContextBar(if (which == INTRO) "Intro" else "End", done) {
            ToolItem(Lucide.Pencil, "Edit text") { onEditCard(which) }
            ToolItem(Lucide.Palette, "Colour") { haptic.tick(); onCardColor(true) }
            ToolItem(Lucide.Timer, secs(card.durationMs / 1000f)) { haptic.tick(); onCardLength(true) }
            ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeCard(which) }
            ToolItem(Lucide.Play, "Play") { vm.showCard(which) }
        }
        clip != null && speedOpen -> ContextBar("Speed", { onSpeed(false) }, scroll = false) {
            SpeedChips(Speeds, clip.speed) { sp -> haptic.tick(); vm.setClipSpeed(clip, sp) }
        }
        clip != null -> ContextBar("Clip", done) {
            val look = project?.lookAt((clip.startMs + clip.endMs) / 2)
            val clips = project?.orderedClips().orEmpty()
            ToolItem(Lucide.Split, "Split") { haptic.tick(); vm.splitAtPlayhead() }
            ToolItem(Lucide.Gauge, if (clip.speed == 1f) "Speed" else formatSpeed(clip.speed), active = clip.speed != 1f) { haptic.tick(); onSpeed(true) }
            ToolItem(if (look?.volume == 0f) Lucide.VolumeX else Lucide.Volume2, "Volume", active = look != null && look.volume != 1f) { onPanel(Panel.Volume) }
            ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.deleteClip(clip) }
            ToolItem(Lucide.Crop, "Crop", active = look?.framed == true) { onPanel(Panel.Crop) }
            if (clips.size > 1) {
                // The cut into this clip, or out of it when it's the first one.
                val at = clips.indexOfFirst { it.startMs == clip.startMs }.coerceAtLeast(0).coerceIn(1, clips.lastIndex)
                val cut = clips[at].startMs
                ToolItem(Lucide.Blend, "Transition", active = project?.transitions?.any { it.atMs == cut && it.kind != TransitionKind.NONE } == true, width = 70.dp) { vm.selectCut(cut); onPanel(Panel.Transitions) }
            }
            ToolItem(Lucide.Play, "Play") { vm.playFrom(state.timeMap.rangeOf(clip.startMs, clip.endMs)?.first ?: state.timeMap.toEdited(clip.startMs)) }
            if (project?.removed?.isNotEmpty() == true) ToolItem(Lucide.RotateCcw, "Restore") { haptic.tick(); vm.restoreClips() }
        }
        broll != null -> ContextBar("B-roll", done) {
            ToolItem(Lucide.SlidersHorizontal, "Adjust") { onPanel(Panel.BRoll) }
            ToolItem(Lucide.Image, "Replace") { onReplaceBRoll(broll.id) }
            ToolItem(Lucide.Copy, "Duplicate", width = 68.dp) { haptic.tick(); vm.duplicateBRoll(broll.id) }
            ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeBRoll(broll.id); vm.clearSelection() }
            ToolItem(Lucide.LocateFixed, "Move here", width = 70.dp) { haptic.tick(); vm.moveBRollToPlayhead(broll.id) }
            ToolItem(Lucide.Play, "Play") { vm.playFrom(broll.startMs - 300) }
        }
        graphic != null && popSpeedOpen -> ContextBar("Speed", { onPopSpeed(false) }, scroll = false) {
            SpeedChips(PopSpeeds, graphic.animSpeed) { sp -> haptic.tick(); vm.setGraphicSpeed(graphic.id, sp) }
        }
        graphic != null -> ContextBar(
            when { graphic.isScene -> "Scene"; graphic.isSticker -> "Sticker"; graphic.isText -> "Text"; graphic.isTitle -> "Title"; graphic.isPicture -> "Picture"; else -> "Graphic" }, done,
        ) {
            ToolItem(Lucide.Pencil, "Edit") { onPanel(toolFor(graphic)) }
            if (!graphic.isPicture) ToolItem(Lucide.Gauge, if (graphic.animSpeed == 1f) "Speed" else formatSpeed(graphic.animSpeed), active = graphic.animSpeed != 1f) { haptic.tick(); onPopSpeed(true) }
            ToolItem(Lucide.Copy, "Duplicate", width = 68.dp) { haptic.tick(); vm.duplicateGraphic(graphic.id) }
            ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.removeGraphic(graphic.id) }
            ToolItem(Lucide.LocateFixed, "Move here", width = 70.dp) { haptic.tick(); vm.moveGraphicToPlayhead(graphic.id) }
            if (!graphic.always) ToolItem(Lucide.Play, "Play") { vm.playGraphic(graphic) }
        }
        group != null -> ContextBar("Caption", done) {
            ToolItem(Lucide.Pencil, "Edit text") { onEditCaption(group.id) }
            if (group.words.size > 1) ToolItem(Lucide.Split, "Split") { haptic.tick(); vm.splitGroup(group.id) }
            if (group.id != project?.groups?.lastOrNull()?.id) ToolItem(Lucide.Merge, "Join next", width = 68.dp) { haptic.tick(); vm.mergeWithNext(group.id) }
            ToolItem(Lucide.Trash2, "Delete", danger = true) { haptic.tick(); vm.deleteGroup(group.id) }
            ToolItem(Lucide.Move, "Move") { vm.setPlaceScope(PlaceScope.ONE); onPanel(Panel.Position) }
            ToolItem(Lucide.Palette, "Style") { onPanel(Panel.Style) }
        }
        else -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            val along = rememberScrollState()
            Row(
                Modifier.weight(1f).fillMaxHeight().fadingSides(along).horizontalScroll(along).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                toolsNow(simple).forEach { p -> ToolItem(p.icon, p.title, enabled = project != null, width = if (p.label.length > 9) 72.dp else ToolWidth) { onTool(p) } }
            }
            // Always in reach, however far the tools are scrolled.
            Box(Modifier.width(1.dp).height(36.dp).background(RC.Border))
            ToolItem(Lucide.LayoutGrid, "All tools", enabled = project != null, width = 66.dp, onClick = onAllTools)
        }
    }
}

/** Lets the phone test open tools and add things without finding them on screen. Nothing else sets these. */
@Composable
private fun DebugHooks(vm: EditorViewModel, ready: Boolean, onPanel: (Panel?, all: Boolean) -> Unit, onCloseBrief: () -> Unit, onChat: () -> Unit) {
    LaunchedEffect(vm) {
        launch { DebugNav.broll.collect { uri -> if (uri != null) { DebugNav.broll.value = null; vm.addBRoll(uri) } } }
        launch { DebugNav.picture.collect { spec -> if (spec != null) { DebugNav.picture.value = null; vm.debugPicture(spec) } } }
        launch { DebugNav.addClip.collect { uri -> if (uri != null) { DebugNav.addClip.value = null; vm.addClip(uri) } } }
        launch { DebugNav.autoBroll.collect { uris -> if (uris != null) { DebugNav.autoBroll.value = null; vm.autoBRoll(uris) } } }
        launch { DebugNav.clearSelection.collect { c -> if (c) { DebugNav.clearSelection.value = false; vm.clearSelection() } } }
        launch { DebugNav.closeIdeas.collect { c -> if (c) { DebugNav.closeIdeas.value = false; vm.closeBRollIdeas(); onCloseBrief() } } }
        launch {
            DebugNav.graphic.collect { i ->
                if (i != null) {
                    val p = vm.state.first { it.project != null }.project!!
                    DebugNav.graphic.value = null
                    android.util.Log.i("ReelCapGraphics", "graphics=" + p.graphics.joinToString { "${it.type}@${it.atMs} ${it.fromValue}->${it.value} '${it.label}'" })
                    p.graphics.getOrNull(i)?.let { vm.selectGraphic(it.id); vm.previewGraphic(it) }
                }
            }
        }
        // A tool by its name, "tools" for all of them; any other word closes the open one.
        DebugNav.panel.collect { name ->
            if (name == null) return@collect
            DebugNav.panel.value = null
            val key = com.reelcap.app.ui.update.toolKey(name)
            onPanel(Panel.entries.firstOrNull { com.reelcap.app.ui.update.toolKey(it.name) == key }, key == "tools")
        }
    }
    LaunchedEffect(vm, ready) {
        if (!ready) return@LaunchedEffect
        launch {
            DebugNav.addGraphic.collect { spec ->
                if (spec == null) return@collect
                DebugNav.addGraphic.value = null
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
            DebugNav.seek.collect { ms ->
                if (ms != null) { DebugNav.seek.value = null; vm.pause(); vm.seekEdited(ms.toLong()) }
            }
        }
        launch {
            DebugNav.place.collect { spec ->
                if (spec != null) { DebugNav.place.value = null; vm.debugPlace(spec) }
            }
        }
        launch {
            DebugNav.follow.collect { go ->
                if (go) { DebugNav.follow.value = false; vm.setFollow(true) }
            }
        }
        launch {
            DebugNav.clearBroll.collect { go ->
                if (go) { DebugNav.clearBroll.value = false; vm.debugClearBroll() }
            }
        }
        launch {
            DebugNav.chat.collect { t ->
                if (t != null) { DebugNav.chat.value = null; onChat(); vm.sendChat(t) }
            }
        }
        launch {
            DebugNav.chatModels.collect { if (it) onChat() }
        }
        launch {
            DebugNav.text.collect { t ->
                if (t != null) { DebugNav.text.value = null; vm.addTextAtPlayhead(t) }
            }
        }
        DebugNav.grade.collect { g ->
            if (g != null) {
                DebugNav.grade.value = null
                val k = com.reelcap.app.data.ColorFilterKind.entries.firstOrNull { it.name.equals(g, true) } ?: com.reelcap.app.data.ColorFilterKind.NONE
                vm.setGrade(com.reelcap.app.data.ColorGrade(filter = k))
            }
        }
    }
}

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
