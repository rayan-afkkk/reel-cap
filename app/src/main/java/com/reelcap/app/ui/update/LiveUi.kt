package com.reelcap.app.ui.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.update.AppUpdater
import com.reelcap.app.update.Live

/** Words that can be replaced over the air (ota/live.json → ui.text). Falls back to [default]. */
@Composable
fun liveText(key: String, default: String): String {
    val live by Live.config.collectAsStateWithLifecycle()
    return live.ui.text(key) ?: default
}

/**
 * Puts [items] in the live tool order: names listed in [order] first (matched by [name], any case),
 * then the rest in their usual order.
 */
fun <T> orderedByLive(items: List<T>, order: List<String>, name: (T) -> String): List<T> {
    if (order.isEmpty()) return items
    val rank = order.mapIndexed { i, n -> toolKey(n) to i }.reversed().toMap()
    return items.withIndex().sortedWith(compareBy({ rank[toolKey(name(it.value))] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
}

/** "B-roll", "broll" and "BRoll" all name the same tool. */
fun toolKey(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

/** Promo cards on Home, sent over the air. Each is closed for good with its ×. */
@Composable
fun LiveBanners(modifier: Modifier = Modifier) {
    val live by Live.config.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE) }
    var closed by remember { mutableStateOf(prefs.getStringSet("closed_banners", emptySet()).orEmpty()) }
    val banners = live.ui.banners.filter { it.id !in closed && it.activeNow(AppUpdater.versionCode) }.take(3)
    if (banners.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        banners.forEach { b ->
            val open: (() -> Unit)? = b.safeLink?.let { url -> { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } } }
            Row(
                Modifier.fillMaxWidth().clip(RCShapes.BigCard).background(RC.Surface)
                    .then(if (open != null) Modifier.clickable(onClick = open) else Modifier)
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val img = b.safeImage
                if (img != null) {
                    AsyncImage(
                        model = img, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(RC.SurfaceRaised),
                    )
                } else {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(RC.AccentTint), contentAlignment = Alignment.Center) {
                        LIcon(Lucide.Sparkles, null, tint = RC.Accent, size = 19.dp)
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(b.title.take(60), style = RCType.BodyRow.copy(fontWeight = FontWeight.Bold))
                    if (b.message.isNotBlank()) Text(b.message.take(200), style = RCType.Meta, color = RC.TextSecondary)
                    if (open != null) Text(
                        (b.button?.takeIf { it.isNotBlank() } ?: "Learn more").take(24) + "  →",
                        style = RCType.Meta.copy(fontWeight = FontWeight.Bold), color = RC.Accent, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Box(
                    Modifier.size(32.dp).clip(CircleShape).clickable {
                        closed = closed + b.id
                        prefs.edit().putStringSet("closed_banners", closed).apply()
                    },
                    contentAlignment = Alignment.Center,
                ) { LIcon(Lucide.X, "Close", tint = RC.TextSecondary, size = 16.dp) }
            }
        }
    }
}
