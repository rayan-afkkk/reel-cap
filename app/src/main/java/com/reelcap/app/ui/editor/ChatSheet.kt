package com.reelcap.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.EditStyle
import com.reelcap.app.smart.ChatRequest
import com.reelcap.app.smart.ChatState
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.whisper.ModelState

private val Suggestions = listOf(
    "Make it more hype",
    "Add a hook title",
    "Zoom in on the best moments",
    "Warmer colours",
    "Bigger captions",
    "Pop-ups for what I talk about",
    "Clean podcast look",
    "Remove the emoji",
)

/**
 * Chat with Edio: say what you want and the edit is made on the phone. Answers take a while, so
 * they run in the background; the person can close this, keep editing or leave the app.
 */
@Composable
fun ChatSheet(vm: EditorViewModel, onDismiss: () -> Unit) {
    val requests by vm.chat.collectAsStateWithLifecycle()
    val progress by vm.chatProgress.collectAsStateWithLifecycle()
    val undoable by vm.chatUndoable.collectAsStateWithLifecycle()
    val pack by vm.smartPackState.collectAsStateWithLifecycle()
    val memory by vm.chatMemory.collectAsStateWithLifecycle()
    // Reads the video once as soon as the chat opens (or once the download finishes).
    LaunchedEffect(pack is ModelState.Ready) { if (pack is ModelState.Ready) vm.openChat() }
    var input by rememberSaveable { mutableStateOf("") }
    val busy = requests.any { it.state == ChatState.WAITING || it.state == ChatState.RUNNING }
    val list = rememberLazyListState()
    LaunchedEffect(requests.size, requests.lastOrNull()?.state) {
        if (requests.isNotEmpty()) list.animateScrollToItem(requests.size)
    }
    val send = { text: String -> if (text.isNotBlank()) { vm.sendChat(text); input = "" } }

    RCBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).imePadding()) {
            SheetTitle("Chat with Edio") {
                if (requests.isNotEmpty()) Text(
                    "Clear", style = RCType.Button, color = RC.AccentSoft,
                    modifier = Modifier.pressScale { vm.clearChat() }.padding(10.dp),
                )
            }
            // One-tap styles: a whole look at once, no waiting.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EditStyle.entries.forEach { s ->
                    Column(
                        Modifier.clip(RCShapes.SmallCard).background(RC.SurfaceRaised)
                            .pressScale { vm.applyEditStyle(s) }.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 150.dp),
                    ) {
                        Text(s.label, style = RCType.NavLabel.copy(fontWeight = FontWeight.Bold), color = RC.TextPrimary)
                        Text(s.blurb, style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary, maxLines = 2)
                    }
                }
            }
            VSpacer(10.dp)
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), state = list,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    EdioBubble {
                        val reading = memory.reading
                        when {
                            reading != null -> {
                                Text("Watching your video…", style = RCType.Body.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                                VSpacer(8.dp)
                                ProgressLine(reading)
                                VSpacer(6.dp)
                                Text(
                                    "I go through the whole video once, then every message is quick. You can type now, leave the app, or keep editing.",
                                    style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary,
                                )
                            }
                            memory.brief.isNotBlank() -> {
                                Text("I've watched your video.", style = RCType.Body.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                                VSpacer(4.dp)
                                Text(memory.brief, style = RCType.Body, color = RC.TextPrimary)
                                VSpacer(4.dp)
                                Text("Tell me what to change. It works offline, even with the editor closed.", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
                            }
                            else -> Text(
                                "Tell me how you want this video to look and I'll edit it, right on your phone, even offline. " +
                                    "First I watch the whole video once; after that every message is quick.",
                                style = RCType.Body, color = RC.TextPrimary,
                            )
                        }
                    }
                }
                items(requests, key = { it.id }) { r ->
                    Column(Modifier.fillMaxWidth()) {
                        UserBubble(r.text)
                        VSpacer(8.dp)
                        Answer(r, progress[r.id], undoable == r.id, onUndo = { vm.undoChat(r.id) })
                    }
                }
            }
            when (val p = pack) {
                is ModelState.Ready -> {
                    if (requests.isEmpty()) Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Suggestions.forEach { s ->
                            Text(
                                s, style = RCType.NavLabel, color = RC.TextPrimary,
                                modifier = Modifier.clip(RCShapes.Pill).border(1.dp, RC.Border, RCShapes.Pill)
                                    .pressScale { send(s) }.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                    InputRow(input, { input = it.take(400) }, busy, onSend = { send(input) }, onStop = vm::stopChat)
                }
                is ModelState.Downloading -> Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp)) {
                    Text("Getting Smart edit ready… ${(p.progress * 100).toInt()}%", style = RCType.Body.copy(fontWeight = FontWeight.SemiBold))
                    Text("Chat works once this finishes. You can keep editing.", style = RCType.Meta, color = RC.TextTertiary)
                }
                else -> Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp)) {
                    if (p is ModelState.Failed) Text(p.message, style = RCType.Meta, color = RC.Danger)
                    Text(
                        "Chat needs Smart edit, a one-time download of ${com.reelcap.app.smart.SmartPack.sizeLabel}. After that it works offline.",
                        style = RCType.Meta, color = RC.TextSecondary,
                    )
                    VSpacer(10.dp)
                    PrimaryButton("Download Smart edit", { vm.downloadSmartPack() }, icon = Lucide.Download)
                }
            }
        }
    }
}

@Composable
private fun InputRow(text: String, onText: (String) -> Unit, busy: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(RC.SurfaceRaised)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (text.isEmpty()) Text("Ask for any change…", style = RCType.BodyRow, color = RC.TextTertiary)
            BasicTextField(
                text, onText,
                maxLines = 4,
                textStyle = RCType.BodyRow.copy(color = RC.TextPrimary),
                cursorBrush = SolidColor(RC.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(Modifier.width(8.dp))
        // While an answer runs, the button stops it; a new message can still be sent after it.
        val canSend = text.isNotBlank()
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(if (canSend || busy) RC.Accent else RC.SurfaceRaised)
                .pressScale { if (canSend) onSend() else if (busy) onStop() },
            contentAlignment = Alignment.Center,
        ) {
            LIcon(
                if (!canSend && busy) Lucide.Square else Lucide.ArrowUp,
                if (!canSend && busy) "Stop" else "Send",
                tint = if (canSend || busy) RC.OnInk else RC.TextTertiary, size = if (!canSend && busy) 16.dp else 20.dp,
            )
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text, style = RCType.Body, color = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.widthIn(max = 290.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp))
                .background(RC.Accent).padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun EdioBubble(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(RC.AccentCircle), contentAlignment = Alignment.Center) {
            LIcon(Lucide.WandSparkles, null, tint = RC.AccentSoft, size = 15.dp)
        }
        Box(Modifier.width(8.dp))
        Column(
            Modifier.widthIn(max = 300.dp)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp))
                .background(RC.SurfaceRaised).padding(horizontal = 14.dp, vertical = 10.dp),
        ) { content() }
    }
}

@Composable
private fun Answer(r: ChatRequest, progress: Float?, canUndo: Boolean, onUndo: () -> Unit) {
    EdioBubble {
        when (r.state) {
            ChatState.WAITING -> Text("Waiting for the one before…", style = RCType.Body, color = RC.TextSecondary)
            ChatState.RUNNING -> {
                val p = progress ?: 0f
                Text("Making the edit…", style = RCType.Body.copy(fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                VSpacer(8.dp)
                ProgressLine(p)
                VSpacer(6.dp)
                Text("You can close the editor or leave the app. The edit still happens, and I'll send a notification.", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
            }
            ChatState.DONE -> {
                Text(r.reply, style = RCType.Body, color = RC.TextPrimary)
                if (r.changes.isNotEmpty()) {
                    VSpacer(8.dp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        r.changes.forEach { c ->
                            Row(
                                Modifier.clip(RCShapes.Pill).background(RC.AccentTint).padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LIcon(Lucide.Check, null, tint = RC.AccentSoft, size = 12.dp)
                                Box(Modifier.width(4.dp))
                                Text(c, style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = RC.AccentSoft)
                            }
                        }
                    }
                }
                if (r.tookMs > 0) {
                    VSpacer(4.dp)
                    Text("Took ${formatTook(r.tookMs)}", style = RCType.Meta.copy(fontSize = 11.sp), color = RC.TextTertiary)
                }
                if (canUndo) {
                    VSpacer(6.dp)
                    Text("Undo", style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = onUndo).padding(vertical = 4.dp))
                }
            }
            ChatState.FAILED -> Text(r.reply.ifEmpty { "That didn't work. Try again." }, style = RCType.Body, color = RC.Danger)
            ChatState.STOPPED -> Text("Stopped.", style = RCType.Body, color = RC.TextSecondary)
        }
    }
}

@Composable
private fun ProgressLine(p: Float) {
    Box(Modifier.fillMaxWidth().heightIn(min = 6.dp).clip(RCShapes.Pill).background(RC.Border)) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).heightIn(min = 6.dp).clip(RCShapes.Pill).background(RC.Accent))
    }
}

private fun formatTook(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(1)
    return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
}
