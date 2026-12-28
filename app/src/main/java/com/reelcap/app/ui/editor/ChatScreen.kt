package com.reelcap.app.ui.editor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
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
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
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
fun ChatScreen(vm: EditorViewModel, draft: String = "", onClose: () -> Unit) {
    val requests by vm.chat.collectAsStateWithLifecycle()
    val progress by vm.chatProgress.collectAsStateWithLifecycle()
    val undoable by vm.chatUndoable.collectAsStateWithLifecycle()
    val memory by vm.chatMemory.collectAsStateWithLifecycle()
    val hasAi by vm.hasAi.collectAsStateWithLifecycle()
    val offer by vm.aiOffer.collectAsStateWithLifecycle()
    val check by vm.aiCheck.collectAsStateWithLifecycle()
    val purchase by vm.purchaseEvents.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val ai = com.reelcap.app.update.Live.current.ai
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val haptic = rememberHaptic()
    var input by rememberSaveable { mutableStateOf(draft) }
    val busy = requests.any { it.state == ChatState.WAITING || it.state == ChatState.RUNNING }
    val list = rememberLazyListState()
    LaunchedEffect(requests.size, requests.lastOrNull()?.state) {
        if (requests.isNotEmpty()) list.animateScrollToItem(requests.lastIndex)
    }
    val attached by vm.attached.collectAsStateWithLifecycle()
    val adding by vm.addingPicture.collectAsStateWithLifecycle()
    val backdrop by vm.backdropNow.collectAsStateWithLifecycle()
    val editor by vm.state.collectAsStateWithLifecycle()
    val pictures = editor.project?.pictures.orEmpty()
    // The picture an answer waits for: with one attached and nothing written, that is what it's for.
    val asked = requests.lastOrNull()?.takeIf { it.needs.isNotEmpty() }
    val send = {
        if (input.isNotBlank() || attached.isNotEmpty()) {
            haptic.tick()
            // Out of requests, the words stay: nothing was sent.
            val goes = check.allowed || (input.isBlank() && asked != null)
            vm.sendChat(input.trim())
            if (goes) input = ""
        }
    }
    val pickAttached = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(MAX_ATTACHED)) { uris -> if (uris.isNotEmpty()) vm.attachPictures(uris) }
    val pickAsked = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.chat.value.lastOrNull { it.needs.isNotEmpty() }?.let { vm.giveChatPicture(it.id, uri) } }
    val onlyPictures = androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)
    // A phone without any gallery app would throw here.
    fun pick(open: () -> Unit) { haptic.tick(); runCatching(open).onFailure { vm.say("No gallery app was found on this phone.") } }
    // The screen's bars as the editor sees them: the chat's own window sometimes gets no insets
    // on its first frames, so these are the floor for its padding.
    val outerTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val outerBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
    var models by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshAiUsage() }
    LaunchedEffect(Unit) {
        com.reelcap.app.ui.navigation.DebugNav.chatModels.collect { if (it) { com.reelcap.app.ui.navigation.DebugNav.chatModels.value = false; models = true } }
    }
    val inTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val inBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        Modifier.fillMaxSize().background(RC.Bg)
            .padding(top = maxOf(inTop, outerTop), bottom = if (inBottom > 0.dp) 0.dp else outerBottom)
            .navigationBarsPadding().imePadding(),
    ) {
        // -------------------------------------------------------------------- top bar
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Lucide.X, "Close chat", onClose)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                // The model in use; tap for the list, like a chat app's model menu.
                Row(
                    Modifier.pressScale(scaleTo = 0.96f) { haptic.tick(); models = !models }.clip(SmoothCorners(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ai.safeName, style = RCType.BodyRow.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp), color = RC.TextPrimary)
                    if (ai.beta) {
                        Box(Modifier.width(6.dp))
                        Text("BETA", style = RCType.Meta.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp), color = RC.TextTertiary)
                    }
                    Box(Modifier.width(4.dp))
                    val turn by androidx.compose.animation.core.animateFloatAsState(if (models) 180f else 0f, tween(200), label = "chev")
                    LIcon(Lucide.ChevronDown, null, tint = RC.TextTertiary, size = 16.dp, modifier = Modifier.graphicsLayer { rotationZ = turn })
                }
            }
            if (requests.isNotEmpty() && !busy) IconButton(Lucide.SquarePen, "New chat") { haptic.tick(); vm.clearChat() }
            else Box(Modifier.size(44.dp))
        }
        if (hasAi) Allowance(check.promptsLeft, ai.prompts, check.why, check.allowed)
        else Box(Modifier.fillMaxWidth().height(1.dp).background(RC.Divider))

        // -------------------------------------------------------------------- conversation
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (requests.isEmpty()) Intro(ai.safeName, memory.reading, memory.brief, ai.prompts, hasAi)
            else LazyColumn(
                Modifier.fillMaxSize(), state = list,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                items(requests, key = { it.id }) { r ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        UserMessage(r.text, r.at, r.pictures.mapNotNull { pictures.getOrNull(it - 1) }, vm)
                        Answer(
                            ai.safeName, r, progress[r.id], undoable == r.id, onUndo = { haptic.tick(); vm.undoChat(r.id) },
                            onPicture = if (r.id == asked?.id) ({ pick { pickAsked.launch(onlyPictures) } }) else null, adding = adding,
                        )
                    }
                }
            }
            ModelMenu(models, ai.safeName, ai.safeUpcoming) { models = false }
            // The chat covers the editor, so what the editor has to say shows here too.
            com.reelcap.app.ui.components.MessagePill(
                message, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), onGone = vm::clearMessage,
            )
        }

        // -------------------------------------------------------------------- composer, or the plan
        backdrop?.let { BackdropLine(it, vm::retryBackdrop, Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp)) }
        if (!hasAi) Upsell(ai.safeName, ai.videos, ai.prompts, offer, (purchase as? com.reelcap.app.data.PurchaseEvent.Error)?.message) {
            activity?.let(vm::buyAi)
        } else {
            Composer(
                text = input, onText = { input = it.take(400) }, model = ai.safeName, busy = busy, enabled = check.allowed,
                onSend = send, onStop = { haptic.tick(); vm.stopChat() },
                attached = attached.mapNotNull { n -> pictures.getOrNull(n - 1)?.let { n to it } }, adding = adding, answersAsk = asked != null, vm = vm,
                onAttach = { if (attached.size >= MAX_ATTACHED) vm.say("One message can carry $MAX_ATTACHED pictures.") else pick { pickAttached.launch(onlyPictures) } },
            )
            Text(
                com.reelcap.app.ui.update.liveText("chat.disclaimer", "${ai.safeName} can make mistakes. Check your video before you post it."),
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
    Box(Modifier.size(44.dp).pressScale(scaleTo = 0.9f, onClick = onClick).clip(CircleShape), contentAlignment = Alignment.Center) {
        LIcon(icon, label, tint = RC.TextPrimary, size = 22.dp)
    }
}

/** Requests left on this video: a row of segments that empty as they are used. */
@Composable
private fun Allowance(left: Int, total: Int, why: String?, allowed: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                why ?: "$left of $total requests left on this video",
                style = RCType.Meta.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium), color = if (allowed) RC.TextSecondary else RC.Danger,
                maxLines = 1, modifier = Modifier.weight(1f),
            )
        }
        VSpacer(6.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val n = total.coerceIn(1, 20)
            repeat(n) { i ->
                val on = i < left
                val c by androidx.compose.animation.animateColorAsState(if (on) RC.TextPrimary else RC.SurfaceRaised, tween(300), label = "seg")
                Box(Modifier.weight(1f).height(3.dp).clip(RCShapes.Pill).background(c))
            }
        }
    }
}

/** The model list under the title: the live one, then the ones on their way (locked). */
@Composable
private fun ModelMenu(open: Boolean, name: String, upcoming: List<com.reelcap.app.update.LiveConfig.Ai.Upcoming>, onClose: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(open, enter = androidx.compose.animation.fadeIn(tween(150)), exit = androidx.compose.animation.fadeOut(tween(150))) {
        Box(Modifier.fillMaxSize().pressScale(scaleTo = 1f, onClick = onClose).background(Color.Black.copy(alpha = if (RC.dark) 0.5f else 0.18f)))
    }
    androidx.compose.animation.AnimatedVisibility(
        open,
        enter = androidx.compose.animation.fadeIn(tween(160)) + androidx.compose.animation.scaleIn(tween(180), initialScale = 0.94f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)),
        exit = androidx.compose.animation.fadeOut(tween(120)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        val shape = SmoothCorners(18.dp)
        Column(
            Modifier.fillMaxWidth().graphicsLayer { shadowElevation = 24f; this.shape = shape; clip = true }
                .background(if (RC.dark) RC.SurfaceRaised else RC.Bg).border(1.dp, RC.Border, shape).padding(vertical = 6.dp),
        ) {
            Text("Model", style = RCType.Meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp), color = RC.TextTertiary,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
            ModelRow(name, com.reelcap.app.ui.update.liveText("chat.model.about", "Edits your video from a message"), null, selected = true, onClick = onClose)
            upcoming.forEach { m -> ModelRow(m.name, m.about, m.note, selected = false, onClick = {}) }
        }
    }
}

@Composable
private fun ModelRow(name: String, about: String, note: String?, selected: Boolean, onClick: () -> Unit) {
    val locked = note != null
    Row(
        Modifier.fillMaxWidth().pressScale(scaleTo = if (locked) 1f else 0.98f, enabled = !locked, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = RCType.BodyRow.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = if (locked) RC.TextSecondary else RC.TextPrimary)
                if (note != null) {
                    Box(Modifier.width(8.dp))
                    Text(
                        note, style = RCType.Meta.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold), color = RC.TextSecondary,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(RC.Surface).border(1.dp, RC.Border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (about.isNotBlank()) Text(about, style = RCType.Meta.copy(fontSize = 12.5.sp), color = RC.TextTertiary, maxLines = 1)
        }
        Box(Modifier.width(12.dp))
        if (selected) LIcon(Lucide.Check, "Selected", tint = RC.TextPrimary, size = 18.dp, strokeWidth = 2.4f)
        else if (locked) LIcon(Lucide.Lock, "Locked", tint = RC.TextTertiary, size = 16.dp)
    }
}

/**
 * The empty chat: what the model knows about this video, then what it can do, as plain reference
 * (nothing to tap: the person writes their own request).
 */
@Composable
private fun Intro(name: String, reading: Float?, brief: String, prompts: Int, hasAi: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Text(
            com.reelcap.app.ui.update.liveText("chat.empty.title", "Describe the edit.\nI'll make it."),
            style = RCType.ScreenTitle.copy(fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
            color = RC.TextPrimary,
        )
        VSpacer(8.dp)
        Text(
            com.reelcap.app.ui.update.liveText("chat.empty.body", "Write what you want changed, in any language. $name reads your video and edits it for you."),
            style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = RC.TextSecondary,
        )
        VSpacer(22.dp)
        // What it knows about this video.
        val shape = SmoothCorners(16.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(RC.Surface).border(1.dp, RC.Border, shape).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LIcon(Lucide.Film, null, tint = RC.TextSecondary, size = 15.dp)
                Box(Modifier.width(8.dp))
                Text("This video", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = RC.TextSecondary)
            }
            VSpacer(8.dp)
            when {
                reading != null -> {
                    Text("Reading your video…", style = RCType.Body.copy(fontSize = 14.sp), color = RC.TextPrimary)
                    VSpacer(10.dp)
                    ProgressLine(reading)
                }
                brief.isNotBlank() -> Text(brief, style = RCType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = RC.TextPrimary, maxLines = 5)
                else -> Text(
                    if (hasAi) "$name reads your captions when you send your first request. Each video gets $prompts requests."
                    else "$name reads your captions and edits from your request.",
                    style = RCType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = RC.TextPrimary,
                )
            }
        }
        VSpacer(22.dp)
        Text("What it can change", style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = RC.TextTertiary)
        VSpacer(6.dp)
        listOf(
            Lucide.Captions to "Caption style, size and position",
            Lucide.Type to "Titles, pop-ups, lists and a corner icon",
            Lucide.Fullscreen to "Full-screen scenes, drawn new for your video",
            Lucide.Scissors to "Pauses, cuts and zooms",
            Lucide.Palette to "Colour, and opening and ending screens",
            Lucide.Image to "Your logo or photo, placed where you say",
            Lucide.UserRound to "The background behind you: remove or change it",
        ).forEach { (icon, label) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                LIcon(icon, null, tint = RC.TextSecondary, size = 17.dp)
                Box(Modifier.width(14.dp))
                Text(label, style = RCType.Body.copy(fontSize = 14.5.sp), color = RC.TextPrimary)
            }
        }
    }
}

@Composable
private fun Composer(
    text: String, onText: (String) -> Unit, model: String, busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit,
    attached: List<Pair<Int, com.reelcap.app.data.Picture>>, adding: Boolean, answersAsk: Boolean, vm: EditorViewModel, onAttach: () -> Unit,
) {
    val shape = SmoothCorners(22.dp)
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
            .clip(shape).background(RC.Surface).border(1.dp, RC.Border, shape),
    ) {
    androidx.compose.animation.AnimatedVisibility(attached.isNotEmpty() || adding) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            attached.forEach { (n, pic) ->
                Box {
                    PictureThumb(vm, pic, 60.dp)
                    // Big enough for a finger, small enough to see the picture.
                    Box(
                        Modifier.align(Alignment.TopEnd).pressScale(scaleTo = 0.85f) { vm.dropAttached(n) }.padding(start = 10.dp, bottom = 10.dp, top = 3.dp, end = 3.dp)
                            .size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center,
                    ) { LIcon(Lucide.X, "Remove picture", tint = Color.White, size = 12.dp, strokeWidth = 2.6f) }
                }
            }
            if (adding) Box(Modifier.size(60.dp).clip(RCShapes.SmallCard).background(RC.SurfaceRaised), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = RC.TextSecondary, strokeWidth = 2.dp)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.size(36.dp).pressScale(scaleTo = 0.9f, enabled = enabled || answersAsk, onClick = onAttach).clip(CircleShape).background(RC.SurfaceRaised),
            contentAlignment = Alignment.Center,
        ) { LIcon(Lucide.Plus, "Attach a picture or logo", tint = if (enabled || answersAsk) RC.TextPrimary else RC.TextTertiary, size = 19.dp, strokeWidth = 2.3f) }
        Box(Modifier.width(10.dp))
        Box(Modifier.weight(1f).heightIn(min = 36.dp).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(
                if (enabled) com.reelcap.app.ui.update.liveText("chat.placeholder", "Ask $model to edit…") else "No requests left on this video",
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
        Box(Modifier.width(8.dp))
        // The picture an answer asked for costs nothing, so it also goes with no requests left.
        val canSend = !adding && ((enabled && (text.isNotBlank() || attached.isNotEmpty())) || (answersAsk && text.isBlank() && attached.isNotEmpty()))
        val stop = !canSend && busy
        val bg by androidx.compose.animation.animateColorAsState(if (canSend || stop) RC.TextPrimary else RC.SurfaceRaised, tween(160), label = "send")
        Box(
            Modifier.size(36.dp)
                .pressScale(scaleTo = 0.9f, enabled = canSend || stop) { if (canSend) onSend() else onStop() }.clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center,
        ) {
            LIcon(
                if (stop) Lucide.Square else Lucide.ArrowUp, if (stop) "Stop" else "Send",
                tint = if (canSend || stop) RC.Bg else RC.TextTertiary,
                size = if (stop) 12.dp else 18.dp, strokeWidth = 2.6f,
            )
        }
    }
    }
}

@Composable
private fun Upsell(name: String, videos: Int, prompts: Int, offer: com.reelcap.app.data.AiOffer?, error: String?, onBuy: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(SmoothCorners(22.dp)).background(RC.Surface)
            .border(1.dp, RC.Border, SmoothCorners(22.dp)).padding(18.dp),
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
private fun UserMessage(text: String, at: Long, pictures: List<com.reelcap.app.data.Picture>, vm: EditorViewModel) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (pictures.isNotEmpty()) Row(Modifier.padding(bottom = if (text.isBlank()) 0.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pictures.forEach { PictureThumb(vm, it, if (pictures.size == 1) 132.dp else 84.dp) }
        }
        if (text.isNotBlank()) Text(
            text, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = RC.TextPrimary,
            modifier = Modifier.widthIn(max = 290.dp)
                .clip(SmoothCorners(18.dp))
                .background(RC.Surface).border(1.dp, RC.Border, SmoothCorners(18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
        if (at > 0) Text(remember(at) { clock(at) }, style = RCType.Meta.copy(fontSize = 10.5.sp), color = RC.TextTertiary, modifier = Modifier.padding(top = 4.dp, end = 4.dp))
    }
}

/** The model's side of the thread: plain text, then what it changed. */
@Composable
private fun Answer(name: String, r: ChatRequest, progress: Float?, canUndo: Boolean, onUndo: () -> Unit, onPicture: (() -> Unit)? = null, adding: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(end = 12.dp)) {
        Text(name, style = RCType.Meta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = RC.TextTertiary)
        VSpacer(6.dp)
        when (r.state) {
            ChatState.WAITING -> Thinking("Queued", null)
            ChatState.RUNNING -> {
                val at = progress ?: 0f
                val drawing = at >= com.reelcap.app.smart.ChatRunner.DRAWING
                Thinking(if (drawing) "Drawing your scene" else if (at < 0.15f) "Reading your video" else "Thinking it through", r.id, checkAfter = if (drawing || at < 0.15f) 0 else 7)
                VSpacer(4.dp)
                Text("You can close the chat and keep editing.", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
            }
            ChatState.DONE -> {
                if (r.thought.isNotBlank()) {
                    ThoughtFold(r.thought, r.tookMs)
                    VSpacer(8.dp)
                }
                Text(r.reply, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = RC.TextPrimary)
                if (onPicture != null) {
                    VSpacer(12.dp)
                    Row(
                        Modifier.pressScale(enabled = !adding, onClick = onPicture).clip(RCShapes.Pill).background(RC.TextPrimary).padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LIcon(Lucide.Image, null, tint = RC.Bg, size = 16.dp)
                        Box(Modifier.width(8.dp))
                        Text(if (adding) "Adding…" else "Choose picture", style = RCType.Meta.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = RC.Bg)
                    }
                }
                if (r.changes.isNotEmpty()) {
                    VSpacer(12.dp)
                    val shape = SmoothCorners(14.dp)
                    Column(Modifier.fillMaxWidth().clip(shape).background(RC.Surface).border(1.dp, RC.Border, shape).padding(vertical = 6.dp)) {
                        r.changes.forEachIndexed { i, c ->
                            if (i > 0) Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(1.dp).background(RC.Divider))
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp).clip(CircleShape).background(RC.Success.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                    LIcon(Lucide.Check, null, tint = RC.Success, size = 11.dp, strokeWidth = 3f)
                                }
                                Box(Modifier.width(10.dp))
                                Text(c, style = RCType.Meta.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium), color = RC.TextPrimary)
                            }
                        }
                    }
                }
                VSpacer(8.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (r.tookMs > 0 && r.thought.isBlank()) Text(formatTook(r.tookMs), style = RCType.Meta.copy(fontSize = 11.5.sp), color = RC.TextTertiary)
                    Box(Modifier.weight(1f))
                    if (canUndo) Row(
                        Modifier
                            .pressScale(onClick = onUndo).clip(RoundedCornerShape(8.dp)).border(1.dp, RC.Border, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LIcon(Lucide.Undo2, null, tint = RC.TextPrimary, size = 14.dp)
                        Box(Modifier.width(6.dp))
                        Text("Undo", style = RCType.Meta.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold), color = RC.TextPrimary)
                    }
                }
            }
            ChatState.FAILED -> Row(
                Modifier.clip(SmoothCorners(12.dp)).background(RC.Danger.copy(alpha = 0.08f)).padding(horizontal = 12.dp, vertical = 9.dp),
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

/** What's happening, with a light sweeping across the words and, while it runs, the seconds so far. */
@Composable
private fun Thinking(label: String, runKey: String?, checkAfter: Int = 0) {
    val t = rememberInfiniteTransition(label = "thinking")
    val sweep by t.animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    var secs by remember(runKey) { mutableStateOf(0) }
    if (runKey != null) LaunchedEffect(runKey) { while (true) { kotlinx.coroutines.delay(1000); secs++ } }
    Row(Modifier.height(22.dp), verticalAlignment = Alignment.CenterVertically) {
        val base = RC.TextTertiary
        val hi = RC.TextPrimary
        Text(
            // After the first draft, Spark goes back over it against the request and the video.
            if (checkAfter > 0 && secs >= checkAfter) "Double-checking its work" else label,
            style = RCType.Body.copy(
                fontSize = 15.sp, fontWeight = FontWeight.Medium,
                brush = Brush.linearGradient(
                    0f to base, (sweep - 0.2f).coerceIn(0f, 1f) to base, sweep.coerceIn(0f, 1f) to hi, (sweep + 0.2f).coerceIn(0f, 1f) to base, 1f to base,
                    start = androidx.compose.ui.geometry.Offset(0f, 0f), end = androidx.compose.ui.geometry.Offset(400f, 0f),
                ),
            ),
        )
        if (runKey != null && secs > 0) {
            Box(Modifier.width(8.dp))
            Text("${secs}s", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextTertiary)
        }
    }
}

/** "Thought for Ns": tap to read what the model weighed before it answered. */
@Composable
private fun ThoughtFold(thought: String, tookMs: Long) {
    var open by rememberSaveable(thought) { mutableStateOf(false) }
    val secs = (tookMs / 1000).coerceAtLeast(1)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.pressScale(onClick = { open = !open }).clip(RoundedCornerShape(8.dp)).padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LIcon(Lucide.Brain, null, tint = RC.TextTertiary, size = 14.dp)
            Box(Modifier.width(6.dp))
            Text(
                if (tookMs > 0) "Thought for ${if (secs < 60) "${secs}s" else "${secs / 60}m ${secs % 60}s"}" else "Thought it through",
                style = RCType.Meta.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = RC.TextTertiary,
            )
            Box(Modifier.width(2.dp))
            LIcon(if (open) Lucide.ChevronDown else Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 14.dp)
        }
        if (open) {
            VSpacer(6.dp)
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                Box(Modifier.width(2.dp).fillMaxSize().clip(RCShapes.Pill).background(RC.Border))
                Box(Modifier.width(10.dp))
                Text(
                    thought.replace("**", ""),
                    style = RCType.Meta.copy(fontSize = 13.sp, lineHeight = 19.sp), color = RC.TextSecondary,
                )
            }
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
