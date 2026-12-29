package com.reelcap.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.BuildConfig
import com.reelcap.app.analytics.CloudAnalytics
import com.reelcap.app.data.Appearance
import com.reelcap.app.data.CaptionTemplate
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.Language
import com.reelcap.app.data.Resolution
import com.reelcap.app.data.ScriptMode
import com.reelcap.app.data.Settings
import com.reelcap.app.data.Templates
import com.reelcap.app.ui.components.ConfirmDialog
import com.reelcap.app.ui.components.ErrorSheet
import com.reelcap.app.ui.components.LargeHeader
import com.reelcap.app.ui.components.NavBarClearance
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCProgressBar
import com.reelcap.app.ui.components.RCSlider
import com.reelcap.app.ui.components.RCSwitch
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TextInputDialog
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.Wordmark
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.navigation.LocalFreeLeft
import com.reelcap.app.ui.navigation.LocalOpenPaywall
import com.reelcap.app.ui.templates.EditStylePicker
import com.reelcap.app.ui.templates.TemplatePreview
import com.reelcap.app.ui.templates.TemplateSheet
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.update.AppUpdater
import com.reelcap.app.update.Live
import com.reelcap.app.update.LiveWords
import com.reelcap.app.update.UpdateState
import com.reelcap.app.util.Format
import com.reelcap.app.whisper.ModelState
import com.reelcap.app.whisper.WhisperModel

private enum class SheetKind { Language, Script, Model, Template }

@Composable
fun SettingsScreen(onOpenLegal: (LegalDoc) -> Unit, onOpenUsage: () -> Unit) {
    val vm: SettingsViewModel = hiltViewModel()
    val s by vm.settings.collectAsStateWithLifecycle()
    val modelStates by vm.modelStates.collectAsStateWithLifecycle()
    val isPro by vm.isPro.collectAsStateWithLifecycle()
    val hasAi by vm.hasAi.collectAsStateWithLifecycle()
    val freeAccess by vm.freeAccess.collectAsStateWithLifecycle()
    val reviewAccess by vm.reviewAccess.collectAsStateWithLifecycle()
    var enteringCode by rememberSaveable { mutableStateOf(false) }
    val message by vm.message.collectAsStateWithLifecycle()
    // Templates can arrive over the air: re-read the default look when they do.
    @Suppress("UNUSED_VARIABLE") val live = Live.config.collectAsStateWithLifecycle().value
    val context = LocalContext.current
    val openPaywall = LocalOpenPaywall.current
    var sheet by rememberSaveable { mutableStateOf<SheetKind?>(null) }
    var styleOpen by rememberSaveable { mutableStateOf(false) }
    var editingOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    val template = Templates.byId(s.defaultTemplateId) ?: Templates.all.first()

    Column(Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding()) {
        LargeHeader("Settings")
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Side, end = Side, top = 16.dp, bottom = NavBarClearance + 8.dp),
        ) {
            item(key = "plan") {
                PlanCard(isPro, hasAi, freeAccess, reviewAccess, onPlans = openPaywall, onManage = { openSubscriptions(context) })
                VSpacer(10.dp)
                val used by vm.usage.collectAsStateWithLifecycle()
                Group {
                    SRow(
                        Lucide.Gauge, "Usage",
                        subtitle = if (hasAi) "${vm.scenesLeft(used)} of ${Live.current.ai.scenes} AI scenes left this month" else "What you've used on your plan",
                        onClick = onOpenUsage,
                    )
                    // On Pro: the one plan above theirs, which "Manage" (Google Play) can't show.
                    if (isPro && !hasAi && Live.current.ai.on) {
                        Divider()
                        SRow(Lucide.Sparkles, "Add AI editing", subtitle = "Ask for a change and ${Live.current.ai.safeName} makes it", onClick = openPaywall)
                    }
                }
            }

            item(key = "editing") {
                SectionTitle("Editing")
                Group {
                    if (EditStyle.starts.size > 1) {
                        ExpandHeader(Lucide.Clapperboard, "Editing style", s.editStyle.label, styleOpen) { styleOpen = !styleOpen }
                        Expand(styleOpen) {
                            EditStylePicker(s.editStyle, vm.renderer, Modifier.padding(horizontal = 9.dp), onPick = vm::setEditStyle)
                            Text(
                                "Used for new videos. To switch one you already have, open it and tap Looks.",
                                style = RCType.Meta, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                            )
                        }
                        Divider()
                    }
                    SRow(Lucide.LayoutGrid, "Simple editor", subtitle = if (s.simpleEditor) "Only the main tools are shown" else "Every tool is shown", toggle = s.simpleEditor, onToggle = vm::setSimpleEditor)
                    Divider()
                    ExpandHeader(Lucide.WandSparkles, "Automatic edits", automaticLine(s), editingOpen) { editingOpen = !editingOpen }
                    Expand(editingOpen) {
                        Divider()
                        SRow(Lucide.Scissors, "Cut silences", subtitle = "Removes the gaps between sentences", toggle = s.cutSilences, onToggle = vm::setCutSilences)
                        if (s.cutSilences) ThresholdRow(s.silenceThresholdDb, vm::setThreshold)
                        Divider()
                        SRow(Lucide.ZoomIn, "Auto zoom", subtitle = "Pushes in on the words that matter", toggle = s.autoZoom, onToggle = vm::setAutoZoom)
                    }
                    Divider()
                    ExpandHeader(Lucide.Film, "Export quality", "${s.defaultResolution.label} at ${s.defaultFps} fps", exportOpen) { exportOpen = !exportOpen }
                    Expand(exportOpen) {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                            val limits = Live.current.limits
                            FieldLabel("Resolution")
                            PillSegmented(
                                Resolution.entries.filter { it != Resolution.P2160 || limits.export4k || s.defaultResolution == it },
                                s.defaultResolution, { vm.setResolution(it) }, label = { it.label }, height = 42.dp,
                            )
                            VSpacer(14.dp)
                            FieldLabel("Frame rate")
                            PillSegmented(
                                listOf(24, 30, 60).filter { it != 60 || limits.export60 || s.defaultFps == 60 },
                                s.defaultFps, { vm.setFps(it) }, label = { "$it fps" }, height = 42.dp,
                            )
                        }
                    }
                    Divider()
                    SRow(Lucide.Vibrate, "Vibration", subtitle = "A light tap when things snap or switch", toggle = s.haptics, onToggle = vm::setHaptics)
                }
            }

            item(key = "captions") {
                SectionTitle("Captions")
                LookCard(template, vm.renderer) { sheet = SheetKind.Template }
                VSpacer(10.dp)
                Group {
                    SRow(Lucide.Globe, "Language", value = s.language.label) { sheet = SheetKind.Language }
                    Divider()
                    if (Language.twoScripts(s.language)) {
                        SRow(Lucide.Languages, "Caption letters", value = s.script.label) { sheet = SheetKind.Script }
                        Divider()
                    }
                    SRow(Lucide.AudioLines, "Caption quality", subtitle = qualityLine(s.model, modelStates[s.model]), value = s.model.label) { sheet = SheetKind.Model }
                }
            }

            item(key = "look") {
                SectionTitle("Appearance")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Appearance.entries.forEach { a -> ThemeTile(a, s.appearance == a, Modifier.weight(1f)) { vm.setAppearance(a) } }
                }
            }

            item(key = "help") {
                SectionTitle("Help")
                Group {
                    SRow(Lucide.Mail, "Contact support", subtitle = Live.current.links.email) { emailSupport(context) }
                    Divider()
                    SRow(Lucide.Star, "Rate Edio") { openStore(context) }
                    Divider()
                    SRow(Lucide.RotateCcw, "Restore purchases", onClick = { vm.restore() })
                    Divider()
                    SRow(Lucide.Key, "Enter code", subtitle = "For Google Play reviewers", onClick = { enteringCode = true })
                }
            }

            item(key = "about") {
                SectionTitle("Privacy and updates")
                Group {
                    val share by CloudAnalytics.enabled.collectAsStateWithLifecycle()
                    SRow(
                        Lucide.Activity, "Share anonymous usage", subtitle = "Never your videos, words or name",
                        toggle = share, onToggle = CloudAnalytics::setEnabled,
                    )
                    Divider()
                    UpdateRow()
                    Divider()
                    SRow(Lucide.ShieldCheck, "Privacy Policy") { onOpenLegal(LegalDoc.Privacy) }
                    Divider()
                    SRow(Lucide.ScrollText, "Terms of Use") { onOpenLegal(LegalDoc.Terms) }
                }
            }

            item(key = "foot") {
                Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Wordmark(size = 20.sp)
                    VSpacer(4.dp)
                    Text("Version ${BuildConfig.VERSION_NAME}", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
                }
            }
        }
    }

    val close = { sheet = null }
    when (sheet) {
        SheetKind.Language -> OptionSheet(
            "Caption language", Language.entries, s.language, { it.label }, { vm.setLanguage(it); close() }, close,
            detail = ::languageDetail,
        )
        SheetKind.Script -> OptionSheet(
            "Caption letters", ScriptMode.entries, s.script, { it.label }, { vm.setScript(it); close() }, close,
            detail = ::scriptDetail,
        )
        SheetKind.Template -> TemplateSheet("Default style", template.id, { vm.setTemplate(it.id); close() }, close)
        SheetKind.Model -> ModelSheet(s.model, modelStates, vm, onDismiss = close)
        null -> Unit
    }
    if (enteringCode) TextInputDialog("Enter code", "", "Unlock", onDismiss = { enteringCode = false }, onConfirm = { enteringCode = false; if (it.isNotBlank()) vm.enterCode(it) })
    message?.let { ErrorSheet(it.title, it.text, onDismiss = vm::clearMessage, icon = if (it.title == "Restore purchases") Lucide.RotateCcw else Lucide.Key) }
}

fun languageDetail(l: Language): String = when (l) {
    Language.AUTO -> "Edio listens and works it out"
    Language.ENGLISH -> "Best for English videos"
    Language.FRENCH -> "Français"
    Language.GERMAN -> "Deutsch"
    Language.HINDI -> "हिन्दी"
    Language.INDONESIAN -> "Bahasa Indonesia"
    Language.ITALIAN -> "Italiano"
    Language.PORTUGUESE -> "Português"
    Language.SPANISH -> "Español"
    Language.TURKISH -> "Türkçe"
    Language.URDU -> "اردو"
}

fun scriptDetail(m: ScriptMode): String = if (m == ScriptMode.ROMAN) "Spelled out in English letters" else "In the language's own letters"

private fun qualityLine(m: WhisperModel, st: ModelState?): String = when (st) {
    is ModelState.Ready -> "Ready on this phone"
    is ModelState.Downloading -> "Setting up, ${(st.progress * 100).toInt().coerceIn(0, 100)}%"
    is ModelState.Failed -> "Setup failed. Tap to try again"
    else -> "One-time setup, ${m.sizeLabel}"
}

private fun automaticLine(s: Settings): String = when {
    s.cutSilences && s.autoZoom -> "Cuts silences and zooms"
    s.cutSilences -> "Cuts silences"
    s.autoZoom -> "Zooms"
    else -> "Off"
}

internal val Side = 18.dp
internal val GroupShape = SmoothCorners(22.dp)
private val Ink = Color(0xFF17130F)

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = RCType.SubTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
        modifier = Modifier.padding(start = 4.dp, top = 30.dp, bottom = 12.dp),
    )
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = RCType.Meta.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
}

@Composable
internal fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(GroupShape).background(RC.Surface), content = content)
}

@Composable
private fun Expand(open: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Column(content = content) }
}

@Composable
internal fun Divider() {
    Box(Modifier.fillMaxWidth().padding(start = 52.dp, end = 16.dp).height(1.dp).background(RC.Border))
}

@Composable
internal fun SRow(
    icon: LucideIcon,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    toggle: Boolean? = null,
    onToggle: ((Boolean) -> Unit)? = null,
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val click: (() -> Unit)? = onClick ?: if (toggle != null && onToggle != null) ({ onToggle(!toggle) }) else null
    Row(
        Modifier.fillMaxWidth()
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(icon, null, tint = if (accent) RC.Accent else RC.TextPrimary, size = 21.dp, strokeWidth = 1.9f)
        Column(Modifier.weight(1f).padding(start = 15.dp, end = 10.dp)) {
            Text(title, style = RCType.BodyRow, color = if (accent) RC.AccentSoft else RC.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = RCType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (toggle != null && onToggle != null) RCSwitch(toggle, onToggle, description = title)
        else {
            if (value != null) Text(value, style = RCType.Body.copy(fontSize = 15.sp), color = RC.TextSecondary, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
            LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 17.dp)
        }
    }
}

@Composable
private fun ExpandHeader(icon: LucideIcon, title: String, subtitle: String, open: Boolean, onClick: () -> Unit) {
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "chev")
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(icon, null, size = 21.dp, strokeWidth = 1.9f)
        Column(Modifier.weight(1f).padding(start = 15.dp, end = 10.dp)) {
            Text(title, style = RCType.BodyRow)
            Text(subtitle, style = RCType.Meta, maxLines = 1)
        }
        LIcon(Lucide.ChevronDown, if (open) "Hide" else "Show", tint = RC.TextTertiary, size = 19.dp, modifier = Modifier.rotate(rot))
    }
}

/** What the person is on right now: free videos left as a meter, or the plan they pay for. */
@Composable
private fun PlanCard(isPro: Boolean, hasAi: Boolean, everyone: Boolean, review: Boolean, onPlans: () -> Unit, onManage: () -> Unit) {
    val soft = Color.White.copy(alpha = 0.72f)
    val freeAccess = everyone || review
    val perWeek = Live.current.free.perWeek
    val left = LocalFreeLeft.current
    Column(
        Modifier.fillMaxWidth().clip(SmoothCorners(24.dp)).background(if (RC.dark) Color(0xFF1C1815) else Ink).padding(18.dp),
    ) {
        val (title, sub) = when {
            freeAccess -> "Everything is unlocked" to (if (review) "Review access is on for this phone" else "Free access is on for this version")
            isPro -> (if (hasAi) "Edio Pro + AI" else "Edio Pro") to (if (hasAi) "Unlimited videos and AI chat edits" else "Unlimited videos")
            left == null -> "Free plan" to "$perWeek new videos every week"
            left <= 0 -> "No free videos left" to "Your next one opens up within a week"
            else -> "$left of $perWeek videos left" to "This week on the free plan"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = RCType.CardTitle.copy(fontSize = 23.sp, lineHeight = 28.sp, letterSpacing = (-0.03).em), color = Color.White)
                VSpacer(3.dp)
                Text(sub, style = RCType.Body, color = soft)
            }
            if (!freeAccess) {
                Text(
                    if (isPro) "Manage" else "Go Pro",
                    style = RCType.Button.copy(fontSize = 15.sp),
                    color = if (isPro) Ink else Color.White,
                    modifier = Modifier.pressScale(onClick = if (isPro) onManage else onPlans).clip(RCShapes.Pill)
                        .background(if (isPro) Color.White else RC.Accent).padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
        }
        if (!isPro && !freeAccess && left != null && perWeek in 1..12) {
            VSpacer(16.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(perWeek) { i ->
                    Box(Modifier.weight(1f).height(6.dp).clip(RCShapes.Pill).background(if (i < left) Color.White else Color.White.copy(alpha = 0.2f)))
                }
            }
        }
    }
}

/** The caption look new videos start with, playing live on a real clip frame. */
@Composable
private fun LookCard(template: CaptionTemplate, renderer: com.reelcap.app.caption.CaptionRenderer, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressScale(scaleTo = 0.98f, onClick = onClick).clip(GroupShape).background(RC.Surface).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TemplatePreview(template, renderer, height = 158.dp, modifier = Modifier.width(112.dp), shape = SmoothCorners(15.dp))
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text("Default style", style = RCType.Meta)
            VSpacer(2.dp)
            Text(template.name, style = RCType.CardTitle.copy(fontSize = 21.sp, lineHeight = 26.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            VSpacer(4.dp)
            Text(template.description, style = RCType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
            VSpacer(12.dp)
            Text(
                "Change", style = RCType.Button.copy(fontSize = 14.sp), color = RC.TextPrimary,
                modifier = Modifier.clip(RCShapes.Pill).background(if (RC.dark) RC.SegmentThumb else Color.White).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** A small picture of the app in each theme. */
@Composable
private fun ThemeTile(a: Appearance, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = SmoothCorners(18.dp)
    val accent = RC.Accent
    Column(
        modifier.semantics { selected = on }.pressScale(scaleTo = 0.96f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.fillMaxWidth().height(104.dp).clip(shape).border(if (on) 2.dp else 1.dp, if (on) accent else RC.ChipEdge, shape)) {
            when (a) {
                Appearance.LIGHT -> miniScreen(false, accent)
                Appearance.DARK -> miniScreen(true, accent)
                Appearance.SYSTEM -> { miniScreen(false, accent); clipRect(left = size.width / 2f) { miniScreen(true, accent) } }
            }
        }
        VSpacer(8.dp)
        Text(a.label, style = RCType.Body.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), color = if (on) RC.TextPrimary else RC.TextSecondary)
    }
}

private fun DrawScope.miniScreen(dark: Boolean, accent: Color) {
    drawRect(if (dark) Color.Black else Color.White)
    val card = if (dark) Color(0xFF262626) else Color(0xFFE9E9ED)
    val ink = if (dark) Color(0xFFF5F5F5) else Color(0xFF111114)
    val pad = 13.dp.toPx()
    val gap = 6.dp.toPx()
    val round = CornerRadius(5.dp.toPx())
    drawRoundRect(ink, Offset(pad, 15.dp.toPx()), Size(size.width * 0.36f, 6.dp.toPx()), CornerRadius(3.dp.toPx()))
    val w = (size.width - pad * 2 - gap) / 2f
    val top = 30.dp.toPx()
    val h = 40.dp.toPx()
    drawRoundRect(card, Offset(pad, top), Size(w, h), round)
    drawRoundRect(card, Offset(pad + w + gap, top), Size(w, h), round)
    drawCircle(accent, 6.dp.toPx(), Offset(size.width / 2f, size.height - 16.dp.toPx()))
}

@Composable
private fun UpdateRow() {
    val u = AppUpdater.state.collectAsStateWithLifecycle().value
    val activity = LocalContext.current as? android.app.Activity
    val waiting = u is UpdateState.Available || u is UpdateState.Ready
    SRow(
        if (waiting) Lucide.Download else Lucide.RefreshCw,
        when (u) {
            is UpdateState.Available -> "Update to ${u.versionName.ifBlank { "the new version" }}"
            is UpdateState.Ready -> "Finish updating"
            else -> "Check for updates"
        },
        subtitle = when (u) {
            is UpdateState.Checking -> "Checking…"
            is UpdateState.UpToDate -> "You're on the latest version"
            is UpdateState.CheckFailed -> "Couldn't check right now. Try again when you're online"
            is UpdateState.Available -> "A new version is ready to download"
            is UpdateState.Downloading -> "Downloading ${(u.progress * 100).toInt().coerceIn(0, 100)}%"
            is UpdateState.Ready -> "Tap to restart and finish"
            is UpdateState.NeedsPermission -> "Allow installs from Edio, then tap again"
            is UpdateState.Failed -> u.message
            else -> "You're on version ${BuildConfig.VERSION_NAME}"
        },
        accent = waiting,
    ) {
        when (u) {
            is UpdateState.Available -> activity?.let { AppUpdater.start(it) }
            is UpdateState.Ready, is UpdateState.NeedsPermission -> activity?.let { AppUpdater.install(it) }
            is UpdateState.Downloading, is UpdateState.Checking -> Unit
            else -> { AppUpdater.check(); Live.refresh(force = true) }
        }
    }
}

@Composable
private fun ThresholdRow(value: Float, onChange: (Float) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(start = 52.dp, end = 16.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("How much to cut", style = RCType.Meta.copy(fontWeight = FontWeight.Medium), color = RC.TextPrimary, modifier = Modifier.weight(1f))
            Text(com.reelcap.app.audio.PauseFinder.strengthWord(local), style = RCType.Meta.copy(fontWeight = FontWeight.Medium))
        }
        RCSlider(local, { local = it }, -55f..-25f, steps = 29, onFinished = { onChange(local) })
        Row {
            Text("Only long pauses", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary, modifier = Modifier.weight(1f))
            Text("Every small gap", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
        }
    }
}

/** Round pick mark used by every list of choices. */
@Composable
private fun PickMark(on: Boolean) {
    Box(
        Modifier.size(24.dp).clip(CircleShape)
            .then(if (on) Modifier.background(RC.Accent) else Modifier.border(1.5.dp, RC.DashedBorder, CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (on) LIcon(Lucide.Check, null, tint = Color.White, size = 14.dp, strokeWidth = 3f) }
}

@Composable
fun <T> OptionSheet(
    title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, onDismiss: () -> Unit,
    detail: (T) -> String? = { null },
) {
    RCBottomSheet(onDismiss = onDismiss) {
        Text(title, style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 10.dp))
        // Long lists have to scroll, or the last choices can't be reached on a small phone.
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            options.forEach { o ->
                val on = o == selected
                Row(
                    Modifier.fillMaxWidth().semantics { this.selected = on }.clickable { onSelect(o) }.heightIn(min = 60.dp).padding(horizontal = 22.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(label(o), style = RCType.BodyRow.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium))
                        detail(o)?.let { Text(it, style = RCType.Meta) }
                    }
                    PickMark(on)
                }
            }
        }
    }
}

@Composable
private fun ModelSheet(selected: WhisperModel, states: Map<WhisperModel, ModelState>, vm: SettingsViewModel, onDismiss: () -> Unit) {
    var remove by remember { mutableStateOf<WhisperModel?>(null) }
    RCBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            Text("Caption quality", style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            VSpacer(4.dp)
            Text("More accurate takes longer. Captions are made on your phone, so each one downloads once.", style = RCType.Body, modifier = Modifier.padding(horizontal = 4.dp))
            VSpacer(14.dp)
            WhisperModel.entries.forEach { m ->
                val st = states[m] ?: ModelState.NotDownloaded
                val on = m == selected
                Column(
                    Modifier
                        .padding(bottom = 10.dp)
                        .fillMaxWidth()
                        .semantics { this.selected = on }
                        .pressScale(scaleTo = 0.98f) { vm.setModel(m) }
                        .clip(RCShapes.Card)
                        .background(if (RC.dark) RC.SurfaceRaised else Color.White)
                        .border(if (on) 2.dp else 1.dp, if (on) RC.Accent else RC.Border, RCShapes.Card)
                        .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PickMark(on)
                        Column(Modifier.weight(1f).padding(start = 13.dp)) {
                            Text(m.label, style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold))
                            Text(m.blurb, style = RCType.Meta)
                            when (st) {
                                is ModelState.Ready -> Text("Ready, ${Format.bytes(st.sizeBytes)}", style = RCType.Meta, color = RC.Success)
                                is ModelState.Downloading -> Text("${Format.bytes(st.downloadedBytes)} of ${Format.bytes(st.totalBytes)}", style = RCType.Meta)
                                is ModelState.Failed -> Text(st.message, style = RCType.Meta, color = RC.Danger)
                                else -> Text(m.sizeLabel, style = RCType.Meta, color = RC.TextTertiary)
                            }
                        }
                        val (action, tint) = when (st) {
                            is ModelState.Ready -> "Delete" to RC.TextSecondary
                            is ModelState.Downloading -> "Cancel" to RC.TextSecondary
                            is ModelState.Failed -> "Retry" to RC.AccentSoft
                            else -> "Download" to RC.AccentSoft
                        }
                        Text(
                            action, style = RCType.Button.copy(fontSize = 14.sp), color = tint,
                            modifier = Modifier.pressScale {
                                when (st) {
                                    is ModelState.Ready -> remove = m
                                    is ModelState.Downloading -> vm.cancelDownload(m)
                                    else -> vm.download(m)
                                }
                            }.padding(horizontal = 10.dp, vertical = 12.dp),
                        )
                    }
                    if (st is ModelState.Downloading) {
                        VSpacer(8.dp)
                        Box(Modifier.padding(end = 6.dp)) { RCProgressBar(st.progress) }
                    }
                }
            }
        }
    }
    remove?.let { m ->
        ConfirmDialog(
            "Delete ${m.label}?", "This frees ${m.sizeLabel}. Edio downloads it again the next time you caption with it.", "Delete",
            onConfirm = { remove = null; vm.deleteModel(m) }, onDismiss = { remove = null }, danger = true,
        )
    }
}

private fun emailSupport(context: Context) {
    val email = Live.current.links.email
    runCatching {
        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email?subject=" + Uri.encode("Edio ${BuildConfig.VERSION_NAME} feedback"))))
    }.onFailure {
        // No email app on this phone: show the address instead.
        android.widget.Toast.makeText(context, LiveWords.of("Email us at $email"), android.widget.Toast.LENGTH_LONG).show()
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
