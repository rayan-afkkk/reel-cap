package com.reelcap.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.data.Project
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Status
import com.reelcap.app.ui.components.DashedActionCard
import com.reelcap.app.ui.components.EmptyState
import com.reelcap.app.ui.components.NavBarClearance
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCChip
import com.reelcap.app.ui.components.ReelCard
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.Wordmark
import com.reelcap.app.ui.components.metaLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.projects.ProjectFilter
import com.reelcap.app.ui.projects.ProjectsViewModel
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType

@Composable
fun HomeScreen(onOpenProject: (Project) -> Unit, onOpenTemplates: () -> Unit, onOpenProjects: () -> Unit) {
    val vm: ProjectsViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val pick = LocalPickVideo.current
    var showActivity by remember { mutableStateOf(false) }
    val busy = state.all.filter { it.stage == Stage.IMPORTING || it.stage == Stage.PROCESSING }
    val subtitle = when {
        state.loading -> " "
        busy.isNotEmpty() -> "${busy.first().name} is almost ready. Tap + to start another."
        state.all.isEmpty() -> "Tap + and pick a talking video. Captions, cuts and graphics are done for you."
        else -> "${state.all.size} reel${if (state.all.size == 1) "" else "s"}, ${state.all.count { it.status == Status.EXPORTED }} exported."
    }
    fun count(f: ProjectFilter) = when (f) {
        ProjectFilter.All -> state.all.size
        ProjectFilter.Drafts -> state.all.count { it.status != Status.EXPORTED }
        ProjectFilter.Exported -> state.all.count { it.status == Status.EXPORTED }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = NavBarClearance),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(2) }, key = "head") {
            Column {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Wordmark(Modifier.weight(1f), size = 26.sp)
                    Box(
                        Modifier.size(44.dp).pressScale(scaleTo = 0.9f) { showActivity = true }.clip(CircleShape).background(RC.Surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        LIcon(Lucide.Bell, "Activity", size = 20.dp)
                        if (busy.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(11.dp).size(8.dp).clip(CircleShape).background(RC.Accent))
                    }
                }
                FreePlanCard(Modifier.padding(top = 6.dp))
                com.reelcap.app.ui.update.AnnouncementCard(Modifier.padding(top = 10.dp))
                com.reelcap.app.ui.update.LiveBanners(Modifier.padding(top = 10.dp))
                VSpacer(10.dp)
                Text(com.reelcap.app.ui.update.liveText("home.title", "Your reels"), style = RCType.ScreenTitle.copy(fontSize = 34.sp), modifier = Modifier.padding(horizontal = 4.dp))
                VSpacer(6.dp)
                Text(subtitle, style = RCType.Body, modifier = Modifier.padding(horizontal = 4.dp))
                VSpacer(16.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                    ProjectFilter.entries.forEach { f ->
                        RCChip("${f.label}  ${count(f)}", state.filter == f, { vm.setFilter(f) })
                    }
                }
            }
        }
        when {
            state.loading -> items(4) { Shimmer(Modifier.fillMaxWidth().aspectRatio(0.64f), SmoothCorners(18.dp)) }
            state.all.isEmpty() -> {
                item(span = { GridItemSpan(2) }, key = "dash1") {
                    DashedActionCard("Caption your first reel", "Pick a talking video from your gallery", onClick = { pick(null) }, modifier = Modifier.padding(top = 6.dp))
                }
                item(span = { GridItemSpan(2) }, key = "dash2") {
                    DashedActionCard("Try a caption template", "Bold Pop, Karaoke, Glow and more", onClick = onOpenTemplates)
                }
            }
            state.visible.isEmpty() -> item(span = { GridItemSpan(2) }, key = "emptyFilter") {
                EmptyState(Lucide.Folder, "Nothing here yet", if (state.filter == ProjectFilter.Exported) "Export a reel and it shows up here." else "All your reels are exported.")
            }
            else -> {
                val latest = state.visible.take(12)
                itemsIndexed(latest, key = { _, p -> p.id }) { i, p ->
                    ReelCard(p, vm.thumb(p.id), onClick = { onOpenProject(p) }, modifier = Modifier.staggeredAppear(i, p.id))
                }
                if (state.visible.size > latest.size) item(span = { GridItemSpan(2) }, key = "all") {
                    Text("See all ${state.visible.size} projects", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = onOpenProjects).padding(vertical = 10.dp, horizontal = 4.dp))
                }
            }
        }
    }

    if (showActivity) {
        RCBottomSheet(onDismiss = { showActivity = false }) {
            Text("Activity", style = RCType.SubTitle, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            val active = state.all.filter { it.stage != Stage.READY }
            if (active.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                    Text("You're all caught up.", style = RCType.Body)
                }
            } else Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) { active.forEach { p ->
                com.reelcap.app.ui.components.ListRow(
                    icon = if (p.stage == Stage.FAILED) Lucide.TriangleAlert else Lucide.Sparkles,
                    title = p.name,
                    subtitle = if (p.stage == Stage.FAILED) p.errorMessage ?: "Processing failed" else p.metaLine(),
                    onClick = { showActivity = false; onOpenProject(p) },
                )
            } }
            VSpacer(12.dp)
        }
    }
}

/** Free plan only: how many new videos are left this week, and the way to Pro. */
@Composable
private fun FreePlanCard(modifier: Modifier = Modifier) {
    val left = com.reelcap.app.ui.navigation.LocalFreeLeft.current ?: return
    val open = com.reelcap.app.ui.navigation.LocalOpenPaywall.current
    val perWeek = com.reelcap.app.update.Live.current.free.perWeek
    Row(
        modifier.fillMaxWidth().pressScale(scaleTo = 0.98f, onClick = open).clip(SmoothCorners(16.dp)).background(RC.Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (left == 0) "No free videos left this week" else "$left of $perWeek free videos left this week",
                style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                color = RC.TextPrimary,
            )
            Text("Go Pro for unlimited videos", style = RCType.Meta.copy(fontSize = 12.sp), color = RC.TextSecondary)
        }
        Text(
            "Go Pro",
            style = RCType.Button.copy(fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
            color = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(RC.Accent).padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
