package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

@Composable
fun RCBottomSheet(
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalDockedSheet.current) {
        DockedSheet(onDismiss, content)
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = RC.Surface,
        contentColor = RC.TextPrimary,
        shape = RCShapes.Sheet,
        scrimColor = RC.TextPrimary.copy(alpha = 0.35f),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 40.dp, height = 4.dp).clip(RCShapes.Pill).background(RC.Border))
        },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), content = content)
    }
}

/** Friendly error sheet with an optional retry. */
@Composable
fun ErrorSheet(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null,
    icon: LucideIcon = Lucide.TriangleAlert,
    retryLabel: String = "Try again",
) {
    RCBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(RC.AccentCircle), contentAlignment = Alignment.Center) {
                LIcon(icon, null, tint = RC.AccentSoft, size = 26.dp)
            }
            VSpacer(16.dp)
            Text(title, style = RCType.CardTitle, textAlign = TextAlign.Center)
            VSpacer(6.dp)
            Text(message, style = RCType.Body, textAlign = TextAlign.Center)
            VSpacer(24.dp)
            if (onRetry != null) {
                PrimaryButton(retryLabel, onClick = { onDismiss(); onRetry() })
                VSpacer(10.dp)
                PrimaryButton("Not now", onClick = onDismiss, kind = ButtonKind.Surface)
            } else PrimaryButton("Got it", onClick = onDismiss, kind = ButtonKind.Cream)
        }
    }
}

private val DialogShape = com.reelcap.app.ui.theme.SmoothCorners(28.dp)
private val dialogGround: androidx.compose.ui.graphics.Color get() = if (RC.dark) RC.Surface else RC.Bg

/** Single-line text input dialog (rename etc.). */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    singleLine: Boolean = true,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(DialogShape).background(dialogGround).padding(20.dp),
        ) {
            Text(title, style = RCType.SubTitle.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 4.dp))
            VSpacer(16.dp)
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = singleLine,
                textStyle = RCType.BodyRow,
                cursorBrush = SolidColor(RC.Accent),
                keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
                keyboardActions = KeyboardActions(onDone = { onConfirm(value.text) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .clip(RCShapes.SmallCard)
                    .background(if (RC.dark) RC.SurfaceRaised else RC.Surface)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            )
            VSpacer(20.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Cancel", onDismiss, Modifier.weight(1f), kind = ButtonKind.Surface)
                PrimaryButton(confirmLabel, { onConfirm(value.text) }, Modifier.weight(1f))
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** Two-button confirmation dialog. */
@Composable
fun ConfirmDialog(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false, dismissLabel: String = "Cancel") {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(DialogShape).background(dialogGround).padding(20.dp)) {
            Text(title, style = RCType.SubTitle.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 4.dp))
            VSpacer(7.dp)
            Text(message, style = RCType.Body.copy(fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.padding(horizontal = 4.dp))
            VSpacer(22.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(dismissLabel, onDismiss, Modifier.weight(1f), kind = ButtonKind.Surface)
                PrimaryButton(confirmLabel, onConfirm, Modifier.weight(1f), kind = if (danger) ButtonKind.Accent else ButtonKind.Cream)
            }
        }
    }
}

@Composable
fun RCSnackbar(data: androidx.compose.material3.SnackbarData) {
    Row(
        Modifier.fillMaxWidth().shadow(14.dp, RCShapes.Card).clip(RCShapes.Card).background(RC.TextPrimary).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(data.visuals.message, style = RCType.Body.copy(fontWeight = FontWeight.Medium), color = RC.OnInk, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
        data.visuals.actionLabel?.let { label ->
            Text(label, style = RCType.Button.copy(fontWeight = FontWeight.Bold), color = if (RC.dark) RC.Accent else androidx.compose.ui.graphics.Color(0xFFFF7A66), modifier = Modifier.pressScale(onClick = { data.performAction() }).padding(12.dp))
        }
    }
}

/**
 * When true, [RCBottomSheet] renders as a frosted panel docked in place (the editor shrinks its
 * preview to make room) instead of a modal sheet over everything.
 */
val LocalDockedSheet = androidx.compose.runtime.compositionLocalOf { false }

/** Closes the docked panel; its title row shows the round tick that does it. */
val LocalSheetDone = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

/** Whether the keyboard is up. */
@Composable
fun keyboardOpen(): Boolean = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0

@Composable
private fun DockedSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    val typing = keyboardOpen()
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RCShapes.Sheet, strong = true, elevation = 0.dp)
            // Above the keyboard there is no navigation bar to clear.
            .then(if (typing) Modifier else Modifier.navigationBarsPadding())
            .padding(bottom = 10.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 2.dp).size(width = 36.dp, height = 4.dp).clip(RCShapes.Pill).background(RC.TextPrimary.copy(alpha = 0.18f)))
        androidx.compose.runtime.CompositionLocalProvider(LocalSheetDone provides onDismiss) { content() }
    }
}

/** The name of a panel, what it can do in a word or two on the right, and the tick that closes it when docked. */
@Composable
fun SheetTitle(title: String, trailing: @Composable () -> Unit = {}) {
    val done = LocalSheetDone.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = RCType.SubTitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
        if (done != null) Box(
            // Typed words are saved when their field lets go of the keyboard, so that comes first.
            Modifier.size(36.dp).pressScale(scaleTo = 0.9f) { focus.clearFocus(); done() }.clip(CircleShape).background(RC.TextPrimary),
            contentAlignment = Alignment.Center,
        ) { LIcon(Lucide.Check, "Done", tint = RC.OnInk, size = 18.dp, strokeWidth = 2.6f) }
    }
}

/** A small pill button for the title row of a panel. */
@Composable
fun TitleAction(label: String, icon: LucideIcon? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.pressScale(enabled = enabled, onClick = onClick).clip(RCShapes.Pill).background(RC.AccentTint).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            LIcon(icon, null, tint = RC.AccentSoft, size = 14.dp, strokeWidth = 2.4f)
            HSpacer(5.dp)
        }
        Text(label, style = RCType.NavLabel.copy(fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = RC.AccentSoft, maxLines = 1)
    }
}

/**
 * A tool's panel: the title stays put and everything under it scrolls, however little room there is.
 * With [scroll] off the content brings its own list (give that `weight(1f, fill = false)`).
 */
@Composable
fun ToolSheet(
    title: String,
    onDismiss: () -> Unit,
    action: @Composable () -> Unit = {},
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    RCBottomSheet(onDismiss = onDismiss) {
        SheetTitle(title, action)
        if (!scroll) content()
        else {
            val state = androidx.compose.foundation.rememberScrollState()
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().fadingEdges(state).verticalScroll(state).padding(bottom = 6.dp), content = content)
        }
    }
}

/** Fades the top and bottom of a scrolling area while there is more to see that way. */
fun Modifier.fadingEdges(state: androidx.compose.foundation.ScrollState, edge: androidx.compose.ui.unit.Dp = 18.dp): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = edge.toPx().coerceAtMost(size.height / 4)
        if (h <= 0f) return@drawWithContent
        // Eased in over the first part of the scroll, so nothing pops.
        val top = (state.value / h).coerceIn(0f, 1f)
        val bottom = ((state.maxValue - state.value) / h).coerceIn(0f, 1f)
        val solid = androidx.compose.ui.graphics.Color.Black
        if (top > 0f) drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(solid.copy(alpha = 1f - top), solid), 0f, h),
            size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
        if (bottom > 0f) drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(solid, solid.copy(alpha = 1f - bottom)), size.height - h, size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h),
            size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

/** The same for a row that scrolls sideways, so its last item fades out instead of being cut off. */
fun Modifier.fadingSides(state: androidx.compose.foundation.ScrollState, edge: androidx.compose.ui.unit.Dp = 22.dp): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = edge.toPx().coerceAtMost(size.width / 4)
        if (w <= 0f) return@drawWithContent
        val left = (state.value / w).coerceIn(0f, 1f)
        val right = ((state.maxValue - state.value) / w).coerceIn(0f, 1f)
        val solid = androidx.compose.ui.graphics.Color.Black
        if (left > 0f) drawRect(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(solid.copy(alpha = 1f - left), solid), 0f, w),
            size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
        if (right > 0f) drawRect(
            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(solid, solid.copy(alpha = 1f - right)), size.width - w, size.width),
            topLeft = androidx.compose.ui.geometry.Offset(size.width - w, 0f),
            size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

/** A short message that floats over the screen for a moment. */
@Composable
fun MessagePill(message: String?, modifier: Modifier = Modifier, onGone: () -> Unit) {
    // Keeps its words while it fades out.
    var shown by remember { mutableStateOf("") }
    if (message != null) shown = message
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        kotlinx.coroutines.delay(1800L + message.length * 28L)
        onGone()
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = message != null, modifier = modifier,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { -it / 2 },
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { -it / 2 },
    ) {
        Text(
            shown, style = RCType.Body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = RC.OnInk, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 28.dp).pressScale(onClick = onGone).shadow(14.dp, RCShapes.Card).clip(RCShapes.Card).background(RC.TextPrimary).padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}
