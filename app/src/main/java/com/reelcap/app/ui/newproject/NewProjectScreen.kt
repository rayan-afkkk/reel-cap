package com.reelcap.app.ui.newproject

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.reelcap.app.ui.components.BlurredBackdrop
import com.reelcap.app.ui.components.glass
import com.reelcap.app.ui.components.glassDark
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.Language
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Templates
import com.reelcap.app.data.startStyle
import com.reelcap.app.ui.components.AlertAction
import com.reelcap.app.ui.components.AppAlert
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.alertBlur
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.SectionLabel
import com.reelcap.app.ui.components.SubHeader
import com.reelcap.app.ui.components.Thumbnail
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.settings.OptionSheet
import com.reelcap.app.ui.settings.languageDetail
import com.reelcap.app.ui.settings.scriptDetail
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCDimens
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel

private val steps = listOf("Extracting audio", "Generating word timings", "Detecting silences and key words", "Applying caption template")

@Composable
fun NewProjectScreen(onBack: () -> Unit, onOpenEditor: (String) -> Unit) {
    val vm: NewProjectViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val project = state.project
    var sheet by remember { mutableStateOf<String?>(null) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val hasThumb = project != null && project.durationMs > 0
    val musicBlocked = state.failed && project?.musicBlocked == true
    // The music alert pops up by itself once per blocked import (and again if removal fails).
    var alertDismissed by remember(project?.musicRemoved, state.removeError) { mutableStateOf(false) }
    val showAlert = musicBlocked && !state.removing && !alertDismissed
    val removeMusic = { vm.removeMusic() }
    val pickAnother = { vm.discard(); onBack() }
    val debugRemove by com.reelcap.app.ui.navigation.DebugNav.removeMusic.collectAsStateWithLifecycle()
    LaunchedEffect(debugRemove, musicBlocked) {
        if (debugRemove && musicBlocked) {
            com.reelcap.app.ui.navigation.DebugNav.removeMusic.value = false
            removeMusic()
        }
    }
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().alertBlur(showAlert)) {
    BlurredBackdrop(if (hasThumb) vm.thumb() else null, Modifier.fillMaxSize(), veil = 0.55f)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).pressScale(scaleTo = 0.9f, onClick = onBack).glass(CircleShape), contentAlignment = Alignment.Center) {
                LIcon(Lucide.ChevronLeft, "Back", size = 22.dp)
            }
            Text(
                when {
                    state.done -> "Ready to edit"
                    state.removing -> "Removing the music"
                    state.failed -> "This one needs you"
                    else -> "Making your reel"
                },
                style = RCType.CardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold),
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // Video hero
            Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    Thumbnail(
                        if (hasThumb) vm.thumb() else null,
                        Modifier.size(width = 132.dp, height = 228.dp).shadow(18.dp, SmoothCorners(18.dp)),
                        SmoothCorners(18.dp),
                    )
                    if (!state.done && !state.failed) Box(
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).glassDark(RCShapes.Pill).padding(horizontal = 12.dp, vertical = 5.dp),
                    ) { Text("${(state.progress * 100).toInt()}%", style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = Color.White) }
                }
                VSpacer(12.dp)
                Text(
                    project?.fileName?.ifBlank { null } ?: "Video", style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 40.dp),
                )
                Text(
                    if (project == null || project.durationMs == 0L) "Importing…"
                    else "${Format.duration(project.durationMs)} · ${project.displayWidth}×${project.displayHeight} · ${Format.bytes(project.sizeBytes)}",
                    style = RCType.Meta,
                )
            }

            AnimatedVisibility(state.modelState !is ModelState.Ready, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                ModelDownloadCard(state.model, state.modelState, vm::selectModel, vm::downloadModel)
            }

            // Progress card
            if (state.removing) RemovingMusicCard(state.removeStatus, state.removeProgress)
            else Column(
                Modifier.padding(horizontal = RCDimens.ScreenPadding, vertical = 10.dp).fillMaxWidth()
                    .glass(RCShapes.BigCard, strong = true, elevation = 6.dp).padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.status, style = RCType.CardTitle.copy(fontSize = 16.sp), modifier = Modifier.weight(1f))
                    Text("${(state.progress * 100).toInt()}%", style = RCType.CardTitle.copy(fontSize = 16.sp), color = if (state.done) RC.Success else RC.AccentSoft)
                }
                VSpacer(12.dp)
                RCProgressBar(state.progress, color = if (state.done) RC.Success else RC.Accent)
                VSpacer(16.dp)
                steps.forEachIndexed { i, label ->
                    val stepState = when {
                        state.failed && i == state.step -> StepState.Failed
                        i < state.step || state.done -> StepState.Done
                        i == state.step -> StepState.Current
                        else -> StepState.Upcoming
                    }
                    StepRow(label, stepState)
                }
                if (musicBlocked) {
                    VSpacer(12.dp)
                    MusicBlockedCard(project?.musicRemoved == true, state.removeError, removeMusic, pickAnother, canRemove = com.reelcap.app.update.Live.current.flags.musicRemoval)
                } else if (state.failed) {
                    VSpacer(10.dp)
                    Text(project?.errorMessage ?: "Processing failed.", style = RCType.Body, color = RC.Danger)
                    VSpacer(12.dp)
                    PrimaryButton("Try again", vm::retry, kind = com.reelcap.app.ui.components.ButtonKind.Surface, icon = Lucide.RefreshCw)
                }
                if (state.done && project?.errorMessage != null) {
                    VSpacer(10.dp)
                    Text(project.errorMessage, style = RCType.Meta)
                }
            }

            // Options
            if (project != null) Column(
                Modifier.padding(horizontal = RCDimens.ScreenPadding, vertical = 10.dp).fillMaxWidth()
                    .glass(RCShapes.BigCard, strong = true, elevation = 6.dp).padding(vertical = 6.dp),
            ) {
                if (EditStyle.starts.size > 1) {
                    ListRow(Lucide.WandSparkles, "Editing style", trailing = RowTrailing.Value(project.startStyle.label), onClick = { sheet = "style" })
                }
                ListRow(Lucide.Globe, "Language", trailing = RowTrailing.Value(project.language.label), onClick = { sheet = "language" })
                if (Language.twoScripts(project.language, project.detectedLanguage)) {
                    ListRow(Lucide.Languages, "Caption letters", trailing = RowTrailing.Value(project.script.label), onClick = { sheet = "script" })
                }
                ListRow(Lucide.Captions, "Caption style", trailing = RowTrailing.Value(Templates.byId(project.style.templateId)?.name ?: "Custom"), onClick = { sheet = "template" })
                ListRow(Lucide.Scissors, "Cut silences", trailing = RowTrailing.Toggle(project.cutSilences, vm::setCutSilences))
                ListRow(Lucide.ZoomIn, "Auto zoom", trailing = RowTrailing.Toggle(project.autoZoom, vm::setAutoZoom), divider = false)
            }
            VSpacer(16.dp)
        }
        Box(Modifier.padding(horizontal = RCDimens.ScreenPadding, vertical = 12.dp)) {
            PrimaryButton("Open in editor", onClick = { onOpenEditor(vm.id) }, enabled = state.done, icon = Lucide.Sparkles)
        }
    }
    }
    val stillMusic = project?.musicRemoved == true
    val canRemove = com.reelcap.app.update.Live.config.collectAsStateWithLifecycle().value.flags.musicRemoval
    AppAlert(
        visible = showAlert,
        icon = Lucide.VolumeX,
        iconTint = RC.Danger,
        title = when {
            state.removeError != null -> "Couldn't remove the music"
            stillMusic -> "There's still music in this video"
            else -> "Music isn't allowed on Edio"
        },
        message = when {
            state.removeError != null -> "${state.removeError} You can try again, or pick a different video."
            stillMusic -> "We took out what we could, but music can still be heard. Pick a video without music to edit it on Edio."
            !canRemove -> "This video has music, and Edio only edits voice videos. Pick a video without music. " +
                "If you want music later, you can add it in another app after you export."
            else -> "This video has music, and Edio only edits voice videos. Remove the music right here to keep just your voice, then edit. " +
                "If you want music later, you can add it in another app after you export."
        },
        actions = if ((stillMusic || !canRemove) && state.removeError == null) listOf(
            AlertAction("Pick another video", { pickAnother() }, preferred = true),
            AlertAction("Cancel", { alertDismissed = true }),
        ) else listOf(
            AlertAction(if (state.removeError != null) "Try again" else "Remove music", { removeMusic() }, preferred = true),
            AlertAction("Pick another video", { pickAnother() }),
            AlertAction("Cancel", { alertDismissed = true }),
        ),
        onDismiss = { alertDismissed = true },
    )
    }

    when (sheet) {
        "language" -> OptionSheet(
            "Caption language", Language.entries, project?.language ?: Language.AUTO, { it.label }, { vm.setLanguage(it); sheet = null }, { sheet = null },
            detail = ::languageDetail,
        )
        "script" -> OptionSheet(
            "Caption letters", ScriptMode.entries, project?.script ?: ScriptMode.ROMAN, { it.label }, { vm.setScript(it); sheet = null }, { sheet = null },
            detail = ::scriptDetail,
        )
        "style" -> com.reelcap.app.ui.templates.EditStyleSheet(project?.startStyle ?: EditStyle.CREATOR, { vm.setEditStyle(it); sheet = null }, { sheet = null })
        "template" -> com.reelcap.app.ui.templates.TemplateSheet(
            "Caption style", (Templates.byId(project?.style?.templateId) ?: Templates.all.first()).id, { vm.setTemplate(it.id); sheet = null }, { sheet = null },
        )
    }
}

private enum class StepState { Done, Current, Upcoming, Failed }

@Composable
private fun StepRow(label: String, state: StepState) {
    val color by animateColorAsState(
        when (state) {
            StepState.Done -> RC.TextPrimary
            StepState.Current -> RC.TextPrimary
            StepState.Upcoming -> RC.TextTertiary
            StepState.Failed -> RC.Danger
        },
        label = "stepColor",
    )
    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            when (state) {
                StepState.Done -> Box(Modifier.size(20.dp).clip(CircleShape).background(RC.Success), contentAlignment = Alignment.Center) {
                    LIcon(Lucide.Check, null, tint = Color.White, size = 13.dp, strokeWidth = 3f)
                }
                StepState.Current -> {
                    val pulse = rememberInfiniteTransition(label = "pulse")
                    val s by pulse.animateFloat(0.7f, 1.6f, infiniteRepeatable(tween(900), RepeatMode.Restart), label = "s")
                    Box(Modifier.size(12.dp).graphicsLayer { scaleX = s; scaleY = s; alpha = (1.6f - s) / 0.9f }.clip(CircleShape).background(RC.Accent.copy(alpha = 0.5f)))
                    Box(Modifier.size(10.dp).clip(CircleShape).background(RC.Accent))
                }
                StepState.Upcoming -> Box(Modifier.size(10.dp).clip(CircleShape).border(1.5.dp, RC.TextTertiary, CircleShape))
                StepState.Failed -> LIcon(Lucide.TriangleAlert, null, tint = RC.Danger, size = 18.dp)
            }
        }
        Box(Modifier.width(12.dp))
        Text(label, style = RCType.Body, color = color)
    }
}

@Composable
fun ModelDownloadCard(model: WhisperModel, state: ModelState, onSelect: (WhisperModel) -> Unit, onDownload: () -> Unit) {
    Column(
        Modifier.padding(horizontal = RCDimens.ScreenPadding, vertical = 10.dp).fillMaxWidth()
            .clip(RCShapes.BigCard).background(RC.AccentTint).border(1.dp, RC.AccentBorder, RCShapes.BigCard).padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LIcon(Lucide.Download, null, tint = RC.Accent, size = 22.dp)
            Box(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Finishing setup", style = RCType.BodyRow)
                Text("One-time setup · ${model.sizeLabel}. Your captions start automatically after.", style = RCType.Meta)
            }
        }
        VSpacer(14.dp)
        PillSegmented(WhisperModel.entries, model, onSelect, label = { it.label }, height = 40.dp)
        VSpacer(14.dp)
        when (state) {
            is ModelState.Downloading -> {
                RCProgressBar(state.progress)
                VSpacer(6.dp)
                Text("${(state.progress * 100).toInt()}% · ${Format.bytes(state.downloadedBytes)} of ${Format.bytes(state.totalBytes)}", style = RCType.Meta)
            }
            is ModelState.Failed -> {
                Text(state.message, style = RCType.Meta, color = RC.Danger)
                VSpacer(10.dp)
                PrimaryButton("Try again", onDownload, icon = Lucide.RefreshCw)
            }
            else -> PrimaryButton("Finish setup", onDownload, icon = Lucide.Download)
        }
    }
}

/** Shown when the imported video has music: Edio only edits voice videos. */
@Composable
private fun MusicBlockedCard(stillMusic: Boolean, error: String?, onRemove: () -> Unit, onPickAnother: () -> Unit, canRemove: Boolean = true) {
    Column(
        Modifier.fillMaxWidth().clip(SmoothCorners(16.dp)).background(RC.Danger.copy(alpha = 0.1f)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(RC.Danger.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                LIcon(Lucide.VolumeX, null, size = 18.dp, tint = RC.Danger)
            }
            Text(
                if (stillMusic) "Music can still be heard" else "Music found in this video",
                style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 10.dp),
            )
        }
        VSpacer(8.dp)
        Text(
            error ?: if (stillMusic || !canRemove) "Edio only edits voice videos. Pick a video without music."
            else "Edio only edits voice videos. Remove the music to keep just your voice, then edit.",
            style = RCType.Body,
        )
        VSpacer(12.dp)
        if ((!stillMusic && canRemove) || error != null) {
            PrimaryButton(if (error != null) "Try again" else "Remove music", onRemove, icon = Lucide.VolumeX)
            VSpacer(8.dp)
        }
        PrimaryButton("Pick another video", onPickAnother, kind = com.reelcap.app.ui.components.ButtonKind.Surface, icon = Lucide.FolderOpen)
    }
}

@Composable
private fun RemovingMusicCard(status: String, progress: Float) {
    Column(
        Modifier.padding(horizontal = RCDimens.ScreenPadding, vertical = 10.dp).fillMaxWidth()
            .glass(RCShapes.BigCard, strong = true, elevation = 6.dp).padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(RC.AccentTint), contentAlignment = Alignment.Center) {
                LIcon(Lucide.AudioLines, null, size = 18.dp, tint = RC.Accent)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(status, style = RCType.CardTitle.copy(fontSize = 16.sp))
                Text("Keeping just your voice", style = RCType.Meta)
            }
            Text("${(progress * 100).toInt()}%", style = RCType.CardTitle.copy(fontSize = 16.sp), color = RC.AccentSoft)
        }
        VSpacer(12.dp)
        RCProgressBar(progress, color = RC.Accent)
        VSpacer(10.dp)
        Text("This runs on your phone. Your captions start right after.", style = RCType.Meta)
    }
}
