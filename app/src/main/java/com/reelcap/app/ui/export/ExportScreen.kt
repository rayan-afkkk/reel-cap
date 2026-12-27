package com.reelcap.app.ui.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.Project
import com.reelcap.app.data.Resolution
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.BlurredBackdrop
import com.reelcap.app.ui.components.glass
import androidx.compose.ui.draw.shadow
import com.reelcap.app.ui.components.ConfirmDialog
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.SectionLabel
import com.reelcap.app.ui.components.SubHeader
import com.reelcap.app.ui.components.Thumbnail
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.update.RateApp
import com.reelcap.app.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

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

    // Keep the screen awake while rendering.
    val view = LocalView.current
    DisposableEffect(phase is ExportPhase.Rendering) {
        view.keepScreenOn = phase is ExportPhase.Rendering
        onDispose { view.keepScreenOn = false }
    }

    val ctx = LocalContext.current
    val backdrop = remember(state.project?.id) { state.project?.let { java.io.File(ctx.filesDir, "projects/${it.id}/thumb.jpg") } }
    Box(Modifier.fillMaxSize()) {
    BlurredBackdrop(backdrop, Modifier.fillMaxSize(), veil = 0.5f)
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        AnimatedContent(
            targetState = when (phase) { is ExportPhase.Rendering -> 1; is ExportPhase.Done -> 2; else -> 0 },
            transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
            label = "phase",
        ) { screen ->
            when (screen) {
                1 -> Rendering((phase as? ExportPhase.Rendering)?.progress ?: 1f) { confirmCancel = true }
                2 -> Done(state.project, (phase as? ExportPhase.Done)?.uri, onHome)
                else -> Setup(state, vm, onBack)
            }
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

@Composable
private fun Setup(state: ExportUiState, vm: ExportViewModel, onBack: () -> Unit) {
    val p = state.project
    val context = LocalContext.current
    val startExport = rememberExportStarter(vm)
    val limits = com.reelcap.app.update.Live.current.limits
    Column(Modifier.fillMaxSize()) {
        SubHeader("Export", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (p != null) {
                Row(Modifier.padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val thumb = remember(p.id) { java.io.File(context.filesDir, "projects/${p.id}/thumb.jpg") }
                    Thumbnail(thumb, Modifier.width(64.dp).aspectRatio(9f / 16f).shadow(10.dp, RCShapes.Tile), RCShapes.Tile)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = RCType.CardTitle, maxLines = 2)
                        VSpacer(4.dp)
                        Text("${Format.duration(p.editedDurationMs)} · ${state.outputSize.first}×${state.outputSize.second}", style = RCType.Meta)
                        Text("About ${Format.bytes(state.estimatedBytes)}", style = RCType.Meta, color = RC.TextTertiary)
                    }
                }
                VSpacer(10.dp)
                Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RCShapes.BigCard, strong = true, elevation = 6.dp).padding(vertical = 16.dp)) {
                SectionLabel("Resolution", Modifier.padding(horizontal = 22.dp))
                VSpacer(10.dp)
                PillSegmented(
                    Resolution.entries.filter { it != Resolution.P2160 || limits.export4k || p.export.resolution == it }, p.export.resolution, vm::setResolution,
                    Modifier.padding(horizontal = 22.dp), label = { it.label },
                )
                VSpacer(20.dp)
                SectionLabel("Frame rate", Modifier.padding(horizontal = 22.dp))
                VSpacer(10.dp)
                PillSegmented(listOf(24, 30, 60).filter { it != 60 || limits.export60 || p.export.fps == 60 }, p.export.fps, vm::setFps, Modifier.padding(horizontal = 22.dp), label = { "$it fps" })
                VSpacer(18.dp)
                ListRow(
                    Lucide.Crop, if (p.isLandscape) "Crop to 9:16" else "Fill 9:16 frame",
                    subtitle = if (p.isLandscape) "Turns your landscape video into a vertical reel" else "Crops to a full-screen vertical reel",
                    trailing = RowTrailing.Toggle(p.fillsVertical, vm::setFillVertical),
                )
                ListRow(Lucide.Volume2, "Keep voice", trailing = RowTrailing.Toggle(p.audio.keepOriginal, vm::setKeepAudio))
                if (p.audio.keepOriginal) {
                    var vol by remember(p.audio.volume) { mutableStateOf(p.audio.volume) }
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 10.dp)) {
                        Row {
                            Text("Voice volume", style = RCType.BodyRow, modifier = Modifier.weight(1f))
                            Text("${(vol * 100).toInt()}%", style = RCType.Body)
                        }
                        com.reelcap.app.ui.components.RCSlider(vol, { vol = it }, 0.2f..2f, onFinished = { vm.setVolume(vol) })
                    }
                }
                if (p.export.resolution == Resolution.P2160) {
                    Text(
                        "4K takes longer and needs a recent phone. If your encoder can't handle it, Edio falls back to 1080p.",
                        style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                    )
                }
                }
            }
        }
        PrimaryButton(
            "Export video", startExport,
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
            enabled = p != null, icon = Lucide.Download,
        )
    }
}

@Composable
private fun Rendering(progress: Float, onCancel: () -> Unit) {
    val animated by animateFloatAsState(progress, tween(250), label = "progress")
    val disc = if (RC.dark) Color.Black.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.6f)
    val track = if (RC.dark) Color.White.copy(alpha = 0.16f) else Color.White
    Column(Modifier.fillMaxSize().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 10.dp.toPx()
                drawCircle(disc, radius = size.minDimension / 2f - stroke)
                drawArc(track, 0f, 360f, false, style = Stroke(stroke))
                drawArc(RC.Accent, -90f, 360f * animated.coerceIn(0f, 1f), false, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(animated * 100).toInt()}%", style = RCType.ScreenTitle.copy(fontSize = 44.sp))
                Text(stageLabel(progress), style = RCType.Meta)
            }
        }
        VSpacer(28.dp)
        Text("Keep Edio open while your reel renders.", style = RCType.Body, textAlign = TextAlign.Center)
        VSpacer(28.dp)
        PrimaryButton("Cancel", onCancel, Modifier.width(180.dp), kind = ButtonKind.Surface)
    }
}

private fun stageLabel(p: Float) = when {
    p < 0.02f -> "Preparing"
    p < 0.97f -> "Rendering captions"
    else -> "Saving to gallery"
}

@Composable
private fun Done(project: Project?, uri: Uri?, onHome: () -> Unit) {
    val context = LocalContext.current
    val haptic = rememberHaptic()
    val pop = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        haptic.tick()
        launch { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
        burst.animateTo(1f, tween(1400, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(uri) {
        RateApp.reelDone(context, (uri ?: return@LaunchedEffect).toString())
        // Once they've seen that it worked.
        delay(2500)
        RateApp.askIfDue(context as? android.app.Activity)
    }
    val pieces = remember {
        val colors = listOf(RC.Accent, RC.AccentSoft, Color(0xFF2F6BFF), Color(0xFFFFD23D), RC.TextPrimary, Color(0xFF3DD6FF))
        List(36) { i -> Triple(i * 10f + Random.nextFloat() * 8f, 0.55f + Random.nextFloat() * 0.6f, colors[i % colors.size]) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val t = burst.value
                val c = center
                pieces.forEach { (angle, speed, color) ->
                    val r = size.minDimension / 2f * speed * t
                    val rad = Math.toRadians(angle.toDouble())
                    val drop = 40.dp.toPx() * t * t
                    val pos = Offset(c.x + (cos(rad) * r).toFloat(), c.y + (sin(rad) * r).toFloat() + drop)
                    drawCircle(color.copy(alpha = (1f - t).coerceIn(0f, 1f)), radius = 4.dp.toPx() * (1f - t * 0.5f), center = pos)
                }
            }
            Box(
                Modifier.size(96.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(RC.Accent),
                contentAlignment = Alignment.Center,
            ) { LIcon(Lucide.Check, null, tint = Color.White, size = 44.dp, strokeWidth = 3f) }
        }
        VSpacer(18.dp)
        Text("Your reel is ready", style = RCType.OnboardTitle, textAlign = TextAlign.Center)
        VSpacer(8.dp)
        Text("Saved to Movies/Edio in your gallery.", style = RCType.OnboardBody, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))
        if (uri != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareTile(Lucide.Instagram, "Instagram", Modifier.weight(1f)) { share(context, uri, INSTAGRAM) }
                ShareTile(Lucide.Tiktok, "TikTok", Modifier.weight(1f)) { share(context, uri, TIKTOK) }
                ShareTile(Lucide.Share2, "More", Modifier.weight(1f)) { share(context, uri, null) }
            }
            VSpacer(12.dp)
        }
        PrimaryButton("Back to home", onHome, Modifier.fillMaxWidth(), kind = ButtonKind.Accent)
        VSpacer(14.dp)
    }
}

@Composable
private fun ShareTile(icon: LucideIcon, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(84.dp).pressScale(onClick = onClick).glass(RCShapes.Card, strong = true, elevation = 4.dp).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        LIcon(icon, null, size = 24.dp)
        VSpacer(8.dp)
        Text(label, style = RCType.NavLabel, color = RC.TextPrimary)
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
