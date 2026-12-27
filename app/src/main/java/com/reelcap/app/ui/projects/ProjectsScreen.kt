package com.reelcap.app.ui.projects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.R
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.data.Project
import com.reelcap.app.data.Templates
import com.reelcap.app.ui.components.EmptyState
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.LargeHeader
import com.reelcap.app.ui.components.NavBarClearance
import com.reelcap.app.ui.components.PrimaryButton
import com.reelcap.app.ui.components.ProjectCard
import com.reelcap.app.ui.components.RCChip
import com.reelcap.app.ui.components.RCSnackbar
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TextInputDialog
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.templates.TemplatePreview
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.ui.update.liveText
import kotlinx.coroutines.launch

private val Side = 18.dp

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

/** Every reel, newest first, as a grid of pictures. */
@Composable
fun ProjectsScreen(onOpenProject: (Project) -> Unit) {
    val vm: ProjectsViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(state.query.isNotEmpty()) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val delete = rememberProjectDelete(vm, snackbar)
    val none = !state.loading && state.all.isEmpty()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            LargeHeader(liveText("projects.title", "Projects")) {
                if (!none) HeaderIconButton(if (searching) Lucide.X else Lucide.Search, if (searching) "Close search" else "Search", {
                    searching = !searching
                    if (!searching) vm.setQuery("")
                })
            }
            if (none) FirstReel(vm.renderer)
            else {
                AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    SearchField(state.query, vm::setQuery, "Search projects and captions")
                }
                Row(Modifier.padding(horizontal = Side, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProjectFilter.entries.forEach { f -> RCChip(f.label, state.filter == f, { vm.setFilter(f) }) }
                }
                LazyVerticalGrid(
                    GridCells.Fixed(2), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = Side, end = Side, bottom = NavBarClearance),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (state.loading) items(4) { Shimmer(Modifier.fillMaxWidth().aspectRatio(0.78f), SmoothCorners(22.dp)) }
                    else if (state.visible.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(
                            if (state.query.isNotBlank()) Lucide.Search else Lucide.FolderOpen,
                            when {
                                state.query.isNotBlank() -> "No matches"
                                state.filter == ProjectFilter.Exported -> "Nothing exported yet"
                                else -> "No drafts"
                            },
                            when {
                                state.query.isNotBlank() -> "Try a different word."
                                state.filter == ProjectFilter.Exported -> "Export a reel and it shows up here."
                                else -> "All your reels are exported."
                            },
                        )
                    }
                    itemsIndexed(state.visible, key = { _, p -> p.id }) { i, p ->
                        ProjectCard(
                            project = p,
                            thumb = vm.thumb(p.id),
                            onClick = { vm.retryIfFailed(p); onOpenProject(p) },
                            onRename = { renaming = p },
                            onDuplicate = { vm.duplicate(p.id) },
                            onDelete = { delete(p) },
                            modifier = Modifier.animateItem().staggeredAppear(i, p.id),
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = NavBarClearance)) { RCSnackbar(it) }
    }

    renaming?.let { p ->
        TextInputDialog("Rename project", p.name, onDismiss = { renaming = null }, onConfirm = { vm.rename(p.id, it); renaming = null })
    }
}

/** Before the first reel: what one looks like, and the button that starts it. */
@Composable
private fun FirstReel(renderer: CaptionRenderer) {
    val pick = LocalPickVideo.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarClearance), horizontalAlignment = Alignment.CenterHorizontally) {
        VSpacer(44.dp)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            listOf("one_word" to -1, "hormozi" to 1).forEach { (id, at) ->
                val look = Templates.byId(id) ?: Templates.all[(at + 1) / 2]
                val shape = SmoothCorners(24.dp)
                Box(
                    Modifier.graphicsLayer { translationX = 62.dp.toPx() * at; translationY = 10.dp.toPx() * at; rotationZ = 7f * at }
                        .shadow(16.dp, shape).width(150.dp),
                ) { TemplatePreview(look, renderer, height = 230.dp, shape = shape, person = if (at < 0) R.drawable.man_f else R.drawable.man_b) }
            }
        }
        VSpacer(48.dp)
        Text("Your reels go here", style = RCType.OnboardTitle.copy(fontSize = 26.sp, lineHeight = 30.sp), textAlign = TextAlign.Center)
        VSpacer(8.dp)
        Text("Pick a video of yourself talking. Edio cuts it, captions it and keeps it here.", style = RCType.OnboardBody.copy(fontSize = 15.5.sp, lineHeight = 22.sp), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
        VSpacer(24.dp)
        PrimaryButton("Choose video", { pick(null) }, Modifier.width(220.dp), icon = Lucide.Plus)
    }
}

/** The typed words live here: sending them round through a search that takes a moment would drop letters. */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String) {
    val focus = remember { FocusRequester() }
    var text by remember { mutableStateOf(value) }
    Row(
        Modifier
            .padding(horizontal = Side)
            .padding(top = 14.dp)
            .fillMaxWidth()
            .clip(RCShapes.SmallCard)
            .background(RC.Surface)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LIcon(Lucide.Search, null, tint = RC.TextTertiary, size = 18.dp)
        Box(Modifier.padding(start = 10.dp).weight(1f)) {
            if (text.isEmpty()) Text(placeholder, style = RCType.BodyRow, color = RC.TextTertiary)
            BasicTextField(text, { text = it; onChange(it) }, singleLine = true, textStyle = RCType.BodyRow, cursorBrush = SolidColor(RC.Accent), modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
