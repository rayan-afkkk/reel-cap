package com.reelcap.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.Project
import com.reelcap.app.data.Stage
import com.reelcap.app.ui.components.DashedActionCard
import com.reelcap.app.ui.components.EmptyState
import com.reelcap.app.ui.components.HeaderIconButton
import com.reelcap.app.ui.components.LargeHeader
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.ProjectCard
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.metaLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.projects.ProjectFilter
import com.reelcap.app.ui.projects.ProjectsViewModel
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCDimens
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

@Composable
fun HomeScreen(onOpenProject: (Project) -> Unit, onOpenTemplates: () -> Unit, onOpenProjects: () -> Unit) {
    val vm: ProjectsViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val pick = LocalPickVideo.current
    var showActivity by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LargeHeader("Home") {
            HeaderIconButton(Lucide.Plus, "New project", { pick(null) })
            HeaderIconButton(Lucide.Bell, "Activity", { showActivity = true })
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = RCDimens.ScreenPadding, end = RCDimens.ScreenPadding, top = 18.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(RCDimens.GridGap),
            verticalArrangement = Arrangement.spacedBy(RCDimens.GridGap),
        ) {
            item(span = { GridItemSpan(2) }, key = "seg") {
                PillSegmented(ProjectFilter.entries, state.filter, vm::setFilter, label = { it.label }, modifier = Modifier.padding(bottom = 6.dp))
            }
            when {
                state.loading -> items(4) { Shimmer(Modifier.fillMaxWidth().height(196.dp), RCShapes.BigCard) }
                state.all.isEmpty() -> item(span = { GridItemSpan(2) }, key = "empty") {
                    EmptyState(Lucide.Clapperboard, "No projects yet", "Tap + to caption your first video.")
                }
                state.visible.isEmpty() -> item(span = { GridItemSpan(2) }, key = "emptyFilter") {
                    EmptyState(Lucide.Folder, "Nothing here yet", if (state.filter == ProjectFilter.Exported) "Export a reel and it shows up here." else "All your reels are exported.")
                }
                else -> {
                    val latest = state.visible.take(8)
                    itemsIndexed(latest, key = { _, p -> p.id }) { i, p ->
                        ProjectCard(p, vm.thumb(p.id), featured = i == 0, onClick = { onOpenProject(p) }, modifier = Modifier.staggeredAppear(i, p.id))
                    }
                    if (state.visible.size > latest.size) item(span = { GridItemSpan(2) }, key = "all") {
                        Text("See all ${state.visible.size} projects", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = onOpenProjects).padding(vertical = 10.dp))
                    }
                }
            }
            if (!state.loading && state.all.size < 3) {
                item(span = { GridItemSpan(2) }, key = "dash1") {
                    DashedActionCard("Caption your first reel", "Pick a talking video from your gallery", onClick = { pick(null) }, modifier = Modifier.padding(top = 6.dp))
                }
                item(span = { GridItemSpan(2) }, key = "dash2") {
                    DashedActionCard("Try a viral template", "Bold Pop, Karaoke, Glow and more", onClick = onOpenTemplates)
                }
            }
        }
    }

    if (showActivity) {
        RCBottomSheet(onDismiss = { showActivity = false }) {
            Text("Activity", style = RCType.SubTitle, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            val busy = state.all.filter { it.stage != Stage.READY }
            if (busy.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                    Text("You're all caught up.", style = RCType.Body)
                }
            } else busy.forEach { p ->
                com.reelcap.app.ui.components.ListRow(
                    icon = if (p.stage == Stage.FAILED) Lucide.TriangleAlert else Lucide.Sparkles,
                    title = p.name,
                    subtitle = if (p.stage == Stage.FAILED) p.errorMessage ?: "Processing failed" else p.metaLine(),
                    onClick = { showActivity = false; onOpenProject(p) },
                )
            }
            VSpacer(12.dp)
        }
    }
}

