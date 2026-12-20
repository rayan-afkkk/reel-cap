package com.reelcap.app.ui.editor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.smart.ChatRequest
import com.reelcap.app.smart.ChatState
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

/**
 * Chat with Edio on the AI plan, full screen like a messaging app: say what you want and the edit
 * is made. Answers run in the background, so the person can close this and keep editing. The
 * requests left on this video are always in view under the title.
 */
@Composable
fun ChatScreen(vm: EditorViewModel, onClose: () -> Unit) {
    val requests by vm.chat.collectAsStateWithLifecycle()
    val progress by vm.chatProgress.collectAsStateWithLifecycle()
    val undoable by vm.chatUndoable.collectAsStateWithLifecycle()
    val memory by vm.chatMemory.collectAsStateWithLifecycle()
    val hasAi by vm.hasAi.collectAsStateWithLifecycle()
    val offer by vm.aiOffer.collectAsStateWithLifecycle()
    val check by vm.aiCheck.collectAsStateWithLifecycle()
    val purchase by vm.purchaseEvents.collectAsStateWithLifecycle()
    val ai = com.reelcap.app.update.Live.current.ai
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val haptic = rememberHaptic()
    var input by rememberSaveable { mutableStateOf("") }
    val busy = requests.any { it.state == ChatState.WAITING || it.state == ChatState.RUNNING }
    val list = rememberLazyListState()
    LaunchedEffect(requests.size, requests.lastOrNull()?.state) {
        if (requests.isNotEmpty()) list.animateScrollToItem(requests.lastIndex)
    }
    val send = { if (input.isNotBlank()) { haptic.tick(); vm.sendChat(input.trim()); input = "" } }
    // Full screen, over the editor, like a messaging app. Its own window, so the keyboard and the
    // system bars are handled here and back closes it.
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
    val view = androidx.compose.ui.platform.LocalView.current
    val dark = RC.dark
    LaunchedEffect(dark) {
        (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            w.setDimAmount(0f)
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    androidx.compose.animation.AnimatedVisibility(
        shown,
        enter = androidx.compose.animation.slideInVertically(tween(260)) { it / 12 } + androidx.compose.animation.fadeIn(tween(200)),
    ) {
    Column(Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        // -------------------------------------------------------------------- top bar
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Lucide.ChevronDown, "Close chat", onClose)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ai.safeName, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                    if (ai.beta) {
                        Box(Modifier.width(6.dp))
                        Text(
                            "Beta", style = RCType.Meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold), color = RC.TextSecondary,
                            modifier = Modifier.clip(RoundedCornerShape(5.dp)).border(1.dp, RC.Border, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                if (hasAi) Text(
                    check.why ?: "${check.promptsLeft} of ${ai.prompts} requests left on this video",
                    style = RCType.Meta.copy(fontSize = 11.5.sp), color = if (check.allowed) RC.TextTertiary else RC.Danger, maxLines = 1,
                )
            }
            if (requests.isNotEmpty() && !busy) IconButton(Lucide.Plus, "New chat") { haptic.tick(); vm.clearChat() }
            else Box(Modifier.size(44.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(RC.Border))

        // -------------------------------------------------------------------- conversation
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (requests.isEmpty()) Greeting(ai.safeName, memory.reading, memory.brief, ai.prompts, hasAi)
            else LazyColumn(
                Modifier.fillMaxSize(), state = list,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(requests, key = { it.id }) { r ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        UserMessage(r.text, r.at)
                        Answer(ai.safeName, r, progress[r.id], undoable == r.id, onUndo = { haptic.tick(); vm.undoChat(r.id) })
                    }
                }
            }
        }

        // -------------------------------------------------------------------- composer, or the plan
        if (!hasAi) Upsell(ai.safeName, ai.videos, ai.prompts, offer, (purchase as? com.reelcap.app.data.PurchaseEvent.Error)?.message) {
            activity?.let(vm::buyAi)
        } else {
            Composer(
                text = input, onText = { input = it.take(400) }, model = ai.safeName, busy = busy, enabled = check.allowed,
                onSend = send, onStop = { haptic.tick(); vm.stopChat() },
            )
            Text(
                "${ai.safeName} can make mistakes. Check your video before you post it.",
                style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
    }
    }
    }
}

@Composable
private fun IconButton(icon: LucideIcon, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).pressScale(scaleTo = 0.9f, onClick = onClick), contentAlignment = Alignment.Center) {
        LIcon(icon, label, tint = RC.TextPrimary, size = 22.dp)
    }
}

/** The small round mark that stands for Spark. */
@Composable
private fun SparkMark(size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(RC.Accent, RC.AccentSoft))),
        contentAlignment = Alignment.Center,
    ) { LIcon(Lucide.Sparkles, null, tint = Color.White, size = size * 0.55f, strokeWidth = 2.2f) }
}

private fun greeting(): String = when (java.time.LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Working late?"
}

/** The empty chat: a greeting in the middle, and what Spark knows about the video. */
@Composable
private fun Greeting(name: String, reading: Float?, brief: String, prompts: Int, hasAi: Boolean) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        SparkMark(44.dp)
        VSpacer(18.dp)
        Text(
            remember { greeting() },
            style = RCType.ScreenTitle.copy(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
            color = RC.TextPrimary, textAlign = TextAlign.Center,
        )
        VSpacer(6.dp)
        Text(
            "What should we change in this video?",
            style = RCType.Body.copy(fontSize = 16.sp), color = RC.TextSecondary, textAlign = TextAlign.Center,
        )
        VSpacer(20.dp)
        when {
            reading != null -> {
                Text("$name is watching your video…", style = RCType.Meta.copy(fontSize = 13.sp), color = RC.TextTertiary, textAlign = TextAlign.Center)
                VSpacer(8.dp)
                Box(Modifier.width(140.dp)) { ProgressLine(reading) }
            }
            brief.isNotBlank() -> Text(
                brief, style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 19.sp), color = RC.TextTertiary,
                textAlign = TextAlign.Center, maxLines = 4,
            )
            hasAi -> Text(
                "Ask in your own words, in any language. Each video gets $prompts requests.",
                style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 19.sp), color = RC.TextTertiary, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Composer(text: String, onText: (String) -> Unit, model: String, busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
            .clip(shape).background(RC.Surface).border(1.dp, RC.Border, shape)
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 22.dp).padding(end = 8.dp), contentAlignment = Alignment.TopStart) {
            if (text.isEmpty()) Text(
                if (enabled) "Message $model" else "No requests left on this video",
                style = RCType.BodyRow.copy(fontSize = 16.sp), color = RC.TextTertiary,
            )
            BasicTextField(
                text, onText,
                enabled = enabled,
                maxLines = 6,
                textStyle = RCType.BodyRow.copy(fontSize = 16.sp, color = RC.TextPrimary),
                cursorBrush = SolidColor(RC.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VSpacer(10.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Which model answers, like the model picker in a chat app.
            Row(
                Modifier.clip(RCShapes.Pill).background(RC.SurfaceRaised).padding(start = 8.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LIcon(Lucide.Sparkles, null, tint = RC.AccentSoft, size = 14.dp, strokeWidth = 2f)
                Box(Modifier.width(6.dp))
                Text(model, style = RCType.Meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
            }
            Box(Modifier.weight(1f))
            val canSend = enabled && text.isNotBlank()
            val stop = !canSend && busy
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(if (canSend) RC.Accent else if (stop) RC.TextPrimary else RC.SurfaceRaised)
                    .pressScale(scaleTo = 0.9f, enabled = canSend || stop) { if (canSend) onSend() else onStop() },
                contentAlignment = Alignment.Center,
            ) {
                LIcon(
                    if (stop) Lucide.Square else Lucide.ArrowUp, if (stop) "Stop" else "Send",
                    tint = if (canSend) Color.White else if (stop) RC.Bg else RC.TextTertiary,
                    size = if (stop) 13.dp else 18.dp, strokeWidth = 2.6f,
                )
            }
        }
    }
}

@Composable
private fun Upsell(name: String, videos: Int, prompts: Int, offer: com.reelcap.app.data.AiOffer?, error: String?, onBuy: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(22.dp)).background(RC.Surface)
            .border(1.dp, RC.Border, RoundedCornerShape(22.dp)).padding(18.dp),
    ) {
        Text("$name comes with Pro + AI", style = RCType.Body.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp), color = RC.TextPrimary)
        VSpacer(6.dp)
        Text(
            "Edit $videos videos a month just by asking, $prompts requests on each video. Everything in Pro is included." +
                (offer?.trialLabel?.let { " Starts with a $it." } ?: ""),
            style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = RC.TextSecondary,
        )
        error?.let {
            VSpacer(6.dp)
            Text(it, style = RCType.Meta, color = RC.Danger)
        }
        VSpacer(14.dp)
        PrimaryButton(
            when {
                offer?.trialLabel != null -> "Start ${offer.trialLabel}"
                offer != null -> "Get Pro + AI · ${offer.price} / mo"
                else -> "Get Pro + AI"
            },
            onBuy, icon = Lucide.Sparkles,
        )
        if (offer?.trialLabel != null) {
            VSpacer(6.dp)
            Text(
                "Then ${offer.price} / month, renews automatically. Cancel anytime in Google Play.",
                style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun clock(at: Long): String =
    java.time.format.DateTimeFormatter.ofPattern("h:mm a").format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()))

@Composable
private fun UserMessage(text: String, at: Long) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Text(
            text, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = RC.TextPrimary,
            modifier = Modifier.widthIn(max = 300.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp))
                .background(RC.SurfaceRaised).padding(horizontal = 15.dp, vertical = 10.dp),
        )
        if (at > 0) Text(remember(at) { clock(at) }, style = RCType.Meta.copy(fontSize = 10.5.sp), color = RC.TextTertiary, modifier = Modifier.padding(top = 4.dp, end = 4.dp))
    }
}

/** Spark's side of the thread: its name, then the reply as plain text. */
@Composable
private fun Answer(name: String, r: ChatRequest, progress: Float?, canUndo: Boolean, onUndo: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SparkMark(20.dp)
            Box(Modifier.width(8.dp))
            Text(name, style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
        }
        VSpacer(8.dp)
        Column(Modifier.padding(start = 28.dp)) {
            when (r.state) {
                ChatState.WAITING -> Thinking("Waiting for the request before")
                ChatState.RUNNING -> {
                    Thinking(if ((progress ?: 0f) < 0.15f) "Watching your video" else "Editing")
                    VSpacer(4.dp)
                    Text("You can close the chat and keep editing.", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
                }
                ChatState.DONE -> {
                    Text(r.reply, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 23.sp), color = RC.TextPrimary)
                    if (r.changes.isNotEmpty()) {
                        VSpacer(12.dp)
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, RC.Border, RoundedCornerShape(14.dp))) {
                            Text(
                                "${r.changes.size} change${if (r.changes.size == 1) "" else "s"}",
                                style = RCType.Meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold), color = RC.TextTertiary,
                                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp),
                            )
                            r.changes.forEach { c ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LIcon(Lucide.Check, null, tint = RC.AccentSoft, size = 14.dp, strokeWidth = 2.6f)
                                    Box(Modifier.width(10.dp))
                                    Text(c, style = RCType.Meta.copy(fontSize = 13.5.sp), color = RC.TextPrimary)
                                }
                            }
                            VSpacer(6.dp)
                        }
                    }
                    VSpacer(8.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canUndo) {
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp)).pressScale(onClick = onUndo).padding(horizontal = 6.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LIcon(Lucide.Undo2, null, tint = RC.TextSecondary, size = 15.dp)
                                Box(Modifier.width(6.dp))
                                Text("Undo", style = RCType.Meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = RC.TextSecondary)
                            }
                            Box(Modifier.width(8.dp))
                        }
                        if (r.tookMs > 0) Text(formatTook(r.tookMs), style = RCType.Meta.copy(fontSize = 11.5.sp), color = RC.TextTertiary)
                    }
                }
                ChatState.FAILED -> Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(RC.Danger.copy(alpha = 0.08f)).padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.TriangleAlert, null, tint = RC.Danger, size = 15.dp)
                    Box(Modifier.width(8.dp))
                    Text(r.reply.ifEmpty { "That didn't work. Try again." }, style = RCType.Meta.copy(fontSize = 13.5.sp), color = RC.Danger)
                }
                ChatState.STOPPED -> Text("Stopped. This request wasn't counted.", style = RCType.Body.copy(fontSize = 14.sp), color = RC.TextTertiary)
            }
        }
    }
}

/** A word for what's happening and three dots pulsing one after another. */
@Composable
private fun Thinking(label: String) {
    val t = rememberInfiniteTransition(label = "thinking")
    val phase by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = RCType.Body.copy(fontSize = 15.sp), color = RC.TextSecondary)
        Box(Modifier.width(6.dp))
        repeat(3) { i ->
            val d = (phase - i).let { if (it < 0) it + 3 else it }
            Box(
                Modifier.padding(end = 3.dp).size(5.dp)
                    .graphicsLayer { alpha = if (d < 1f) 1f - d * 0.65f else 0.35f; translationY = if (d < 0.5f) -d * 6f else 0f }
                    .clip(CircleShape).background(RC.TextSecondary),
            )
        }
    }
}

@Composable
private fun ProgressLine(p: Float) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RCShapes.Pill).background(RC.Border)) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(4.dp).clip(RCShapes.Pill).background(RC.Accent))
    }
}

private fun formatTook(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(1)
    return if (s < 60) "Done in ${s}s" else "Done in ${s / 60}m ${s % 60}s"
}
