package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
            Modifier.fillMaxWidth().clip(RCShapes.BigCard).background(RC.Surface).border(1.dp, RC.Border, RCShapes.BigCard).padding(22.dp),
        ) {
            Text(title, style = RCType.SubTitle)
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
                    .background(RC.SurfaceRaised)
                    .border(1.dp, RC.AccentBorder, RCShapes.SmallCard)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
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
        Column(Modifier.fillMaxWidth().clip(RCShapes.BigCard).background(RC.Surface).border(1.dp, RC.Border, RCShapes.BigCard).padding(22.dp)) {
            Text(title, style = RCType.SubTitle)
            VSpacer(8.dp)
            Text(message, style = RCType.Body)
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
        Modifier.fillMaxWidth().clip(RCShapes.SmallCard).background(RC.SurfaceRaised).border(1.dp, RC.Border, RCShapes.SmallCard).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(data.visuals.message, style = RCType.Body, color = RC.TextPrimary, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
        data.visuals.actionLabel?.let { label ->
            Text(label, style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = { data.performAction() }).padding(12.dp))
        }
    }
}

/**
 * When true, [RCBottomSheet] renders as a frosted panel docked in place (the editor shrinks its
 * preview to make room) instead of a modal sheet over everything.
 */
val LocalDockedSheet = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun DockedSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RCShapes.Sheet, strong = true, elevation = 0.dp)
            .navigationBarsPadding()
            .padding(bottom = 10.dp),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 6.dp, end = 10.dp)) {
            Box(Modifier.align(Alignment.TopCenter).size(width = 36.dp, height = 4.dp).clip(RCShapes.Pill).background(RC.TextPrimary.copy(alpha = 0.18f)))
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 4.dp).size(36.dp).clip(CircleShape).background(RC.TextPrimary).pressScale(scaleTo = 0.9f, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { LIcon(Lucide.Check, "Done", tint = RC.OnInk, size = 18.dp, strokeWidth = 2.6f) }
        }
        content()
    }
}
