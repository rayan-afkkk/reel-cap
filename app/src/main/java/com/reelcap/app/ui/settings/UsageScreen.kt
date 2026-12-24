package com.reelcap.app.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.reelcap.app.data.EntitlementRepository
import com.reelcap.app.data.FreeQuota
import com.reelcap.app.data.ProjectRepository
import com.reelcap.app.smart.AiQuota
import com.reelcap.app.ui.components.SubHeader
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.Thumbnail
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.navigation.LocalOpenPaywall
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.update.Live
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class UsageState(
    val pro: Boolean = false,
    val ai: Boolean = false,
    val scenes: Int = 0,
    val requests: Int = 0,
    val videos: Int = 0,
    /** New videos made this week on the free plan, and when the next one opens up if they are all used. */
    val free: Int = 0,
    val nextFree: String? = null,
    val rows: List<Row> = emptyList(),
) {
    data class Row(val id: String, val name: String, val requests: Int, val scenes: Int, val there: Boolean)
}

@HiltViewModel
class UsageViewModel @Inject constructor(
    entitlements: EntitlementRepository,
    private val projects: ProjectRepository,
    private val quota: AiQuota,
    private val free: FreeQuota,
    private val engine: com.reelcap.app.smart.GeminiEngine,
) : ViewModel() {
    init { viewModelScope.launch { engine.refreshUsage() } }

    val state: StateFlow<UsageState> = combine(entitlements.isPro, entitlements.hasAi, quota.usage, free.uses, projects.projects) { pro, ai, all, uses, list ->
        val u = quota.thisMonth(all)
        val known = list.orEmpty().associateBy { it.id }
        UsageState(
            pro = pro, ai = ai, scenes = u.scenesUsed(), requests = u.requestsUsed(), videos = u.videosUsed(),
            free = (free.perWeek - free.left(uses)).coerceAtLeast(0),
            nextFree = free.nextAt(uses)?.let { DateTimeFormatter.ofPattern("EEEE, h:mm a", Locale.US).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) },
            rows = (u.videos.keys + u.drawn.keys).map { id ->
                UsageState.Row(id, known[id]?.name ?: "Deleted video", u.videos[id] ?: 0, u.drawn[id] ?: 0, id in known)
            }.sortedWith(compareByDescending<UsageState.Row> { it.requests + it.scenes }.thenBy { it.name }),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UsageState(pro = entitlements.isPro.value, ai = entitlements.hasAi.value))

    fun thumb(id: String): File = projects.thumbFile(id)
}

/** What this person has used of their plan: AI scenes, AI requests and videos, this month and by video. */
@Composable
fun UsageScreen(onBack: () -> Unit) {
    val vm: UsageViewModel = hiltViewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val live by Live.config.collectAsStateWithLifecycle()
    val openPaywall = LocalOpenPaywall.current
    val ai = live.ai
    val resets = remember { DateTimeFormatter.ofPattern("MMMM d", Locale.US).format(LocalDate.now().plusMonths(1).withDayOfMonth(1)) }

    Column(Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding()) {
        SubHeader("Usage", onBack)
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = Side, end = Side, bottom = 32.dp),
        ) {
            if (ai.on) item(key = "ai") {
                Heading("AI this month", if (s.ai) "Resets $resets" else null)
                if (s.ai) Group {
                    Meter(Lucide.Sparkles, "AI scenes", s.scenes, ai.scenes, "Use them on any video, as many as you like")
                    Divider()
                    Meter(Lucide.MessageSquare, "AI requests", s.requests, ai.videos * ai.prompts, "Up to ${ai.prompts} on each video")
                    Divider()
                    Meter(Lucide.Film, "Videos edited with AI", s.videos, ai.videos, null)
                } else Group {
                    Column(Modifier.padding(18.dp)) {
                        Text("Not on your plan yet", style = RCType.CardTitle)
                        VSpacer(4.dp)
                        Text("Pro + AI gives you ${ai.scenes} AI scenes and ${ai.videos} AI-edited videos every month.", style = RCType.Body)
                        VSpacer(14.dp)
                        Text(
                            "See plans", style = RCType.Button.copy(fontSize = 15.sp), color = Color.White,
                            modifier = Modifier.pressScale(onClick = openPaywall).clip(RCShapes.Pill).background(RC.Accent).padding(horizontal = 18.dp, vertical = 11.dp),
                        )
                    }
                }
            }

            item(key = "videos") {
                Heading("New videos", if (s.pro) null else "Every 7 days")
                Group {
                    if (s.pro) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        LIcon(Lucide.Clapperboard, null, size = 21.dp, strokeWidth = 1.9f)
                        Text("New videos", style = RCType.BodyRow, modifier = Modifier.weight(1f).padding(start = 15.dp))
                        Text("Unlimited", style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
                    } else Meter(
                        Lucide.Clapperboard, "Free videos", s.free, live.free.perWeek,
                        s.nextFree?.let { "Next one opens $it" } ?: "Pro has no limit",
                    )
                }
            }

            if (s.ai && s.rows.isNotEmpty()) item(key = "rows") {
                Heading("By video", "On this phone")
                Group {
                    s.rows.forEachIndexed { i, r ->
                        if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 74.dp, end = 16.dp).height(1.dp).background(RC.Border))
                        VideoRow(r, if (r.there) vm.thumb(r.id) else null)
                    }
                }
            }

            item(key = "foot") {
                Text(
                    "Captions, cuts, pop-ups, built-in scenes and exports never count. If an AI request or scene fails, you get it back." +
                        if (s.ai) " AI use is shared by every phone on your subscription." else "",
                    style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 18.dp),
                )
            }
        }
    }
}

@Composable
private fun Heading(text: String, right: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, style = RCType.SubTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
        if (right != null) Text(right, style = RCType.Meta, color = RC.TextTertiary)
    }
}

/** One allowance: how much is used, as a bar, and what is left. */
@Composable
private fun Meter(icon: LucideIcon, title: String, used: Int, total: Int, note: String?) {
    val left = (total - used).coerceAtLeast(0)
    val share = if (total <= 0) 1f else (used.toFloat() / total).coerceIn(0f, 1f)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val fill by animateFloatAsState(if (shown) share else 0f, tween(700), label = "meter")
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
        LIcon(icon, null, size = 21.dp, strokeWidth = 1.9f)
        Column(Modifier.weight(1f).padding(start = 15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = RCType.BodyRow, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$used of $total", style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
            }
            VSpacer(10.dp)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RCShapes.Pill).background(if (RC.dark) RC.SegmentThumb else RC.Border).clearAndSetSemantics { }) {
                if (fill > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(fill.coerceAtLeast(0.025f)).clip(RCShapes.Pill).background(if (share >= 0.9f) RC.Accent else RC.TextPrimary))
            }
            VSpacer(8.dp)
            Text(if (left == 0) listOfNotNull("None left", note).joinToString(". ") else listOfNotNull("$left left", note).joinToString(". "), style = RCType.Meta)
        }
    }
}

@Composable
private fun VideoRow(r: UsageState.Row, thumb: File?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumbnail(thumb, Modifier.size(width = 42.dp, height = 54.dp), SmoothCorners(10.dp))
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(r.name, style = RCType.BodyRow, color = if (r.there) RC.TextPrimary else RC.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            VSpacer(2.dp)
            Text(
                listOfNotNull(
                    "${r.requests} request${if (r.requests == 1) "" else "s"}",
                    if (r.scenes > 0) "${r.scenes} AI scene${if (r.scenes == 1) "" else "s"}" else null,
                ).joinToString(" · "),
                style = RCType.Meta,
            )
        }
    }
}
