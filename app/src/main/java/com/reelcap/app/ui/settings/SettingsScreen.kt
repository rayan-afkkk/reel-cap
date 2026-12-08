package com.reelcap.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.BuildConfig
import com.reelcap.app.data.BillingConfig
import com.reelcap.app.data.Language
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.Templates
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.LargeHeader
import com.reelcap.app.ui.components.ListRow
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.RCSlider
import com.reelcap.app.ui.components.RowTrailing
import com.reelcap.app.ui.components.SectionLabel
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.bottomLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCDimens
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel

private enum class SheetKind { Language, Script, Model, Template, Quality, Fps }

@Composable
fun SettingsScreen(onReplayOnboarding: () -> Unit, onOpenLicenses: () -> Unit) {
    val vm: SettingsViewModel = hiltViewModel()
    val s by vm.settings.collectAsStateWithLifecycle()
    val modelStates by vm.modelStates.collectAsStateWithLifecycle()
    val isPro by vm.isPro.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<SheetKind?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LargeHeader("Settings")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ProCard(isPro) { openSubscriptions(context) }

            SectionLabel("Captions")
            ListRow(Lucide.Globe, "Language", trailing = RowTrailing.Value(s.language.label), onClick = { sheet = SheetKind.Language })
            ListRow(Lucide.Type, "Urdu & Hindi script", subtitle = if (s.script == ScriptMode.ROMAN) "Roman letters (yaar ye dekho)" else "Native script (اردو / हिन्दी)", onClick = { sheet = SheetKind.Script })
            val modelState = modelStates[s.model]
            ListRow(
                Lucide.Cpu, "Caption quality",
                subtitle = "${s.model.label} · ${s.model.sizeLabel} · " + when (modelState) {
                    is ModelState.Ready -> "Ready"
                    is ModelState.Downloading -> "Setting up ${(modelState.progress * 100).toInt()}%"
                    is ModelState.Failed -> "Setup failed"
                    else -> "Not set up"
                },
                onClick = { sheet = SheetKind.Model },
            )
            ListRow(Lucide.LayoutTemplate, "Default template", trailing = RowTrailing.Value(Templates.byId(s.defaultTemplateId)?.name ?: "Bold Pop"), onClick = { sheet = SheetKind.Template })

            SectionLabel("Editing")
            ListRow(Lucide.Scissors, "Auto cut silences", trailing = RowTrailing.Toggle(s.cutSilences, vm::setCutSilences))
            ThresholdRow(s.silenceThresholdDb, vm::setThreshold)
            ListRow(Lucide.ZoomIn, "Auto zoom", trailing = RowTrailing.Toggle(s.autoZoom, vm::setAutoZoom))
            ListRow(Lucide.Vibrate, "Haptic feedback", trailing = RowTrailing.Toggle(s.haptics, vm::setHaptics))

            SectionLabel("Export")
            ListRow(Lucide.Film, "Default quality", trailing = RowTrailing.Value(s.defaultResolution.label), onClick = { sheet = SheetKind.Quality })
            ListRow(Lucide.Gauge, "Default frame rate", trailing = RowTrailing.Value("${s.defaultFps} fps"), onClick = { sheet = SheetKind.Fps })

            SectionLabel("About")
            ListRow(Lucide.CirclePlay, "View onboarding again", onClick = onReplayOnboarding)
            ListRow(Lucide.Star, "Rate the app", onClick = { openStore(context) })
            ListRow(Lucide.Mail, "Help & feedback", onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BillingConfig.SUPPORT_EMAIL}?subject=" + Uri.encode("ReelCap ${BuildConfig.VERSION_NAME} feedback"))))
                }
            })
            ListRow(Lucide.FileText, "Open-source licenses", onClick = onOpenLicenses)
            ListRow(Lucide.RotateCcw, "Restore purchases", onClick = vm::restore)
            ListRow(Lucide.Info, "Version", trailing = RowTrailing.Value(BuildConfig.VERSION_NAME), divider = false)
            VSpacer(com.reelcap.app.ui.components.NavBarClearance)
        }
    }

    when (sheet) {
        SheetKind.Language -> OptionSheet("Caption language", Language.entries, s.language, { it.label }, { vm.setLanguage(it); sheet = null }, { sheet = null })
        SheetKind.Script -> OptionSheet(
            "Urdu & Hindi script", ScriptMode.entries, s.script,
            { if (it == ScriptMode.ROMAN) "Roman · yaar ye dekho" else "Native · اردو / हिन्दी" },
            { vm.setScript(it); sheet = null }, { sheet = null },
        )
        SheetKind.Template -> OptionSheet("Default template", Templates.all, Templates.byId(s.defaultTemplateId) ?: Templates.all.first(), { it.name }, { vm.setTemplate(it.id); sheet = null }, { sheet = null })
        SheetKind.Quality -> OptionSheet("Default quality", Resolution.entries, s.defaultResolution, { it.label }, { vm.setResolution(it); sheet = null }, { sheet = null })
        SheetKind.Fps -> OptionSheet("Default frame rate", listOf(24, 30, 60), s.defaultFps, { "$it fps" }, { vm.setFps(it); sheet = null }, { sheet = null })
        SheetKind.Model -> ModelSheet(s.model, modelStates, vm, onDismiss = { sheet = null })
        null -> Unit
    }
    message?.let { ErrorSheet("Restore purchases", it, onDismiss = vm::clearMessage, icon = Lucide.RotateCcw) }
}

@Composable
private fun ProCard(isPro: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = RCDimens.ScreenPadding, vertical = 18.dp)
            .fillMaxWidth()
            .clip(RCShapes.BigCard)
            .background(RC.Surface)
            .border(1.dp, RC.Border, RCShapes.BigCard)
            .pressScale(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(RC.Accent), contentAlignment = Alignment.Center) {
            LIcon(Lucide.Crown, null, tint = Color.White, size = 24.dp, strokeWidth = 2f)
        }
        Column(Modifier.weight(1f)) {
            Text(if (isPro) "ReelCap Pro — Active" else "Upgrade to Pro", style = RCType.CardTitle)
            Text(if (isPro) "4K, every template, no watermark. Manage in Google Play." else "No watermark, 4K, all templates", style = RCType.Meta)
        }
        LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 18.dp)
    }
}

@Composable
private fun ThresholdRow(value: Float, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = RCDimens.ScreenPadding).bottomLine(RC.Border).padding(top = 14.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LIcon(Lucide.AudioWaveform, null, tint = RC.TextOnCard, size = 22.dp)
            Text("Silence threshold", style = RCType.BodyRow, modifier = Modifier.weight(1f))
            Text("${local.toInt()} dB", style = RCType.Body)
        }
        RCSlider(local, { local = it }, -55f..-25f, steps = 29, onFinished = { onChange(local) }, modifier = Modifier.padding(start = 38.dp))
        Text("Lower catches only true silence. Higher also cuts quiet breaths.", style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(start = 38.dp, bottom = 8.dp))
    }
}

@Composable
fun <T> OptionSheet(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    RCBottomSheet(onDismiss = onDismiss) {
        Text(title, style = RCType.SubTitle, modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp))
        options.forEach { o ->
            Row(
                Modifier.fillMaxWidth().pressScale(scaleTo = 0.98f, ripple = true) { onSelect(o) }.padding(horizontal = 22.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label(o), style = RCType.BodyRow, modifier = Modifier.weight(1f), color = if (o == selected) RC.TextPrimary else RC.TextOnCard)
                if (o == selected) LIcon(Lucide.Check, null, tint = RC.Accent, size = 20.dp, strokeWidth = 2.4f)
            }
        }
    }
}

@Composable
private fun ModelSheet(selected: WhisperModel, states: Map<WhisperModel, ModelState>, vm: SettingsViewModel, onDismiss: () -> Unit) {
    RCBottomSheet(onDismiss = onDismiss) {
        Text("Caption quality", style = RCType.SubTitle, modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp))
        Text("Higher quality is more accurate, especially for Urdu and Hinglish, but takes longer to process.", style = RCType.Body, modifier = Modifier.padding(horizontal = 22.dp))
        VSpacer(10.dp)
        WhisperModel.entries.forEach { m ->
            val st = states[m] ?: ModelState.NotDownloaded
            val isSel = m == selected
            Column(
                Modifier
                    .padding(horizontal = 22.dp, vertical = 5.dp)
                    .fillMaxWidth()
                    .clip(RCShapes.Card)
                    .background(if (isSel) RC.AccentTint else RC.SurfaceRaised)
                    .border(if (isSel) 1.5.dp else 1.dp, if (isSel) RC.Accent else RC.Border, RCShapes.Card)
                    .pressScale(scaleTo = 0.98f) { vm.setModel(m) }
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${m.label} · ${m.sizeLabel}", style = RCType.BodyRow)
                        Text(m.blurb, style = RCType.Meta)
                    }
                    when (st) {
                        is ModelState.Ready -> Text("Delete", style = RCType.Button, color = RC.Danger, modifier = Modifier.pressScale { vm.deleteModel(m) }.padding(8.dp))
                        is ModelState.Downloading -> Text("Cancel", style = RCType.Button, color = RC.TextSecondary, modifier = Modifier.pressScale { vm.cancelDownload(m) }.padding(8.dp))
                        else -> Text("Get", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale { vm.download(m) }.padding(8.dp))
                    }
                }
                when (st) {
                    is ModelState.Downloading -> { VSpacer(8.dp); RCProgressBar(st.progress); VSpacer(4.dp); Text("${Format.bytes(st.downloadedBytes)} of ${Format.bytes(st.totalBytes)}", style = RCType.Meta) }
                    is ModelState.Failed -> { VSpacer(4.dp); Text(st.message, style = RCType.Meta, color = RC.Danger) }
                    is ModelState.Ready -> { VSpacer(4.dp); Text("Ready · ${Format.bytes(st.sizeBytes)}", style = RCType.Meta, color = RC.Success) }
                    else -> Unit
                }
            }
        }
        VSpacer(12.dp)
    }
}

private fun openStore(context: Context) {
    val pkg = context.packageName.removeSuffix(".debug")
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))) }
        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))) } }
}

private fun openSubscriptions(context: Context) {
    val pkg = context.packageName.removeSuffix(".debug")
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions?package=$pkg")))
    }
}
