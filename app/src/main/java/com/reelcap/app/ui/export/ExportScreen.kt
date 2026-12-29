package com.reelcap.app.ui.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.reelcap.app.data.Resolution
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.ConfirmDialog
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.RCSlider
import com.reelcap.app.ui.components.ReelPicture
import com.reelcap.app.ui.components.SubHeader
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.editor.RatioTiles
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.settings.Divider
import com.reelcap.app.ui.settings.Group
import com.reelcap.app.ui.settings.SRow
import com.reelcap.app.ui.settings.SectionTitle
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.update.RateApp
import com.reelcap.app.util.Format
import kotlinx.coroutines.delay

private val Side = 18.dp
private val PictureShape = SmoothCorners(26.dp)

@Composable
fun ExportScreen(onBack: () -> Unit, onHome: () -> Unit, vm: ExportViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val phase = state.phase
    var confirmCancel by rememberSaveable { mutableStateOf(false) }

    BackHandler {
        when (phase) {
            is ExportPhase.Rendering -> confirmCancel = true
            is ExportPhase.Done -> onHome()
            else -> onBack()
        }
    }
    // Deleted meanwhile: there is nothing here to export.
    LaunchedEffect(state.gone) { if (state.gone) onBack() }

    // Keep the screen awake while rendering.
    val view = LocalView.current
    DisposableEffect(phase is ExportPhase.Rendering) {
        view.keepScreenOn = phase is ExportPhase.Rendering
        onDispose { view.keepScreenOn = false }
    }

    val picture: Any? = remember(state.cover, state.project?.id) { state.cover ?: if (state.project == null) null else vm.thumb() }
    Box(Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding().navigationBarsPadding()) {
        AnimatedContent(
            targetState = when (phase) { is ExportPhase.Rendering -> 1; is ExportPhase.Done -> 2; else -> 0 },
            transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
            label = "phase",
        ) { screen ->
            when (screen) {
                1 -> Rendering((phase as? ExportPhase.Rendering)?.progress ?: 1f, state, picture) { confirmCancel = true }
                2 -> Done((phase as? ExportPhase.Done)?.uri, (phase as? ExportPhase.Done)?.smaller, state, picture, onHome)
                else -> Setup(state, picture, vm, onBack)
            }
        }
    }

    if (phase is ExportPhase.Failed) {
        val retry = rememberExportStarter(vm)
        ErrorSheet("Export didn't finish", phase.message, onDismiss = vm::dismissError, onRetry = { vm.dismissError(); retry() })
    }
    // The render can finish while the question is still open.
    LaunchedEffect(phase is ExportPhase.Rendering) { if (phase !is ExportPhase.Rendering) confirmCancel = false }
    if (confirmCancel && phase is ExportPhase.Rendering) {
        ConfirmDialog(
            "Cancel export?", "The video rendered so far will be discarded.", "Cancel export",
            onConfirm = { confirmCancel = false; vm.cancel() }, onDismiss = { confirmCancel = false },
            danger = true, dismissLabel = "Keep going",
        )
    }
}

/**
 * Starts the export. On Android 8 and 9, saving into the gallery needs storage access, so it asks
 * for that first; newer Android versions need no permission.
 */
@Composable
private fun rememberExportStarter(vm: ExportViewModel): () -> Unit {
    val context = LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) vm.start() else vm.storageDenied() }
    return remember(vm, ask) {
        {
            val needs = android.os.Build.VERSION.SDK_INT < 29 &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (needs) ask.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.start()
        }
    }
}

/** The size of a picture of the reel, in the reel's own shape, that fits a box of [w] by [h]. */
@Composable
private fun reelSize(state: ExportUiState, w: Float, h: Float): Modifier {
    val (ow, oh) = state.outputSize
    val shape by animateFloatAsState(if (ow > 0 && oh > 0) ow.toFloat() / oh else 9f / 16f, spring(dampingRatio = 0.8f, stiffness = 420f), label = "shape")
    val height = minOf(h, w / shape)
    return Modifier.size((height * shape).dp, height.dp)
}

@Composable
private fun Setup(state: ExportUiState, picture: Any?, vm: ExportViewModel, onBack: () -> Unit) {
    val p = state.project
    val startExport = rememberExportStarter(vm)
    val limits = com.reelcap.app.update.Live.current.limits
    Column(Modifier.fillMaxSize()) {
        SubHeader("Export", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (p != null) {
                VSpacer(4.dp)
                ReelPicture(picture, null, reelSize(state, 300f, 270f).shadow(18.dp, PictureShape), PictureShape)
                VSpacer(16.dp)
                Text(p.name, style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 30.dp))
                VSpacer(3.dp)
                Text("${Format.duration(p.editedDurationMs)} · ${state.outputSize.first}×${state.outputSize.second} · about ${Format.bytes(state.estimatedBytes)}", style = RCType.Meta, textAlign = TextAlign.Center)
                Box(Modifier.fillMaxWidth().padding(horizontal = Side)) { SectionTitle("Shape") }
                RatioTiles(p.frameShape, p.videoAspect, Side, vm::setFrameShape)
                Column(Modifier.padding(horizontal = Side)) {
                    SectionTitle("Quality")
                    Group {
                        Column(Modifier.padding(16.dp)) {
                            PillSegmented(
                                Resolution.entries.filter { it != Resolution.P2160 || limits.export4k || p.export.resolution == it }, p.export.resolution, vm::setResolution,
                                label = { it.label },
                            )
                            VSpacer(10.dp)
                            PillSegmented(listOf(24, 30, 60).filter { it != 60 || limits.export60 || p.export.fps == 60 }, p.export.fps, vm::setFps, label = { "$it fps" })
                            AnimatedVisibility(p.export.resolution == Resolution.P2160, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                Text("4K takes longer and needs a recent phone. If yours can't make it, you get 1080p.", style = RCType.Meta, modifier = Modifier.padding(top = 12.dp, start = 2.dp, end = 2.dp))
                            }
                        }
                    }
                    SectionTitle("Sound")
                    Group {
                        SRow(Lucide.Volume2, "Keep voice", subtitle = if (p.audio.keepOriginal) null else "The reel has no sound from your video", toggle = p.audio.keepOriginal, onToggle = vm::setKeepAudio)
                        AnimatedVisibility(p.audio.keepOriginal, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Column {
                                Divider()
                                var vol by remember(p.audio.volume) { mutableStateOf(p.audio.volume) }
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                                    Row {
                                        Text("Voice volume", style = RCType.BodyRow, modifier = Modifier.weight(1f))
                                        Text("${(vol * 100).toInt()}%", style = RCType.Body)
                                    }
                                    RCSlider(vol, { vol = it }, 0.2f..2f, onFinished = { vm.setVolume(vol) })
                                }
                            }
                        }
                    }
                }
            }
        }
        PrimaryButton(
            "Export video", startExport,
            Modifier.fillMaxWidth().padding(horizontal = Side, vertical = 12.dp),
            enabled = p != null, icon = Lucide.Download,
        )
    }
}

@Composable
private fun Rendering(progress: Float, state: ExportUiState, picture: Any?, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = Side), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f))
        ReelPicture(picture, progress, reelSize(state, 330f, 400f), PictureShape)
        VSpacer(26.dp)
        Text("Exporting your reel", style = RCType.OnboardTitle.copy(fontSize = 28.sp, lineHeight = 32.sp), textAlign = TextAlign.Center)
        VSpacer(6.dp)
        AnimatedContent(stageLabel(progress), transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) }, label = "stage") {
            Text(it, style = RCType.OnboardBody.copy(fontSize = 15.5.sp, lineHeight = 21.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        VSpacer(18.dp)
        RCProgressBar(progress, Modifier.width(210.dp))
        Box(Modifier.weight(1f))
        Text("You can use other apps. Just don't close Edio.", style = RCType.Meta, textAlign = TextAlign.Center)
        VSpacer(12.dp)
        PrimaryButton("Cancel", onCancel, kind = ButtonKind.Surface)
        VSpacer(12.dp)
    }
}

private fun stageLabel(p: Float) = when {
    p < 0.02f -> "Getting ready"
    p < 0.97f -> "Putting your edits into the video"
    else -> "Saving to your gallery"
}

@Composable
private fun Done(uri: Uri?, smaller: Resolution?, state: ExportUiState, picture: Any?, onHome: () -> Unit) {
    val context = LocalContext.current
    val haptic = rememberHaptic()
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        haptic.tick()
        delay(180)
        pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(uri) {
        RateApp.reelDone(context, (uri ?: return@LaunchedEffect).toString())
        // Once they've seen that it worked.
        delay(2500)
        RateApp.askIfDue(context as? android.app.Activity)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = Side), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f))
        Box {
            FinishedReel(uri, picture, reelSize(state, 330f, 400f))
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-12).dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .size(50.dp).clip(CircleShape).background(RC.Bg).padding(4.dp).clip(CircleShape).background(RC.Success),
                contentAlignment = Alignment.Center,
            ) { LIcon(Lucide.Check, null, tint = Color.White, size = 21.dp, strokeWidth = 2.8f) }
        }
        VSpacer(24.dp)
        Text("Your reel is ready", style = RCType.OnboardTitle.copy(fontSize = 28.sp, lineHeight = 32.sp), textAlign = TextAlign.Center)
        VSpacer(6.dp)
        val note = if (smaller == null) "" else "\nYour phone couldn't make ${state.project?.export?.resolution?.label ?: "that quality"}, so it's ${smaller.label}."
        Text("Saved to Movies/Edio in your gallery.$note", style = RCType.OnboardBody.copy(fontSize = 15.5.sp, lineHeight = 21.sp), textAlign = TextAlign.Center)
        Box(Modifier.weight(1f))
        if (uri != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareTile(Lucide.Instagram, "Instagram", Modifier.weight(1f)) { share(context, uri, INSTAGRAM) }
                ShareTile(Lucide.Tiktok, "TikTok", Modifier.weight(1f)) { share(context, uri, TIKTOK) }
                ShareTile(Lucide.Share2, "More", Modifier.weight(1f)) { share(context, uri, null) }
            }
            VSpacer(12.dp)
        }
        PrimaryButton("Back to home", onHome, Modifier.fillMaxWidth())
        VSpacer(12.dp)
    }
}

/** The finished file itself, playing over and over without sound; a tap turns the sound on. */
@Composable
private fun FinishedReel(uri: Uri?, picture: Any?, modifier: Modifier) {
    val context = LocalContext.current
    var sound by rememberSaveable { mutableStateOf(false) }
    var shown by remember(uri) { mutableStateOf(false) }
    val player = remember(uri) {
        if (uri == null) null else com.reelcap.app.render.localPlayer(context, 16).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { shown = true }
        }
        player?.addListener(listener)
        onDispose { player?.release() }
    }
    LifecycleStartEffect(player) {
        player?.play()
        onStopOrDispose { player?.pause() }
    }
    LaunchedEffect(player, sound) {
        // Other apps' sound only stops for a reel that can be heard.
        player?.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), sound)
        player?.volume = if (sound) 1f else 0f
    }
    Box(modifier.pressScale(scaleTo = 0.985f) { sound = !sound }.shadow(18.dp, PictureShape).clip(PictureShape).background(RC.VideoBg)) {
        if (player != null) PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
        // The still stays until the video has something to show.
        AnimatedVisibility(!shown, enter = fadeIn(), exit = fadeOut(tween(260))) { ReelPicture(picture, null, Modifier.fillMaxSize(), PictureShape) }
        if (shown) Box(
            Modifier.align(Alignment.BottomEnd).padding(12.dp).size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center,
        ) { LIcon(if (sound) Lucide.Volume2 else Lucide.VolumeX, if (sound) "Sound off" else "Sound on", tint = Color.White, size = 18.dp) }
    }
}

@Composable
private fun ShareTile(icon: LucideIcon, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(78.dp).pressScale(onClick = onClick).clip(RCShapes.Card).background(RC.Surface).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        LIcon(icon, null, size = 23.dp)
        VSpacer(7.dp)
        Text(label, style = RCType.NavLabel.copy(fontSize = 12.5.sp), color = RC.TextPrimary, maxLines = 1)
    }
}

private val INSTAGRAM = listOf("com.instagram.android")
private val TIKTOK = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

private fun share(context: Context, uri: Uri, packages: List<String>?) {
    fun intent(pkg: String?) = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (pkg != null) setPackage(pkg)
    }
    if (packages != null) {
        for (pkg in packages) {
            try {
                context.startActivity(intent(pkg)); return
            } catch (_: ActivityNotFoundException) { }
        }
        android.widget.Toast.makeText(context, com.reelcap.app.update.LiveWords.of("App not installed. Opening the share menu."), android.widget.Toast.LENGTH_SHORT).show()
    }
    context.startActivity(Intent.createChooser(intent(null), "Share reel"))
}
