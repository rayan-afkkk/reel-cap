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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.smart.ChatRequest
import com.reelcap.app.smart.ChatState
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

private val Suggestions: List<Pair<String, LucideIcon>> = listOf(
    "Make it more hype" to Lucide.Zap,
    "Add a hook title" to Lucide.Type,
    "Zoom in on the best moments" to Lucide.ZoomIn,
    "Warmer colours" to Lucide.Palette,
    "Bigger captions" to Lucide.Captions,
    "Pop-ups for what I talk about" to Lucide.Sparkles,
    "Clean podcast look" to Lucide.Mic,
    "Remove the emoji" to Lucide.Smile,
)

/**
 * Chat with Edio on the AI plan: say what you want and the edit is made. Answers run in the
 * background, so the person can close this and keep editing. Marked Beta while it's being tried.
 * Replies read like a document (no bubble), the person's messages sit in soft bubbles on the right,
 * and the limit per video is always in view.
 */
@Composable
fun ChatSheet(vm: EditorViewModel, onDismiss: () -> Unit) {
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
    var input by rememberSaveable { mutableStateOf("") }
    val busy = requests.any { it.state == ChatState.WAITING || it.state == ChatState.RUNNING }
    val list = rememberLazyListState()
    LaunchedEffect(requests.size, requests.lastOrNull()?.state) {
        if (requests.isNotEmpty()) list.animateScrollToItem(requests.size)
    }
    val send = { text: String -> if (text.isNotBlank()) { vm.sendChat(text.trim()); input = "" } }

    RCBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding()) {
            // ---------------------------------------------------------------- header
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SparkMark(30.dp)
                Box(Modifier.width(10.dp))
                Text(ai.safeName, style = RCType.SubTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), color = RC.TextPrimary)
                if (ai.beta) {
                    Box(Modifier.width(8.dp))
                    Text(
                        "BETA", style = RCType.Meta.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp), color = RC.AccentSoft,
                        modifier = Modifier.clip(RCShapes.Pill).background(RC.AccentTint).padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Box(Modifier.weight(1f))
                if (requests.isNotEmpty() && !busy) Row(
                    Modifier.clip(RCShapes.Pill).pressScale { vm.clearChat() }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.Plus, null, tint = RC.TextSecondary, size = 16.dp)
                    Box(Modifier.width(4.dp))
                    Text("New chat", style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = RC.TextSecondary)
                }
            }

            // ---------------------------------------------------------------- the limit, always in view
            if (hasAi) LimitNotice(
                text = check.why ?: "Each video gets ${ai.prompts} requests. ${check.promptsLeft} left on this one · ${check.videosLeft} new videos left this month.",
                warn = !check.allowed,
            )

            // ---------------------------------------------------------------- conversation
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), state = list,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(key = "intro") {
                    if (requests.isEmpty()) Welcome(ai.safeName, memory.reading, memory.brief, ai.beta)
                    else if (memory.brief.isNotBlank()) Reply {
                        Text(memory.brief, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = RC.TextSecondary)
                    }
                }
                if (requests.isEmpty() && hasAi && check.allowed) item(key = "suggest") {
                    SuggestionGrid { send(it) }
                }
                items(requests, key = { it.id }) { r ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        UserMessage(r.text)
                        Answer(ai.safeName, r, progress[r.id], undoable == r.id, onUndo = { vm.undoChat(r.id) })
                    }
                }
            }

            // ---------------------------------------------------------------- composer or the plan
            if (!hasAi) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(RC.AccentTint, RC.SurfaceRaised)))
                        .border(1.dp, RC.Border, RoundedCornerShape(22.dp))
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SparkMark(26.dp)
                        Box(Modifier.width(10.dp))
                        Text("${ai.safeName} comes with Pro + AI", style = RCType.Body.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp), color = RC.TextPrimary)
                    }
                    VSpacer(8.dp)
                    Text(
                        "Edit ${ai.videos} videos a month just by asking, ${ai.prompts} requests on each video. Everything in Pro is included." +
                            (offer?.trialLabel?.let { " Starts with a $it." } ?: ""),
                        style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = RC.TextSecondary,
                    )
                    (purchase as? com.reelcap.app.data.PurchaseEvent.Error)?.let {
                        VSpacer(6.dp)
                        Text(it.message, style = RCType.Meta, color = RC.Danger)
                    }
                    VSpacer(14.dp)
                    PrimaryButton(
                        when {
                            offer?.trialLabel != null -> "Start ${offer?.trialLabel}"
                            offer != null -> "Get Pro + AI · ${offer?.price} / mo"
                            else -> "Get Pro + AI"
                        },
                        { activity?.let(vm::buyAi) }, icon = Lucide.WandSparkles,
                    )
                    offer?.takeIf { it.trialLabel != null }?.let {
                        VSpacer(6.dp)
                        Text(
                            "Then ${it.price} / month, renews automatically. Cancel anytime in Google Play.",
                            style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                Composer(
                    input, { input = it.take(400) }, busy, enabled = check.allowed,
                    left = check.promptsLeft, total = ai.prompts,
                    onSend = { send(input) }, onStop = vm::stopChat,
                )
            }
        }
    }
}

/** A small round mark with a spark: who is talking. */
@Composable
private fun SparkMark(size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(RC.Accent, RC.AccentSoft))),
        contentAlignment = Alignment.Center,
    ) { LIcon(Lucide.Sparkles, null, tint = RC.OnInk, size = size * 0.52f, strokeWidth = 2.2f) }
}

@Composable
private fun LimitNotice(text: String, warn: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp)).background(if (warn) RC.Danger.copy(alpha = 0.1f) else RC.SurfaceRaised)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(if (warn) Lucide.TriangleAlert else Lucide.Info, null, tint = if (warn) RC.Danger else RC.AccentSoft, size = 15.dp)
        Box(Modifier.width(8.dp))
        Text(text, style = RCType.Meta.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = if (warn) RC.Danger else RC.TextSecondary)
    }
}

/** The empty chat: a greeting in the middle, what Spark knows about the video, and how to start. */
@Composable
private fun Welcome(name: String, reading: Float?, brief: String, beta: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SparkMark(52.dp)
        VSpacer(14.dp)
        Text(
            "What should we change?",
            style = RCType.ScreenTitle.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
            color = RC.TextPrimary, textAlign = TextAlign.Center,
        )
        VSpacer(8.dp)
        when {
            reading != null -> {
                Text("$name is watching your video…", style = RCType.Body, color = RC.TextSecondary, textAlign = TextAlign.Center)
                VSpacer(10.dp)
                Box(Modifier.width(160.dp)) { ProgressLine(reading) }
            }
            brief.isNotBlank() -> Text(brief, style = RCType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = RC.TextSecondary, textAlign = TextAlign.Center)
            else -> Text(
                "Say it in your own words, in any language. $name edits captions, pop-ups, zooms, colour and more.",
                style = RCType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = RC.TextSecondary, textAlign = TextAlign.Center,
            )
        }
        if (beta) {
            VSpacer(6.dp)
            Text("Beta: it can get things wrong. Undo is one tap away.", style = RCType.Meta.copy(fontSize = 11.5.sp), color = RC.TextTertiary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun SuggestionGrid(onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Suggestions.take(6).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (text, icon) ->
                    Column(
                        Modifier.weight(1f).heightIn(min = 76.dp).clip(RoundedCornerShape(16.dp))
                            .border(1.dp, RC.Border, RoundedCornerShape(16.dp)).background(RC.Surface)
                            .pressScale(scaleTo = 0.96f) { onPick(text) }.padding(12.dp),
                    ) {
                        LIcon(icon, null, tint = RC.AccentSoft, size = 17.dp)
                        VSpacer(8.dp)
                        Text(text, style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Composer(
    text: String, onText: (String) -> Unit, busy: Boolean, enabled: Boolean,
    left: Int, total: Int, onSend: () -> Unit, onStop: () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp)
            .clip(shape).background(RC.SurfaceRaised).border(1.dp, RC.Border, shape)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 24.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(
                if (enabled) "Ask for any change…" else "No requests left on this video",
                style = RCType.BodyRow.copy(fontSize = 15.sp), color = RC.TextTertiary,
            )
            BasicTextField(
                text, onText,
                enabled = enabled,
                maxLines = 5,
                textStyle = RCType.BodyRow.copy(fontSize = 15.sp, color = RC.TextPrimary),
                cursorBrush = SolidColor(RC.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VSpacer(6.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Requests left on this video, as dots: easy to read at a glance.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                repeat(total.coerceAtMost(10)) { i ->
                    Box(Modifier.padding(end = 4.dp).size(7.dp).clip(CircleShape).background(if (i < left) RC.Accent else RC.Border))
                }
                Box(Modifier.width(4.dp))
                Text("$left of $total left", style = RCType.Meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium), color = RC.TextTertiary)
            }
            // While an answer runs, the button stops it; a new message can still be sent after it.
            val canSend = enabled && text.isNotBlank()
            val stop = !canSend && busy
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .background(if (canSend || busy) RC.TextPrimary else RC.Border)
                    .pressScale(scaleTo = 0.9f) { if (canSend) onSend() else if (busy) onStop() },
                contentAlignment = Alignment.Center,
            ) {
                LIcon(
                    if (stop) Lucide.Square else Lucide.ArrowUp, if (stop) "Stop" else "Send",
                    tint = if (canSend || busy) RC.Bg else RC.TextTertiary, size = if (stop) 14.dp else 19.dp, strokeWidth = 2.6f,
                )
            }
        }
    }
}

@Composable
private fun UserMessage(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = RC.TextPrimary,
            modifier = Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(20.dp))
                .background(RC.SurfaceRaised).padding(horizontal = 15.dp, vertical = 10.dp),
        )
    }
}

/** Spark's side: no bubble, like reading a note, with a small mark in front. */
@Composable
private fun Reply(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 1.dp)) { SparkMark(22.dp) }
        Box(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun Answer(name: String, r: ChatRequest, progress: Float?, canUndo: Boolean, onUndo: () -> Unit) {
    Reply {
        when (r.state) {
            ChatState.WAITING -> Thinking("Waiting for the one before")
            ChatState.RUNNING -> {
                Thinking(if ((progress ?: 0f) < 0.15f) "$name is reading your video" else "Making the edit")
                VSpacer(4.dp)
                Text("You can close this and keep editing.", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
            }
            ChatState.DONE -> {
                Text(r.reply, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = RC.TextPrimary)
                if (r.changes.isNotEmpty()) {
                    VSpacer(10.dp)
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, RC.Border, RoundedCornerShape(14.dp)).padding(vertical = 4.dp),
                    ) {
                        r.changes.forEach { c ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp).clip(CircleShape).background(RC.AccentTint), contentAlignment = Alignment.Center) {
                                    LIcon(Lucide.Check, null, tint = RC.AccentSoft, size = 11.dp, strokeWidth = 3f)
                                }
                                Box(Modifier.width(10.dp))
                                Text(c, style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = RC.TextPrimary)
                            }
                        }
                    }
                }
                VSpacer(8.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (canUndo) {
                        Row(
                            Modifier.clip(RCShapes.Pill).border(1.dp, RC.Border, RCShapes.Pill).pressScale(onClick = onUndo).padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LIcon(Lucide.Undo2, null, tint = RC.TextSecondary, size = 13.dp)
                            Box(Modifier.width(5.dp))
                            Text("Undo", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = RC.TextSecondary)
                        }
                        Box(Modifier.width(10.dp))
                    }
                    if (r.tookMs > 0) Text("Done in ${formatTook(r.tookMs)}", style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary)
                }
            }
            ChatState.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                LIcon(Lucide.TriangleAlert, null, tint = RC.Danger, size = 15.dp)
                Box(Modifier.width(6.dp))
                Text(r.reply.ifEmpty { "That didn't work. Try again." }, style = RCType.Body.copy(fontSize = 14.sp), color = RC.Danger)
            }
            ChatState.STOPPED -> Text("Stopped. This request wasn't counted.", style = RCType.Body.copy(fontSize = 14.sp), color = RC.TextSecondary)
        }
    }
}

/** Three dots that pulse one after another, beside what's happening. */
@Composable
private fun Thinking(label: String) {
    val t = rememberInfiniteTransition(label = "thinking")
    val phase by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = RCType.Body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), color = RC.TextSecondary)
        Box(Modifier.width(6.dp))
        repeat(3) { i ->
            val d = (phase - i).let { if (it < 0) it + 3 else it }
            val a = if (d < 1f) 1f - d * 0.6f else 0.4f
            Box(Modifier.padding(end = 3.dp).size(5.dp).graphicsLayer { alpha = a; translationY = if (d < 0.5f) -d * 6f else 0f }.clip(CircleShape).background(RC.TextSecondary))
        }
    }
}

@Composable
private fun ProgressLine(p: Float) {
    Box(Modifier.fillMaxWidth().height(5.dp).clip(RCShapes.Pill).background(RC.Border)) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(5.dp).clip(RCShapes.Pill).background(RC.Accent))
    }
}

private fun formatTook(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(1)
    return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
}
