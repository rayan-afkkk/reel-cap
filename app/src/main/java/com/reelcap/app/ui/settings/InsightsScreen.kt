package com.reelcap.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.analytics.Analytics
import com.reelcap.app.analytics.UsageData
import com.reelcap.app.ui.components.SubHeader
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import kotlinx.coroutines.delay

private val CardShape = RoundedCornerShape(20.dp)
private val Lag = Color(0xFFFF8A1F)

/**
 * Usage insights: where time goes in the app, which tools get used, which screens stutter, how long the
 * heavy jobs take, and crashes. All of it is counted on the phone (see [Analytics]).
 */
@Composable
fun InsightsScreen(onBack: () -> Unit) {
    var data by remember { mutableStateOf(Analytics.snapshot()) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(tick) { delay(2000); data = Analytics.snapshot(); tick++ }

    Column(Modifier.fillMaxSize().background(RC.Bg).statusBarsPadding()) {
        SubHeader("Usage insights", onBack)
        Column(Modifier.fillMaxSize().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            Text("Counted on this phone. Anonymous usage sharing can be turned off in Settings.", style = RCType.Meta, color = RC.TextTertiary)
            VSpacer(14.dp)
            Overview(data)

            Section("Where the time goes", Lucide.Clock) {
                val screens = data.screenMs.entries.sortedByDescending { it.value }.take(10)
                if (screens.isEmpty()) Empty("Nothing yet. Use the app for a bit.")
                val max = screens.maxOfOrNull { it.value }?.coerceAtLeast(1) ?: 1
                screens.forEach { (screen, ms) ->
                    BarRow(screen, duration(ms), ms / max.toFloat(), RC.Accent, "${data.screenVisits[screen] ?: 0} visits")
                }
            }

            Section("Most used", Lucide.Zap) {
                val events = data.events.entries.sortedByDescending { it.value }.take(12)
                if (events.isEmpty()) Empty("No tools used yet.")
                val max = events.maxOfOrNull { it.value }?.coerceAtLeast(1) ?: 1
                events.forEach { (key, n) -> BarRow(eventLabel(key), "$n×", n / max.toFloat(), Color(0xFF2F6BFF)) }
            }

            Section("Smoothness", Lucide.Activity) {
                val frames = data.frames.entries.filter { it.value.frames >= 30 }.sortedByDescending { it.value.jankShare }
                if (frames.isEmpty()) Empty("Not enough frames measured yet.")
                frames.take(10).forEach { (screen, f) ->
                    val pct = f.jankShare * 100
                    val color = when {
                        pct >= 10f -> RC.Danger
                        pct >= 4f -> Lag
                        else -> RC.Success
                    }
                    BarRow(
                        screen, "${"%.1f".format(pct)}% laggy", (pct / 20f).coerceIn(0.02f, 1f), color,
                        "${f.frames} frames · slowest ${f.slowestMs.toInt()} ms",
                    )
                }
                if (frames.isNotEmpty()) Text("A frame is laggy when it takes longer than the screen's refresh time by half or more.", style = RCType.Meta, color = RC.TextTertiary, modifier = Modifier.padding(top = 6.dp))
            }

            Section("How long things take", Lucide.Timer) {
                val timings = data.timings.entries.sortedByDescending { it.value.averageMs }
                if (timings.isEmpty()) Empty("No captioning or exports yet.")
                timings.forEach { (name, t) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name, style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold))
                            Text("${t.count} ${if (t.count == 1) "time" else "times"} · longest ${duration(t.maxMs)}", style = RCType.Meta)
                        }
                        Text(duration(t.averageMs), style = RCType.BodyRow.copy(fontWeight = FontWeight.ExtraBold))
                    }
                }
            }

            Section("Crashes", Lucide.TriangleAlert) {
                if (data.crashes.isEmpty()) Empty("No crashes. 🎉")
                data.crashes.takeLast(8).reversed().forEach { c ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(c.screen + " · " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(c.atMs)), style = RCType.Meta)
                        Text(c.error, style = RCType.BodyRow, color = RC.Danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            VSpacer(18.dp)
            Box(
                Modifier.fillMaxWidth().clip(CardShape).background(RC.Surface).pressScale(scaleTo = 0.98f) { Analytics.reset(); data = Analytics.snapshot() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Clear insights", style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold), color = RC.Danger) }
            VSpacer(28.dp)
        }
    }
}

@Composable
private fun Overview(d: UsageData) {
    val days = ((System.currentTimeMillis() - d.firstSeenMs) / 86_400_000L + 1).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile(duration(d.totalForegroundMs), "in the app", Modifier.weight(1f))
        Tile("${d.sessions}", if (d.sessions == 1) "session" else "sessions", Modifier.weight(1f))
        Tile("${d.activeDays.size}/$days", "days active", Modifier.weight(1f))
    }
    VSpacer(8.dp)
    val exports = d.events.entries.filter { it.key.startsWith("export_done") }.sumOf { it.value }
    val made = d.events["project_created"] ?: 0
    val avgSession = if (d.sessions == 0) 0L else d.totalForegroundMs / d.sessions
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("$made", "videos made", Modifier.weight(1f))
        Tile("$exports", "exported", Modifier.weight(1f))
        Tile(duration(avgSession), "per session", Modifier.weight(1f))
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier) {
    Column(
        modifier.clip(CardShape).background(RC.Card).border(1.dp, RC.Border, CardShape).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = RCType.SubTitle.copy(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp), maxLines = 1)
        Text(label, style = RCType.Meta)
    }
}

@Composable
private fun Section(title: String, icon: LucideIcon, content: @Composable ColumnScope.() -> Unit) {
    VSpacer(18.dp)
    Column(Modifier.fillMaxWidth().clip(CardShape).background(RC.Card).border(1.dp, RC.Border, CardShape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(RC.Surface), contentAlignment = Alignment.Center) {
                LIcon(icon, null, size = 16.dp, tint = RC.TextPrimary)
            }
            Text(title, style = RCType.CardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold), modifier = Modifier.padding(start = 10.dp))
        }
        VSpacer(10.dp)
        content()
    }
}

@Composable
private fun BarRow(label: String, value: String, fraction: Float, color: Color, sub: String? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
        }
        VSpacer(5.dp)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(RC.Surface)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
        }
        if (sub != null) Text(sub, style = RCType.Meta.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, style = RCType.Meta, modifier = Modifier.padding(vertical = 4.dp))
}

private fun duration(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${s % 60}s"
        else -> "${s / 3600}h ${(s % 3600) / 60}m"
    }
}

/** "tool_open:Captions" -> "Opened Captions". */
private fun eventLabel(key: String): String {
    val name = key.substringBefore(':')
    val detail = key.substringAfter(':', "").lowercase().replaceFirstChar { it.uppercase() }.replace('_', ' ')
    return when (name) {
        "tool_open" -> "Opened $detail"
        "brief_remove" -> "Brief: removed $detail"
        "brief_add_back" -> "Brief: added back $detail"
        "simple_editor" -> "Simple editor $detail"
        "export_done" -> "Exported ($detail)"
        "export_failed" -> "Export failed"
        "project_created" -> "Made a video"
        "music_blocked" -> "Video with music refused"
        "follow" -> "Camera follow $detail"
        "smart_edit" -> "Smart edit $detail"
        else -> (name.replace('_', ' ') + if (detail.isNotEmpty()) " $detail" else "").replaceFirstChar { it.uppercase() }
    }
}
