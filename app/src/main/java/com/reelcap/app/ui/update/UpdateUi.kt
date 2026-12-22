package com.reelcap.app.ui.update

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import com.reelcap.app.ui.components.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.ui.components.AlertAction
import com.reelcap.app.ui.components.AppAlert
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.update.AppUpdater
import com.reelcap.app.update.Live
import com.reelcap.app.update.UpdateSource
import com.reelcap.app.update.UpdateState

/**
 * App updates on top of everything: an alert when a new version is out, a small progress pill while
 * it downloads, "restart to finish", and a full screen when live config says this version must update.
 * [optionalPrompts] is false during onboarding and the paywall, so only required updates show there.
 */
@Composable
fun UpdateOverlay(optionalPrompts: Boolean) {
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    val live by Live.config.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    val required = AppUpdater.versionCode < live.minVersionCode
    var hidden by remember { mutableStateOf<UpdateState?>(null) }

    if (required) {
        RequiredUpdateScreen(state, activity)
        return
    }
    val prompts = optionalPrompts && live.flags.updatePrompts
    val s = state
    val showAvailable = prompts && s is UpdateState.Available && !AppUpdater.isSkipped(s.versionCode) && hidden != s
    val showReady = prompts && s is UpdateState.Ready && s.source == UpdateSource.PLAY && hidden != s

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            s is UpdateState.Downloading || s is UpdateState.NeedsPermission,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
        ) {
            val p = (s as? UpdateState.Downloading)?.progress
            Row(
                Modifier.widthIn(max = 320.dp).shadow(16.dp, RCShapes.Pill).clip(RCShapes.Pill).background(RC.TextPrimary)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LIcon(Lucide.Download, null, tint = RC.OnInk, size = 16.dp)
                Text(
                    if (p != null) "Downloading update · ${(p * 100).toInt()}%" else "Allow installs from Edio to finish",
                    style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.OnInk, modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
    }

    AppAlert(
        visible = showAvailable,
        icon = Lucide.Sparkles,
        title = "A new version of Edio is here",
        message = (s as? UpdateState.Available)?.let { a ->
            val what = if (a.notes.isEmpty()) "Fixes and improvements to make editing smoother." else a.notes.joinToString("\n") { "• $it" }
            if (a.versionName.isNotBlank()) "Version ${a.versionName}\n\n$what" else what
        } ?: "",
        actions = listOf(
            AlertAction("Update now", { activity?.let { AppUpdater.start(it) }; hidden = s }, preferred = true),
            AlertAction("Later", { (s as? UpdateState.Available)?.let { AppUpdater.skip(it.versionCode) }; hidden = s }),
        ),
        onDismiss = { hidden = s },
    )
    AppAlert(
        visible = showReady,
        icon = Lucide.RefreshCw,
        title = "Update ready",
        message = "Restart Edio to finish updating. Your projects are saved.",
        actions = listOf(
            AlertAction("Restart now", { activity?.let { AppUpdater.install(it) } }, preferred = true),
            AlertAction("Later", { hidden = s }),
        ),
        onDismiss = { hidden = s },
    )
    AppAlert(
        visible = optionalPrompts && s is UpdateState.Failed,
        icon = Lucide.TriangleAlert,
        iconTint = RC.Danger,
        title = "Update didn't finish",
        message = (s as? UpdateState.Failed)?.message ?: "",
        actions = listOf(AlertAction("OK", { AppUpdater.dismissFailure() }, preferred = true)),
        onDismiss = { AppUpdater.dismissFailure() },
    )
}

/** This version is too old (live config): nothing else until it updates. */
@Composable
private fun RequiredUpdateScreen(state: UpdateState, activity: Activity?) {
    LaunchedEffect(Unit) { if (state is UpdateState.Idle || state is UpdateState.UpToDate || state is UpdateState.CheckFailed) AppUpdater.check() }
    Column(
        Modifier.fillMaxSize().background(RC.Bg).clickable(remember { MutableInteractionSource() }, null) { }
            .statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(RC.AccentTint), contentAlignment = Alignment.Center) {
            LIcon(Lucide.Download, null, tint = RC.Accent, size = 36.dp)
        }
        VSpacer(22.dp)
        Text("Time to update Edio", style = RCType.SubTitle.copy(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center)
        VSpacer(10.dp)
        Text(
            "This version is too old to keep working. Update to keep editing. It only takes a moment, and your projects stay right where they are.",
            style = RCType.Body, color = RC.TextSecondary, textAlign = TextAlign.Center,
        )
        VSpacer(28.dp)
        when (state) {
            is UpdateState.Downloading -> {
                RCProgressBar(state.progress, color = RC.Accent)
                VSpacer(10.dp)
                Text("Downloading · ${(state.progress * 100).toInt()}%", style = RCType.Meta)
            }
            is UpdateState.Available -> PrimaryButton("Update now", { activity?.let { AppUpdater.start(it) } }, icon = Lucide.Download)
            is UpdateState.Ready -> PrimaryButton(if (state.source == UpdateSource.PLAY) "Restart to finish" else "Install update", { activity?.let { AppUpdater.install(it) } }, icon = Lucide.RefreshCw)
            is UpdateState.NeedsPermission -> {
                Text("Allow installs from Edio in the screen that opened, then come back.", style = RCType.Meta, textAlign = TextAlign.Center)
                VSpacer(12.dp)
                PrimaryButton("Try again", { activity?.let { AppUpdater.install(it) } }, icon = Lucide.RefreshCw)
            }
            is UpdateState.Checking -> Text("Looking for the new version…", style = RCType.Meta)
            else -> {
                if (state is UpdateState.Failed) { Text(state.message, style = RCType.Meta, color = RC.Danger, textAlign = TextAlign.Center); VSpacer(12.dp) }
                PrimaryButton("Check again", { AppUpdater.check() }, icon = Lucide.RefreshCw)
            }
        }
    }
}

/** A message from the Edio team on Home, sent over the air. Dismissed for good with the ×. */
@Composable
fun AnnouncementCard(modifier: Modifier = Modifier) {
    val live by Live.config.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE) }
    var dismissed by remember { mutableStateOf(prefs.getStringSet("dismissed_announcements", emptySet()).orEmpty()) }
    val a = live.announcement?.takeIf { it.id !in dismissed && it.title.isNotBlank() && it.activeNow(AppUpdater.versionCode) } ?: return
    Row(
        modifier.fillMaxWidth().clip(RCShapes.BigCard).background(RC.AccentTint).padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(RC.Accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            LIcon(Lucide.Sparkles, null, tint = RC.Accent, size = 17.dp)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
            Text(a.title.take(60), style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
            if (a.message.isNotBlank()) Text(a.message.take(240), style = RCType.Meta, color = RC.TextSecondary)
        }
        Box(
            Modifier.size(32.dp).clip(CircleShape).clickable {
                dismissed = dismissed + a.id
                prefs.edit().putStringSet("dismissed_announcements", dismissed).apply()
            },
            contentAlignment = Alignment.Center,
        ) { LIcon(Lucide.X, "Dismiss", tint = RC.TextSecondary, size = 16.dp) }
    }
}
