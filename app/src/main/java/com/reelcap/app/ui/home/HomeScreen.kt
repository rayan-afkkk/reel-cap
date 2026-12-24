package com.reelcap.app.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.R
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.data.CaptionPlace
import com.reelcap.app.data.CaptionTemplate
import com.reelcap.app.data.Project
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Templates
import com.reelcap.app.ui.components.DarkBehindBars
import com.reelcap.app.ui.components.NavBarClearance
import com.reelcap.app.ui.components.ProjectRow
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCSnackbar
import com.reelcap.app.ui.components.Shimmer
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.TextInputDialog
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
import com.reelcap.app.ui.projects.rememberProjectDelete
import com.reelcap.app.ui.templates.TemplatePreview
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.ui.update.liveText
import com.reelcap.app.update.Live
import kotlinx.coroutines.flow.distinctUntilChanged

private val Side = 20.dp
private val Ink = Color(0xFF17130F)

/** The red top: the brand colour, a touch deeper at night so white words stay easy to read. */
private val Ground: Color get() = if (RC.dark) lerp(RC.Accent, Color.Black, 0.08f) else RC.Accent

/** The page's first strip, which slides over the reels: its round corners and the two tools in it. */
private val SheetCorner = 34.dp
private val ToolHeight = 54.dp
private val SheetHead = 20.dp + ToolHeight

/** The first styles offered on Home; more live in Templates. */
private const val STYLES = 6

/** How much of the page's scroll the red top holds back. */
private const val SLOWER = 0.3f

/** Reels shown on Home; the rest are in Projects. */
private const val SHOWN = 5

@Composable
fun HomeScreen(onOpenProject: (Project) -> Unit, onOpenTemplates: () -> Unit, onOpenProjects: () -> Unit, onAtTop: (Boolean) -> Unit = {}) {
    val vm: ProjectsViewModel = hiltViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Styles can arrive over the air: re-read them when they do.
    val live by Live.config.collectAsStateWithLifecycle()
    val pick = LocalPickVideo.current
    var showActivity by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Project?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val delete = rememberProjectDelete(vm, snackbar)
    val busy = state.all.any { it.stage == Stage.IMPORTING || it.stage == Stage.PROCESSING }
    val look = remember(settings.defaultTemplateId, live) { Templates.byId(settings.defaultTemplateId) ?: Templates.all.first() }

    val list = rememberLazyListState()
    val density = LocalDensity.current
    val statusBar = WindowInsets.statusBars.getTop(density)
    // The strip behind the clock stays red until the page has slid all the way up under it.
    val red by remember(density, statusBar) {
        derivedStateOf {
            val hero = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
            if (hero == null) list.firstVisibleItemIndex == 0
            else hero.offset + hero.size - with(density) { (SheetHead - SheetCorner).roundToPx() } > statusBar
        }
    }
    DarkBehindBars(status = red)
    val strip by animateColorAsState(if (red) Ground else RC.Bg, tween(140), label = "strip")
    val tellTop by rememberUpdatedState(onAtTop)
    LaunchedEffect(list) {
        // The top moves at 0.7 of the page's speed: this far down its button is gone.
        val button = with(density) { 345.dp.toPx() }
        snapshotFlow { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < button }.distinctUntilChanged().collect { tellTop(it) }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = NavBarClearance)) {
            item(key = "hero") {
                Hero(
                    list, look, vm.renderer, busy,
                    onActivity = { showActivity = true },
                    onPick = pick,
                    onRemoveMusic = if (live.flags.musicRemoval) ({ pick(PICK_REMOVE_MUSIC) }) else null,
                    onStyles = onOpenTemplates,
                )
            }
            item(key = "news") {
                Column(Modifier.padding(horizontal = Side)) {
                    com.reelcap.app.ui.update.AnnouncementCard(Modifier.padding(top = 12.dp))
                    com.reelcap.app.ui.update.LiveBanners(Modifier.padding(top = 12.dp))
                }
            }
            if (state.loading || state.all.isNotEmpty()) {
                item(key = "reels") {
                    SectionHeader(
                        liveText("home.title", "Your reels"),
                        if (state.all.isEmpty()) null else if (state.all.size > SHOWN) "See all ${state.all.size}" else "See all", onOpenProjects,
                    )
                }
                if (state.loading) items(3) { Shimmer(Modifier.padding(horizontal = Side, vertical = 7.dp).fillMaxWidth().height(72.dp), SmoothCorners(16.dp)) }
                else itemsIndexed(state.all.take(SHOWN), key = { _, p -> p.id }) { i, p ->
                    ProjectRow(
                        project = p,
                        thumb = vm.thumb(p.id),
                        onClick = { vm.retryIfFailed(p); onOpenProject(p) },
                        onRename = { renaming = p },
                        onDuplicate = { vm.duplicate(p.id) },
                        onDelete = { delete(p) },
                        modifier = Modifier.animateItem().staggeredAppear(i, p.id),
                        line = false,
                        side = Side,
                    )
                }
            }
            if (!state.loading) item(key = "styles") {
                Column {
                    SectionHeader(if (state.all.isEmpty()) "Start with a style" else "Try another style", "See all", onOpenTemplates)
                    VSpacer(6.dp)
                    LazyRow(contentPadding = PaddingValues(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(strip))
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = NavBarClearance)) { RCSnackbar(it) }
    }

    renaming?.let { p ->
        TextInputDialog("Rename project", p.name, onDismiss = { renaming = null }, onConfirm = { vm.rename(p.id, it); renaming = null })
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

/** The red top: what the app does, the button that starts it, and three reels tucked behind the page. */
@Composable
private fun Hero(
    list: LazyListState,
    look: CaptionTemplate,
    renderer: CaptionRenderer,
    busy: Boolean,
    onActivity: () -> Unit,
    onPick: (String?) -> Unit,
    onRemoveMusic: (() -> Unit)?,
    onStyles: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().background(Ground).clipToBounds()) {
        // Scrolls a little slower than the page, so the page slides up over it.
        Column(
            Modifier.fillMaxWidth()
                .graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset * SLOWER else 0f }
                .statusBarsPadding().padding(top = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 22.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Wordmark(size = 28.sp, color = Color.White, first = Color.White)
                Box(Modifier.weight(1f))
                Box(
                    Modifier.size(44.dp).pressScale(scaleTo = 0.9f, onClick = onActivity).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LIcon(Lucide.Bell, "Activity", tint = Color.White, size = 20.dp)
                    if (busy) Box(Modifier.align(Alignment.TopEnd).padding(11.dp).size(8.dp).clip(CircleShape).background(Color.White))
                }
            }
            Text(
                liveText("home.hero", "You talk.\nWe edit."),
                style = RCType.ScreenTitle.copy(fontSize = 50.sp, lineHeight = 50.sp, letterSpacing = (-0.052).em), color = Color.White,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
            )
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.pressScale(scaleTo = 0.96f) { onPick(null) }.clip(SmoothCorners(19.dp)).background(Color.White).height(54.dp).padding(start = 19.dp, end = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIcon(Lucide.Plus, null, tint = Ground, size = 21.dp, strokeWidth = 2.6f)
                    Text(liveText("home.button", "Choose video"), style = RCType.Button.copy(fontSize = 17.sp), color = Ink, maxLines = 1, modifier = Modifier.padding(start = 9.dp))
                }
                FreeLeft(Modifier.weight(1f))
            }
            VSpacer(16.dp)
            Fan(look, renderer, onPick)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(SmoothCorners(topStart = SheetCorner, topEnd = SheetCorner)).background(RC.Bg)
                .padding(start = Side, end = Side, top = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onRemoveMusic != null) Tool(Lucide.AudioLines, "Remove music", Modifier.weight(1f), onRemoveMusic)
            Tool(Lucide.LayoutTemplate, "Caption styles", Modifier.weight(1f), onStyles)
        }
    }
}

/** On the free plan: how many videos are left this week, and the way to the plans. */
@Composable
private fun FreeLeft(modifier: Modifier) {
    val left = LocalFreeLeft.current ?: return
    val plans = LocalOpenPaywall.current
    Column(modifier.pressScale(onClick = plans).padding(start = 14.dp, top = 6.dp, bottom = 6.dp)) {
        Text(if (left == 0) "0 left this week" else "$left free this week", style = RCType.Body.copy(fontWeight = FontWeight.Medium, lineHeight = 18.sp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Go Pro", style = RCType.Body.copy(fontWeight = FontWeight.Bold, lineHeight = 18.sp), color = Color.White, maxLines = 1)
            LIcon(Lucide.ChevronRight, null, tint = Color.White, size = 15.dp, modifier = Modifier.padding(start = 1.dp))
        }
    }
}

private class FanCard(val template: CaptionTemplate, val person: Int, val at: Int)

/** Three reels with their captions playing: the person's own style in front, two others fanned out behind it. A tap starts a video in that style. */
@Composable
private fun Fan(look: CaptionTemplate, renderer: CaptionRenderer, onPick: (String?) -> Unit) {
    val cards = remember(look.id, Templates.all) {
        val sides = (listOf("one_word", "box_slide", "hormozi").mapNotNull { Templates.byId(it) } + Templates.all).distinctBy { it.id }.filter { it.id != look.id }
        listOfNotNull(
            sides.getOrNull(0)?.let { FanCard(it, R.drawable.man_f, -1) },
            sides.getOrNull(1)?.let { FanCard(it, R.drawable.man_c, 1) },
            FanCard(look, R.drawable.man_b, 0),
        )
    }
    // They open like a hand of cards the first time Home is seen.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    val open by animateFloatAsState(if (opened) 1f else 0f, spring(dampingRatio = 0.68f, stiffness = 170f), label = "fan")
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val k = (maxWidth / 412.dp).coerceIn(0.8f, 1.25f)
        val shape = SmoothCorners(24.dp)
        Box(Modifier.fillMaxWidth().height(186.dp * k + SheetHead), contentAlignment = Alignment.TopCenter) {
            cards.forEach { c ->
                val height: Dp = 250.dp * k
                Box(
                    Modifier
                        .graphicsLayer {
                            translationX = 113.dp.toPx() * k * c.at * open
                            translationY = if (c.at == 0) 0f else 16.dp.toPx() * k
                            rotationZ = 8f * c.at * open
                        }
                        .semantics { contentDescription = "New video in ${c.template.name}" }
                        .pressScale(scaleTo = 0.98f) { onPick(if (c.at == 0) null else c.template.id) }
                        .shadow(18.dp, shape, ambientColor = Color(0xFF5A0D04), spotColor = Color(0xFF5A0D04))
                        .width(158.dp * k).requiredHeight(height),
                ) {
                    // Words sit in the part that the front card and the page leave in view.
                    val style = c.template.style.copy(
                        place = CaptionPlace(x = 0.5f + 0.14f * c.at, y = if (c.at == 0) 0.6f else 0.56f, scale = if (c.at == 0) 1.35f else 1.1f),
                        wordsPerLine = if (c.at == 0) c.template.style.wordsPerLine.coerceAtMost(2) else 1,
                    )
                    TemplatePreview(c.template, renderer, height = height, style = style, shape = shape, person = c.person)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Side, end = Side - 4.dp, top = 20.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Row(Modifier.pressScale(onClick = onAction).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(action, style = RCType.Body.copy(fontWeight = FontWeight.Medium), color = RC.TextSecondary)
            LIcon(Lucide.ChevronRight, null, tint = RC.TextTertiary, size = 16.dp, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

@Composable
private fun Tool(icon: LucideIcon, title: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(ToolHeight).pressScale(scaleTo = 0.97f, onClick = onClick).clip(SmoothCorners(18.dp)).background(RC.Surface).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        LIcon(icon, null, size = 20.dp)
        Text(title, style = RCType.Button.copy(fontSize = 14.5.sp), color = RC.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 9.dp))
    }
}
