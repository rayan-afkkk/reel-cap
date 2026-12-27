package com.reelcap.app.ui.editor

import com.reelcap.app.ui.components.fadingEdges
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcap.app.caption.BRollIdea
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format

/**
 * Pops up when a video is opened: lists the moments that suit B-roll, with the line being said and
 * an idea of what to show. The user adds a photo or clip to each and it is placed right there, muted.
 */
@Composable
fun BRollIdeasSheet(vm: EditorViewModel, thumbs: Map<String, ImageBitmap>) {
    val ideas by vm.brollIdeas.collectAsStateWithLifecycle()
    val filled by vm.filledIdeas.collectAsStateWithLifecycle()
    val filling by vm.fillingIdea.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<BRollIdea?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val idea = pending
        if (uri != null && idea != null) vm.fillBRollIdea(idea, uri)
        pending = null
    }

    RCBottomSheet(onDismiss = vm::closeBRollIdeas) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(SmoothCorners(13.dp)).background(RC.AccentTint), contentAlignment = Alignment.Center) {
                    LIcon(Lucide.Film, null, tint = RC.Accent, size = 21.dp, strokeWidth = 2.2f)
                }
                Box(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("This video is great for B-roll", style = RCType.CardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold))
                    Text("${ideas.size} moments would look better with a visual", style = RCType.Meta)
                }
            }
            VSpacer(10.dp)
            Text(
                "Add a photo or clip for each one. It drops in right on that line, muted, so your voice keeps playing.",
                style = RCType.Body.copy(fontSize = 13.sp),
            )
            VSpacer(14.dp)
        }
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f, fill = false).fadingEdges(scroll).verticalScroll(scroll).padding(horizontal = 16.dp)) {
            ideas.forEach { idea ->
                IdeaCard(
                    idea = idea,
                    thumb = filled[idea.id]?.let { thumbs[it] },
                    done = idea.id in filled,
                    busy = filling == idea.id,
                    onPreview = { vm.seekEdited(idea.editedMs) },
                    onPick = {
                        pending = idea
                        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                    },
                )
            }
        }
        VSpacer(12.dp)
        val count = filled.size
        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp)
                .pressScale(onClick = vm::closeBRollIdeas).clip(RCShapes.Pill)
                .background(if (count > 0) RC.Accent else RC.TextPrimary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (count > 0) "Done · $count added" else "Not now",
                style = RCType.Button.copy(fontWeight = FontWeight.Bold), color = if (count > 0) Color.White else RC.OnInk,
            )
        }
        VSpacer(12.dp)
    }
}

@Composable
private fun IdeaCard(idea: BRollIdea, thumb: ImageBitmap?, done: Boolean, busy: Boolean, onPreview: () -> Unit, onPick: () -> Unit) {
    val shape = SmoothCorners(18.dp)
    Row(
        Modifier.padding(bottom = 10.dp).fillMaxWidth()
            .pressScale(scaleTo = 0.99f, onClick = onPreview).clip(shape).background(if (done) RC.AccentTint else RC.Surface).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    Format.clock(idea.editedMs),
                    style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = RC.OnInk,
                    modifier = Modifier.clip(RCShapes.Pill).background(RC.TextPrimary).padding(horizontal = 8.dp, vertical = 3.dp),
                )
                LIcon(Lucide.Sparkles, null, tint = RC.Accent, size = 13.dp)
                Text(idea.idea, style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = RC.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            VSpacer(6.dp)
            Text(
                "“${idea.quote}”",
                style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.width(12.dp))
        Box(
            Modifier.size(width = 58.dp, height = 72.dp)
                .pressScale(enabled = !busy, scaleTo = 0.94f, onClick = onPick).clip(SmoothCorners(12.dp))
                .background(if (thumb != null) Color.Black else RC.Card),
            contentAlignment = Alignment.Center,
        ) {
            when {
                busy -> CircularProgressIndicator(Modifier.size(20.dp), color = RC.Accent, strokeWidth = 2.dp)
                thumb != null -> {
                    Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).clip(CircleShape).background(RC.Accent),
                        contentAlignment = Alignment.Center,
                    ) { LIcon(Lucide.Check, null, tint = Color.White, size = 11.dp, strokeWidth = 3f) }
                }
                done -> LIcon(Lucide.Check, null, tint = RC.Accent, size = 20.dp)
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LIcon(Lucide.Plus, "Add B-roll", tint = RC.TextPrimary, size = 20.dp, strokeWidth = 2.4f)
                    Text("Add", style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = RC.TextPrimary)
                }
            }
        }
    }
}
