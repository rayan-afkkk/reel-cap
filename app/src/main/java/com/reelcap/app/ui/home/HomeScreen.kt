package com.reelcap.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.data.CaptionTemplate
import com.reelcap.app.data.Project
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Templates
import com.reelcap.app.ui.components.NavBarClearance
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.ReelCard
import com.reelcap.app.ui.components.ReelWideCard
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.Wordmark
import com.reelcap.app.ui.components.metaLine
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.staggeredAppear
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.navigation.LocalFreeLeft
import com.reelcap.app.ui.navigation.LocalOpenPaywall
import com.reelcap.app.ui.navigation.LocalPickVideo
import com.reelcap.app.ui.navigation.PICK_REMOVE_MUSIC
import com.reelcap.app.ui.projects.ProjectsViewModel
import com.reelcap.app.ui.templates.TemplatePreview
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.update.Live

private val Side = 16.dp
private val Ink = Color(0xFF17130F)

/** The first styles offered on Home; more live in Templates. */
private const val STYLES = 6

@Composable
fun HomeScreen(onOpenProject: (Project) -> Unit, onOpenTemplates: () -> Unit, onOpenProjects: () -> Unit) {
    val vm: ProjectsViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Styles can arrive over the air: re-read them when they do.
    val live by Live.config.collectAsStateWithLifecycle()
    val pick = LocalPickVideo.current
    var showActivity by remember { mutableStateOf(false) }
    val busy = state.all.filter { it.stage == Stage.IMPORTING || it.stage == Stage.PROCESSING }
    val look = remember(settings.defaultTemplateId, live) { Templates.byId(settings.defaultTemplateId) ?: Templates.all.first() }

    // Full rows only, so there is never half an empty one.
    val shown = minOf(state.all.size / 2 * 2, SHOWN).coerceAtLeast(1)

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Side, end = Side, top = 6.dp, bottom = NavBarClearance),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(2) }, key = "head") {
            Column {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Wordmark(Modifier.weight(1f), size = 28.sp)
                    Box(
                        Modifier.size(44.dp).pressScale(scaleTo = 0.9f) { showActivity = true }.clip(CircleShape).background(RC.Surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        LIcon(Lucide.Bell, "Activity", size = 20.dp)
                        if (busy.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(11.dp).size(8.dp).clip(CircleShape).background(RC.Accent))
                    }
                }
                VSpacer(8.dp)
                NewReelCard(look, vm.renderer) { pick(null) }
                VSpacer(10.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (live.flags.musicRemoval) QuickTile(Lucide.AudioLines, "Remove music", "Keep your voice", Modifier.weight(1f)) { pick(PICK_REMOVE_MUSIC) }
                    QuickTile(Lucide.LayoutTemplate, "Caption styles", "${Templates.all.size} to pick from", Modifier.weight(1f), onOpenTemplates)
                }
                com.reelcap.app.ui.update.AnnouncementCard(Modifier.padding(top = 10.dp))
                com.reelcap.app.ui.update.LiveBanners(Modifier.padding(top = 10.dp))
            }
        }
        if (state.loading || state.all.isNotEmpty()) {
            item(span = { GridItemSpan(2) }, key = "reels") {
                SectionHeader(
                    com.reelcap.app.ui.update.liveText("home.title", "Your reels"),
                    if (state.all.isEmpty()) null else if (state.all.size > shown) "See all ${state.all.size}" else "See all", onOpenProjects,
                )
            }
            if (state.loading) items(2) { Shimmer(Modifier.fillMaxWidth().aspectRatio(0.72f), SmoothCorners(20.dp)) }
            else if (state.all.size == 1) state.all.first().let { p ->
                item(span = { GridItemSpan(2) }, key = p.id) { ReelWideCard(p, vm.thumb(p.id), onClick = { onOpenProject(p) }) }
            } else itemsIndexed(state.all.take(shown), key = { _, p -> p.id }) { i, p ->
                ReelCard(p, vm.thumb(p.id), onClick = { onOpenProject(p) }, modifier = Modifier.staggeredAppear(i, p.id))
            }
        }
        if (!state.loading) item(span = { GridItemSpan(2) }, key = "styles") {
            Column {
                SectionHeader(if (state.all.isEmpty()) "Start with a style" else "Try another style", "See all", onOpenTemplates)
                VSpacer(14.dp)
                // Runs to the edges of the screen, past the page's own margin.
                LazyRow(
                    Modifier.bleed(Side),
                    contentPadding = PaddingValues(horizontal = Side),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(Templates.all.filter { it.id != look.id }.take(STYLES), key = { it.id }) { t ->
                        Column(Modifier.width(128.dp).pressScale(scaleTo = 0.97f) { pick(t.id) }) {
                            TemplatePreview(t, vm.renderer, height = 180.dp, shape = SmoothCorners(20.dp))
                            VSpacer(9.dp)
                            Text(t.name, style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
                        }
                    }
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

/** Reels shown on Home; the rest are in Projects. */
private const val SHOWN = 6

/** Lets a row inside the padded page reach both edges of the screen. */
private fun Modifier.bleed(side: Dp): Modifier = layout { m, c ->
    val extra = side.roundToPx() * 2
    val p = m.measure(c.copy(minWidth = c.maxWidth + extra, maxWidth = c.maxWidth + extra))
    layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
}

@Composable
private fun SectionHeader(title: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Row(Modifier.pressScale(onClick = onAction).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(action, style = RCType.Body.copy(fontWeight = FontWeight.Medium), color = RC.TextSecondary)
            LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 16.dp, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

/**
 * The way in: pick a video. The person's own caption style plays on it, and on the free plan it
 * also says how many videos are left this week.
 */
@Composable
private fun NewReelCard(look: CaptionTemplate, renderer: CaptionRenderer, onNew: () -> Unit) {
    val left = LocalFreeLeft.current
    val plans = LocalOpenPaywall.current
    val perWeek = Live.current.free.perWeek
    Column(Modifier.fillMaxWidth().clip(SmoothCorners(28.dp)).background(if (RC.dark) Color(0xFF1C1815) else Ink)) {
        Box(Modifier.fillMaxWidth().height(208.dp).clipToBounds().pressScale(scaleTo = 0.985f, onClick = onNew)) {
            // Taller than its room, so it runs off the lower edge like a phone standing behind it.
            Box(Modifier.align(Alignment.TopEnd).padding(end = 18.dp).offset(y = 26.dp).requiredHeight(218.dp).width(122.dp).graphicsLayer { rotationZ = 4f }) {
                TemplatePreview(look, renderer, height = 218.dp, shape = SmoothCorners(22.dp))
            }
            Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp, end = 150.dp)) {
                Text("New reel", style = RCType.ScreenTitle.copy(fontSize = 30.sp, lineHeight = 34.sp), color = Color.White)
                VSpacer(6.dp)
                Text("Pick a talking video. Captions, cuts and pop-ups are done for you.", style = RCType.Body, color = Color.White.copy(alpha = 0.72f))
                VSpacer(16.dp)
                Row(
                    Modifier.clip(RCShapes.Pill).background(RC.Accent).padding(start = 14.dp, end = 18.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.Plus, null, tint = Color.White, size = 18.dp, strokeWidth = 2.6f)
                    Text("Choose video", style = RCType.Button.copy(fontSize = 15.sp), color = Color.White, maxLines = 1, modifier = Modifier.padding(start = 7.dp))
                }
            }
        }
        if (left != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
            Row(Modifier.fillMaxWidth().clickable(onClick = plans).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (left == 0) "No free videos left this week" else "$left of $perWeek free videos left this week",
                    style = RCType.Body.copy(fontWeight = FontWeight.Medium), color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("Go Pro", style = RCType.Button.copy(fontSize = 14.sp), color = Color.White)
                LIcon(Lucide.ChevronRight, null, tint = Color.White.copy(alpha = 0.6f), size = 16.dp, modifier = Modifier.padding(start = 2.dp))
            }
        }
    }
}

@Composable
private fun QuickTile(icon: LucideIcon, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.pressScale(scaleTo = 0.97f, onClick = onClick).clip(SmoothCorners(22.dp)).background(RC.Surface).padding(16.dp)) {
        LIcon(icon, null, size = 22.dp, strokeWidth = 1.9f)
        VSpacer(14.dp)
        Text(title, style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        VSpacer(1.dp)
        Text(sub, style = RCType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
