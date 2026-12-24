package com.reelcap.app.ui.projects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import com.reelcap.app.ui.components.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.Project
import com.reelcap.app.ui.components.EmptyState
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.LargeHeader
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.ProjectRow
import com.reelcap.app.ui.components.RCSnackbar
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.TextInputDialog
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCDimens
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import kotlinx.coroutines.launch

/** Deletes a project with a few seconds to undo it; leaving the screen ends the wait. Used by Home and Projects. */
@Composable
fun rememberProjectDelete(vm: ProjectsViewModel, snackbar: SnackbarHostState): (Project) -> Unit {
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.commitPending() } }
    return remember(vm, snackbar) {
        { p: Project ->
            // A single swipe can be reported more than once.
            if (vm.requestDelete(p.id)) scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val r = snackbar.showSnackbar("Deleted “${p.name}”", actionLabel = "Undo", duration = SnackbarDuration.Short)
                if (r == SnackbarResult.ActionPerformed) vm.undoDelete(p.id) else vm.commitDelete(p.id)
            }
            Unit
        }
    }
}

@Composable
fun ProjectsScreen(onOpenProject: (Project) -> Unit) {
    val vm: ProjectsViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(state.query.isNotEmpty()) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val delete = rememberProjectDelete(vm, snackbar)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            LargeHeader(com.reelcap.app.ui.update.liveText("projects.title", "Projects")) {
                HeaderIconButton(if (searching) Lucide.X else Lucide.Search, if (searching) "Close search" else "Search", {
                    searching = !searching
                    if (!searching) vm.setQuery("")
                })
            }
            AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                SearchField(state.query, vm::setQuery, "Search projects and captions")
            }
            PillSegmented(
                ProjectFilter.entries, state.filter, vm::setFilter, label = { it.label },
                modifier = Modifier.padding(horizontal = RCDimens.ScreenPadding, vertical = 16.dp),
            )
            when {
                state.loading -> Column(Modifier.padding(horizontal = RCDimens.ScreenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(5) { Shimmer(Modifier.fillMaxWidth().height(72.dp)) }
                }
                state.visible.isEmpty() -> EmptyState(
                    Lucide.FolderOpen,
                    when {
                        state.query.isNotBlank() -> "No matches"
                        state.all.isEmpty() -> "No projects yet"
                        state.filter == ProjectFilter.Exported -> "Nothing exported yet"
                        else -> "No drafts"
                    },
                    when {
                        state.query.isNotBlank() -> "Try a different word."
                        state.all.isEmpty() -> "Tap + to caption your first video."
                        state.filter == ProjectFilter.Exported -> "Export a reel and it shows up here."
                        else -> "All your reels are exported."
                    },
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = com.reelcap.app.ui.components.NavBarClearance)) {
                    itemsIndexed(state.visible, key = { _, p -> p.id }) { i, p ->
                        val dismiss = rememberSwipeToDismissBoxState(
                            confirmValueChange = { v -> if (v == SwipeToDismissBoxValue.EndToStart) delete(p); true },
                        )
                        // After Undo the row comes back remembering it was swiped away: slide it in again.
                        LaunchedEffect(Unit) { if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) dismiss.reset() }
                        SwipeToDismissBox(
                            state = dismiss,
                            enableDismissFromStartToEnd = false,
                            modifier = Modifier.animateItem().staggeredAppear(i, p.id),
                            backgroundContent = {
                                Box(Modifier.fillMaxSize().background(RC.Danger.copy(alpha = 0.18f)).padding(end = 28.dp), contentAlignment = Alignment.CenterEnd) {
                                    LIcon(Lucide.Trash2, "Delete", tint = RC.Danger)
                                }
                            },
                        ) {
                            ProjectRow(
                                project = p,
                                thumb = vm.thumb(p.id),
                                onClick = { vm.retryIfFailed(p); onOpenProject(p) },
                                onRename = { renaming = p },
                                onDuplicate = { vm.duplicate(p.id) },
                                onDelete = { delete(p) },
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = com.reelcap.app.ui.components.NavBarClearance)) { RCSnackbar(it) }
    }

    renaming?.let { p ->
        TextInputDialog("Rename project", p.name, onDismiss = { renaming = null }, onConfirm = { vm.rename(p.id, it); renaming = null })
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String) {
    val focus = remember { FocusRequester() }
    Row(
        Modifier
            .padding(horizontal = RCDimens.ScreenPadding)
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RCShapes.SmallCard)
            .background(RC.Surface)
            .border(1.dp, RC.Border, RCShapes.SmallCard)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(Lucide.Search, null, tint = RC.TextTertiary, size = 18.dp)
        Box(Modifier.padding(start = 10.dp).weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = RCType.BodyRow, color = RC.TextTertiary)
            BasicTextField(value, onChange, singleLine = true, textStyle = RCType.BodyRow, cursorBrush = SolidColor(RC.Accent), modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
