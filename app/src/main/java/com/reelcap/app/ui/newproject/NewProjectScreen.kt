package com.reelcap.app.ui.newproject

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.Language
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.Templates
import com.reelcap.app.data.startStyle
import com.reelcap.app.notify.OnScreen
import com.reelcap.app.ui.components.AlertAction
import com.reelcap.app.ui.components.AppAlert
import com.reelcap.app.ui.components.BackButton
import com.reelcap.app.ui.components.ButtonKind
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.ReelPicture
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.alertBlur
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.settings.Divider
import com.reelcap.app.ui.settings.Group
import com.reelcap.app.ui.settings.OptionSheet
import com.reelcap.app.ui.settings.SRow
import com.reelcap.app.ui.settings.SectionTitle
import com.reelcap.app.ui.settings.languageDetail
import com.reelcap.app.ui.settings.scriptDetail
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.util.Format
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel

/** A video on its way to becoming a reel: how far it is, how it will be edited, and the way into the editor. */
@Composable
fun NewProjectScreen(onBack: () -> Unit, onOpenEditor: (String) -> Unit) {
    val vm: NewProjectViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val project = state.project
    val pick = LocalPickVideo.current
    var sheet by remember { mutableStateOf<String?>(null) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // While this is on the screen, a notification that the reel is ready would only repeat it.
    LifecycleStartEffect(vm) {
        OnScreen.making = vm.id
        onStopOrDispose { if (OnScreen.making == vm.id) OnScreen.making = null }
    }

    var left by remember { mutableStateOf(false) }
    val leave = { if (!left) { left = true; onBack() } }
    // Deleted meanwhile, or opened from an old notification: there is nothing to wait for.
    LaunchedEffect(state.gone) { if (state.gone) leave() }

    val hasThumb = project != null && project.durationMs > 0
    val musicBlocked = state.failed && project?.musicBlocked == true && !state.removing
    val stillMusic = project?.musicRemoved == true
    // Nothing on this screen helps a video that the phone can't read: only another one does.
    val unreadable = state.failed && !state.removing && project?.errorMessage in com.reelcap.app.data.UserErrors.needsAnotherVideo
    val canRemove = com.reelcap.app.update.Live.config.collectAsStateWithLifecycle().value.flags.musicRemoval
    // Taking the music out can work now, or could the last time and stopped half-way.
    val offerRemoval = (canRemove && !stillMusic) || state.removeError != null
    // The music alert pops up by itself once per blocked import (and again if removal fails).
    var alertDismissed by remember(project?.musicRemoved, state.removeError) { mutableStateOf(false) }
    val showAlert = musicBlocked && !alertDismissed && !left
    val removeMusic = { vm.removeMusic() }
    val pickAnother = { vm.discard(); leave(); pick(null) }
    val debugRemove by com.reelcap.app.ui.navigation.DebugNav.removeMusic.collectAsStateWithLifecycle()
    LaunchedEffect(debugRemove, musicBlocked) {
        if (debugRemove && musicBlocked) {
            com.reelcap.app.ui.navigation.DebugNav.removeMusic.value = false
            removeMusic()
        }
    }

    Box(Modifier.fillMaxSize().background(RC.Bg)) {
        Column(Modifier.fillMaxSize().alertBlur(showAlert).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) { BackButton({ leave() }) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val working = !state.done && !state.failed
                Hero(
                    picture = if (hasThumb) vm.thumb() else null,
                    // Wide videos get a wide picture.
                    aspect = if (project == null || !hasThumb) 9f / 16f else (project.displayWidth.toFloat() / project.displayHeight.coerceAtLeast(1)).coerceIn(9f / 16f, 16f / 9f),
                    progress = when {
                        state.done -> null
                        state.removing -> state.removeProgress
                        working -> state.progress
                        else -> 0f
                    },
                    mark = if (state.done) HeroMark.Done else if (state.failed && !state.removing) HeroMark.Stopped else HeroMark.None,
                )
                VSpacer(22.dp)
                Text(
                    when {
                        state.done -> "Ready to edit"
                        state.removing -> "Removing the music"
                        musicBlocked -> if (stillMusic) "Music can still be heard" else "Music found in this video"
                        unreadable -> "This video won't open"
                        state.failed -> "That didn't work"
                        else -> "Making your reel"
                    },
                    style = RCType.OnboardTitle.copy(fontSize = 28.sp, lineHeight = 32.sp), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp),
                )
                VSpacer(8.dp)
                AnimatedContent(
                    when {
                        state.done -> project?.errorMessage ?: project?.let { "${Format.duration(it.editedDurationMs)} · ${it.fileName.ifBlank { "Video" }}" }.orEmpty()
                        state.removing -> state.removeStatus
                        musicBlocked -> state.removeError
                            ?: if (offerRemoval) "Edio only edits voice videos. Remove the music to keep just your voice, then edit."
                            else "Edio only edits voice videos. Pick a video without music."
                        state.failed -> project?.errorMessage ?: "Processing failed."
                        else -> state.status
                    },
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) }, label = "status",
                ) { line ->
                    Text(line, style = RCType.OnboardBody.copy(fontSize = 15.5.sp, lineHeight = 21.sp), textAlign = TextAlign.Center, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 34.dp))
                }
                if (working || state.removing) {
                    VSpacer(18.dp)
                    RCProgressBar(if (state.removing) state.removeProgress else state.progress, Modifier.width(210.dp))
                }
                VSpacer(8.dp)
                AnimatedVisibility(state.loaded && !state.done && !unreadable && state.modelState !is ModelState.Ready, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    ModelDownloadCard(state.model, state.modelState, state.modelPicked, vm::selectModel, vm::downloadModel)
                }
                if (project != null && !musicBlocked && !unreadable) Column(Modifier.padding(horizontal = 18.dp)) {
                    SectionTitle("How it's edited")
                    Group {
                        if (EditStyle.starts.size > 1) {
                            SRow(Lucide.WandSparkles, "Editing style", value = project.startStyle.label, onClick = { sheet = "style" })
                            Divider()
                        }
                        SRow(Lucide.Captions, "Caption style", value = Templates.byId(project.style.templateId)?.name ?: "Custom", onClick = { sheet = "template" })
                        Divider()
                        SRow(Lucide.Globe, "Language", value = project.language.label, onClick = { sheet = "language" })
                        Divider()
                        if (Language.twoScripts(project.language, project.detectedLanguage)) {
                            SRow(Lucide.Languages, "Caption letters", value = project.script.label, onClick = { sheet = "script" })
                            Divider()
                        }
                        SRow(Lucide.Scissors, "Cut silences", subtitle = if (project.allAction && !project.cutSilences) "Off, so the action stays in" else "Pauses are taken out", toggle = project.cutSilences, onToggle = vm::setCutSilences)
                        Divider()
                        SRow(Lucide.ZoomIn, "Auto zoom", subtitle = "Moves in on key words", toggle = project.autoZoom, onToggle = vm::setAutoZoom)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    state.done -> PrimaryButton("Open in editor", onClick = { onOpenEditor(vm.id) }, icon = Lucide.Sparkles)
                    musicBlocked -> {
                        if (offerRemoval) {
                            PrimaryButton(if (state.removeError != null) "Try again" else "Remove music", removeMusic, icon = Lucide.AudioLines)
                            VSpacer(8.dp)
                        }
                        PrimaryButton("Pick another video", pickAnother, kind = if (offerRemoval) ButtonKind.Surface else ButtonKind.Accent, icon = Lucide.FolderOpen)
                    }
                    unreadable -> PrimaryButton("Pick another video", pickAnother, icon = Lucide.FolderOpen)
                    state.failed && !state.removing -> PrimaryButton("Try again", vm::retry, icon = Lucide.RefreshCw)
                    else -> Text(
                        if (state.removing) "This runs on your phone. Your captions start right after." else "You can use other apps. We'll tell you when it's ready.",
                        style = RCType.Meta, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp),
                    )
                }
            }
        }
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
            actions = listOfNotNull(
                if (offerRemoval) AlertAction(if (state.removeError != null) "Try again" else "Remove music", { removeMusic() }, preferred = true) else null,
                AlertAction("Pick another video", { pickAnother() }, preferred = !offerRemoval),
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

private enum class HeroMark { None, Done, Stopped }

/** The video itself, coming into colour as the work gets done, with a tick once it is finished. */
@Composable
private fun Hero(picture: java.io.File?, aspect: Float, progress: Float?, mark: HeroMark) {
    val height = minOf(292f, 300f / aspect)
    Box {
        ReelPicture(
            picture, progress, Modifier.size(width = (height * aspect).dp, height = height.dp), SmoothCorners(26.dp),
            number = mark == HeroMark.None,
        )
        AnimatedVisibility(mark != HeroMark.None, Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 12.dp), enter = scaleIn(spring(dampingRatio = 0.55f, stiffness = 380f)) + fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.size(50.dp).clip(CircleShape).background(RC.Bg).padding(4.dp).clip(CircleShape).background(if (mark == HeroMark.Stopped) RC.Danger else RC.Success),
                contentAlignment = Alignment.Center,
            ) { LIcon(if (mark == HeroMark.Stopped) Lucide.TriangleAlert else Lucide.Check, null, tint = Color.White, size = 21.dp, strokeWidth = 2.8f) }
        }
    }
}

@Composable
private fun ModelDownloadCard(model: WhisperModel, state: ModelState, picked: Boolean, onSelect: (WhisperModel) -> Unit, onDownload: () -> Unit) {
    Column(
        Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp).fillMaxWidth().clip(SmoothCorners(22.dp)).background(RC.Surface).padding(18.dp),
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
        if (picked) {
            PillSegmented(WhisperModel.entries, model, onSelect, label = { it.label }, height = 40.dp)
            VSpacer(14.dp)
        }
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
