package com.reelcap.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.reelcap.app.ui.components.RCSwitch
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
import com.reelcap.app.ui.components.Text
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
fun SettingsScreen(onOpenLegal: (LegalDoc) -> Unit) {
    val vm: SettingsViewModel = hiltViewModel()
    val s by vm.settings.collectAsStateWithLifecycle()
    val modelStates by vm.modelStates.collectAsStateWithLifecycle()
    val isPro by vm.isPro.collectAsStateWithLifecycle()
    val freeAccess by vm.freeAccess.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<SheetKind?>(null) }
    var editingOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(RC.Surface).statusBarsPadding()) {
        Text(
            "Settings",
            style = RCType.ScreenTitle.copy(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.03).em),
            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            VSpacer(8.dp)
            val openPaywall = com.reelcap.app.ui.navigation.LocalOpenPaywall.current
            ProCard(isPro, freeAccess) { if (isPro && !freeAccess) openSubscriptions(context) else openPaywall() }

            GroupLabel("Appearance")
            Group {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(if (RC.dark) Lucide.Moon else Lucide.SunDim)
                    Box(Modifier.width(14.dp))
                    Text("Theme", style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Row(Modifier.clip(RCShapes.Pill).background(RC.Surface).padding(3.dp)) {
                        com.reelcap.app.data.Appearance.entries.forEach { a ->
                            val on = s.appearance == a
                            Text(
                                a.label,
                                style = RCType.NavLabel.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                color = if (on) RC.TextPrimary else RC.TextSecondary,
                                modifier = Modifier.clip(RCShapes.Pill).background(if (on) RC.SegmentThumb else Color.Transparent)
                                    .clickable { vm.setAppearance(a) }.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
            GroupLabel("Captions")
            Group {
                SRow(Lucide.Globe, "Language", value = s.language.label) { sheet = SheetKind.Language }
                SRow(Lucide.Type, "Urdu & Hindi script", value = if (s.script == ScriptMode.ROMAN) "Roman" else "Native") { sheet = SheetKind.Script }
                val modelState = modelStates[s.model]
                SRow(
                    Lucide.Cpu, "Caption quality",
                    value = s.model.label,
                    subtitle = when (modelState) {
                        is ModelState.Ready -> "Ready on this phone"
                        is ModelState.Downloading -> "Setting up ${(modelState.progress * 100).toInt()}%"
                        is ModelState.Failed -> "Setup failed, tap to retry"
                        else -> "Needs a one-time setup (${s.model.sizeLabel})"
                    },
                ) { sheet = SheetKind.Model }
                SRow(Lucide.LayoutTemplate, "Default template", value = Templates.byId(s.defaultTemplateId)?.name ?: "Bold Pop", last = true) { sheet = SheetKind.Template }
            }

            GroupLabel("Editing")
            Group {
                SRow(Lucide.LayoutGrid, "Simple editor", subtitle = "Only the main tools. Turn off to see every tool", toggle = s.simpleEditor, onToggle = vm::setSimpleEditor)
                ExpandHeader(Lucide.SlidersHorizontal, "Editing defaults", "Silence cuts, auto zoom, haptics", editingOpen) { editingOpen = !editingOpen }
                AnimatedVisibility(editingOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column {
                        Divider()
                        SRow(Lucide.Scissors, "Auto cut silences", toggle = s.cutSilences, onToggle = vm::setCutSilences)
                        ThresholdRow(s.silenceThresholdDb, vm::setThreshold)
                        SRow(Lucide.ZoomIn, "Auto zoom", toggle = s.autoZoom, onToggle = vm::setAutoZoom)
                        SRow(Lucide.Vibrate, "Haptic feedback", toggle = s.haptics, onToggle = vm::setHaptics, last = true)
                    }
                }
            }
            VSpacer(10.dp)
            Group {
                ExpandHeader(Lucide.Film, "Export defaults", "${s.defaultResolution.label} · ${s.defaultFps} fps", exportOpen) { exportOpen = !exportOpen }
                AnimatedVisibility(exportOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column {
                        Divider()
                        SRow(Lucide.Film, "Quality", value = s.defaultResolution.label) { sheet = SheetKind.Quality }
                        SRow(Lucide.Gauge, "Frame rate", value = "${s.defaultFps} fps", last = true) { sheet = SheetKind.Fps }
                    }
                }
            }

            GroupLabel("Privacy")
            Group {
                val share by com.reelcap.app.analytics.CloudAnalytics.enabled.collectAsStateWithLifecycle()
                SRow(
                    Lucide.ShieldCheck,
                    "Share anonymous usage",
                    subtitle = "Helps improve Edio. Never your videos or name.",
                    toggle = share,
                    onToggle = com.reelcap.app.analytics.CloudAnalytics::setEnabled,
                    last = true,
                )
            }

            GroupLabel("App updates")
            Group {
                val up by com.reelcap.app.update.AppUpdater.state.collectAsStateWithLifecycle()
                val activity = context as? android.app.Activity
                val u = up
                SRow(
                    if (u is com.reelcap.app.update.UpdateState.Available || u is com.reelcap.app.update.UpdateState.Ready) Lucide.Download else Lucide.RefreshCw,
                    when (u) {
                        is com.reelcap.app.update.UpdateState.Available -> "Update to ${u.versionName.ifBlank { "the new version" }}"
                        is com.reelcap.app.update.UpdateState.Ready -> "Finish updating"
                        else -> "Check for updates"
                    },
                    subtitle = when (u) {
                        is com.reelcap.app.update.UpdateState.Checking -> "Checking…"
                        is com.reelcap.app.update.UpdateState.UpToDate -> "You're on the latest version"
                        is com.reelcap.app.update.UpdateState.Available -> "A new version is ready to download"
                        is com.reelcap.app.update.UpdateState.Downloading -> "Downloading ${(u.progress * 100).toInt()}%"
                        is com.reelcap.app.update.UpdateState.Ready -> "Tap to restart and finish"
                        is com.reelcap.app.update.UpdateState.NeedsPermission -> "Allow installs from Edio, then tap again"
                        is com.reelcap.app.update.UpdateState.Failed -> u.message
                        else -> "You're on version ${BuildConfig.VERSION_NAME}"
                    },
                    last = true,
                ) {
                    when (u) {
                        is com.reelcap.app.update.UpdateState.Available -> activity?.let { com.reelcap.app.update.AppUpdater.start(it) }
                        is com.reelcap.app.update.UpdateState.Ready, is com.reelcap.app.update.UpdateState.NeedsPermission -> activity?.let { com.reelcap.app.update.AppUpdater.install(it) }
                        is com.reelcap.app.update.UpdateState.Downloading, is com.reelcap.app.update.UpdateState.Checking -> Unit
                        else -> { com.reelcap.app.update.AppUpdater.check(); com.reelcap.app.update.Live.refresh(force = true) }
                    }
                }
            }

            GroupLabel("Support")
            Group {
                SRow(Lucide.Star, "Rate Edio") { openStore(context) }
                SRow(Lucide.Mail, "Help & feedback") {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${com.reelcap.app.update.Live.current.links.email}?subject=" + Uri.encode("Edio ${BuildConfig.VERSION_NAME} feedback"))))
                    }.onFailure {
                        // No email app on this phone: show the address instead.
                        android.widget.Toast.makeText(context, com.reelcap.app.update.LiveWords.of("Email us at ${com.reelcap.app.update.Live.current.links.email}"), android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                SRow(Lucide.RotateCcw, "Restore purchases", last = true, onClick = vm::restore)
            }

            GroupLabel("Legal")
            Group {
                SRow(Lucide.ShieldCheck, "Privacy Policy") { onOpenLegal(LegalDoc.Privacy) }
                SRow(Lucide.ScrollText, "Terms of Use", last = true) { onOpenLegal(LegalDoc.Terms) }
            }

            VSpacer(26.dp)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                com.reelcap.app.ui.components.Wordmark(size = 18.sp)
                VSpacer(6.dp)
                Text("Version ${BuildConfig.VERSION_NAME}", style = RCType.Meta, color = RC.TextTertiary)
            }
            VSpacer(com.reelcap.app.ui.components.NavBarClearance + 8.dp)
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
        SheetKind.Quality -> OptionSheet("Default quality", Resolution.entries.filter { it != Resolution.P2160 || com.reelcap.app.update.Live.current.limits.export4k || s.defaultResolution == it }, s.defaultResolution, { it.label }, { vm.setResolution(it); sheet = null }, { sheet = null })
        SheetKind.Fps -> OptionSheet("Default frame rate", listOf(24, 30, 60).filter { it != 60 || com.reelcap.app.update.Live.current.limits.export60 || s.defaultFps == 60 }, s.defaultFps, { "$it fps" }, { vm.setFps(it); sheet = null }, { sheet = null })
        SheetKind.Model -> ModelSheet(s.model, modelStates, vm, onDismiss = { sheet = null })
        null -> Unit
    }
    message?.let { ErrorSheet("Restore purchases", it, onDismiss = vm::clearMessage, icon = Lucide.RotateCcw) }
}

private val GroupShape = RoundedCornerShape(20.dp)

@Composable
private fun GroupLabel(text: String) {
    Text(
        text.uppercase(),
        style = RCType.Section.copy(fontSize = 11.sp, letterSpacing = 0.08.em),
        color = RC.TextTertiary,
        modifier = Modifier.padding(start = 6.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(GroupShape).background(RC.Card).border(1.dp, RC.Border, GroupShape), content = content)
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(start = 58.dp).height(1.dp).background(RC.Divider))
}

@Composable
private fun IconTile(icon: com.reelcap.app.ui.icons.LucideIcon) {
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(RC.Surface), contentAlignment = Alignment.Center) {
        LIcon(icon, null, tint = RC.TextPrimary, size = 16.dp, strokeWidth = 2f)
    }
}

@Composable
private fun SRow(
    icon: com.reelcap.app.ui.icons.LucideIcon,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    toggle: Boolean? = null,
    onToggle: ((Boolean) -> Unit)? = null,
    last: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val click: (() -> Unit)? = onClick ?: if (toggle != null && onToggle != null) ({ onToggle(!toggle) }) else null
    Column {
        Row(
            Modifier.fillMaxWidth()
                .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
                .padding(horizontal = 14.dp, vertical = if (subtitle != null) 11.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon)
            Box(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                if (subtitle != null) Text(subtitle, style = RCType.Meta.copy(fontSize = 12.sp), maxLines = 1)
            }
            when {
                toggle != null && onToggle != null -> RCSwitch(toggle, onToggle, description = title)
                value != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(value, style = RCType.Body.copy(fontSize = 14.sp), color = RC.TextSecondary, maxLines = 1)
                    Box(Modifier.width(4.dp))
                    LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 16.dp)
                }
                else -> LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 16.dp)
            }
        }
        if (!last) Divider()
    }
}

@Composable
private fun ExpandHeader(icon: com.reelcap.app.ui.icons.LucideIcon, title: String, subtitle: String, open: Boolean, onClick: () -> Unit) {
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "chev")
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon)
        Box(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            Text(subtitle, style = RCType.Meta.copy(fontSize = 12.sp), maxLines = 1)
        }
        Box(Modifier.size(28.dp).clip(CircleShape).background(RC.Surface), contentAlignment = Alignment.Center) {
            LIcon(Lucide.ChevronDown, if (open) "Collapse" else "Expand", size = 16.dp, modifier = Modifier.rotate(rot))
        }
    }
}

@Composable
private fun ProCard(isPro: Boolean, freeAccess: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(14.dp, GroupShape, ambientColor = RC.Accent, spotColor = RC.Accent)
            .clip(GroupShape)
            .background(Brush.linearGradient(listOf(Color(0xFFE8412C), Color(0xFFC42614))))
            .pressScale(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            LIcon(Lucide.Crown, null, tint = Color.White, size = 22.dp, strokeWidth = 2f)
        }
        Column(Modifier.weight(1f)) {
            val (title, sub) = when {
                freeAccess -> "Free access is on" to "Everything is unlocked for testing"
                isPro -> "Edio Pro is active" to "Manage your plan in Google Play"
                else -> "Get Edio Pro" to "Unlimited videos. Free plan: ${com.reelcap.app.update.Live.current.free.perWeek} a week"
            }
            Text(title, style = RCType.CardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold), color = Color.White)
            Text(sub, style = RCType.Meta.copy(fontSize = 12.sp), color = Color.White.copy(alpha = 0.85f))
        }
        LIcon(Lucide.ChevronRight, null, tint = Color.White, size = 18.dp)
    }
}

@Composable
private fun ThresholdRow(value: Float, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(start = 58.dp, end = 14.dp, top = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Silence threshold", style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = RC.TextSecondary, modifier = Modifier.weight(1f))
            Text("${local.toInt()} dB", style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = RC.TextPrimary)
        }
        RCSlider(local, { local = it }, -55f..-25f, steps = 29, onFinished = { onChange(local) })
        Text("Lower catches only true silence. Higher also cuts quiet breaths.", style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary)
    }
    Divider()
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
