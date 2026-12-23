package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.Project
import com.reelcap.app.ui.theme.SmoothCorners
import com.reelcap.app.data.Stage
import com.reelcap.app.data.Status
import com.reelcap.app.ui.icons.LIcon
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import java.io.File

fun Project.metaLine(): String = when (stage) {
    Stage.IMPORTING, Stage.PROCESSING -> "Processing…"
    Stage.FAILED -> "Needs attention"
    Stage.READY -> "${Format.duration(editedDurationMs)} · Edited ${Format.relative(updatedAt)}"
}

fun Project.description(): String = when {
    stage == Stage.FAILED -> errorMessage ?: "Processing failed. Tap to retry."
    stage != Stage.READY -> "Writing your captions…"
    groups.isNotEmpty() -> groups.take(4).joinToString(" ") { it.text }
    else -> "No captions yet"
}

/** Grid card: thumbnail, title, 2-line description, duration chip + relative time. */
@Composable
fun ProjectCard(project: Project, thumb: File?, featured: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bg = if (featured) RC.Navy else RC.Surface
    Column(
        modifier
            .heightIn(min = 196.dp)
            .pressScale(onClick = onClick)
            .clip(RCShapes.BigCard)
            .background(bg)
            .then(if (featured) Modifier else Modifier.border(1.dp, RC.Border, RCShapes.BigCard))
            .padding(14.dp),
    ) {
        Thumbnail(thumb, Modifier.fillMaxWidth().aspectRatio(1.35f), SmoothCorners(14.dp), contentDescription = project.name)
        Spacer(Modifier.size(12.dp))
        Text(project.name, style = RCType.CardTitle.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.size(3.dp))
        Text(project.description(), style = RCType.Meta, color = if (featured) RC.TextOnCard else RC.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.size(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RCShapes.Pill).background(RC.SurfaceRaised).padding(horizontal = 9.dp, vertical = 4.dp)) {
                Text(if (project.stage == Stage.READY) Format.duration(project.editedDurationMs) else "…", style = RCType.NavLabel, color = RC.TextPrimary)
            }
            Spacer(Modifier.weight(1f))
            Text(Format.relative(project.updatedAt), style = RCType.NavLabel, color = if (featured) RC.TextOnCard else RC.TextTertiary)
        }
    }
}

/** List row: 54×72 thumbnail, title, meta, status dot, overflow menu. */
@Composable
fun ProjectRow(
    project: Project,
    thumb: File?,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .pressScale(scaleTo = 0.985f, onClick = onClick)
            .background(RC.Bg)
            .padding(start = 22.dp, end = 22.dp)
            .bottomLine(RC.Border)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Thumbnail(thumb, Modifier.size(width = 54.dp, height = 72.dp), SmoothCorners(12.dp))
        Column(Modifier.weight(1f)) {
            Text(project.name, style = RCType.BodyRow, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.size(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when {
                    project.stage == Stage.FAILED -> RC.Danger
                    project.stage != Stage.READY -> RC.Accent
                    project.status == Status.EXPORTED -> RC.Success
                    else -> RC.TextSecondary
                }
                Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                HSpacer(7.dp)
                Text(
                    (if (project.status == Status.EXPORTED && project.stage == Stage.READY) "Exported · " else "") + project.metaLine(),
                    style = RCType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // The dots line up with the edge of the page; their touch area reaches past it.
        Box(Modifier.offset(x = 12.dp)) {
            HeaderIconButton(Lucide.EllipsisVertical, "More options for ${project.name}", { menu = true }, tint = RC.TextSecondary)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = RC.SurfaceRaised, shape = SmoothCorners(14.dp)) {
                DropdownMenuItem(text = { Text("Rename", style = RCType.BodyRow) }, leadingIcon = { LIcon(Lucide.Pencil, null, size = 18.dp) }, onClick = { menu = false; onRename() })
                // A video still being made has nothing finished to copy.
                if (project.stage == Stage.READY) DropdownMenuItem(text = { Text("Duplicate", style = RCType.BodyRow) }, leadingIcon = { LIcon(Lucide.Copy, null, size = 18.dp) }, onClick = { menu = false; onDuplicate() })
                DropdownMenuItem(text = { Text("Delete", style = RCType.BodyRow, color = RC.Danger) }, leadingIcon = { LIcon(Lucide.Trash2, null, tint = RC.Danger, size = 18.dp) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

/** Home grid card: tall frame with glass tags on it, then the name and when it was edited. */
@Composable
fun ReelCard(project: Project, thumb: File?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.pressScale(scaleTo = 0.97f, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f)) {
            Thumbnail(thumb, Modifier.matchParentSize(), SmoothCorners(20.dp), contentDescription = project.name)
            val busy = project.stage == Stage.IMPORTING || project.stage == Stage.PROCESSING
            if (project.stage == Stage.READY) GlassTag(Format.duration(project.editedDurationMs), Modifier.align(Alignment.TopStart).padding(8.dp))
            when {
                busy -> Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp).height(30.dp).glassDark(SmoothCorners(15.dp)).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(12.dp), color = Color.White, strokeWidth = 2.dp, trackColor = Color.White.copy(alpha = 0.3f))
                    HSpacer(8.dp)
                    Text("Processing", style = RCType.NavLabel.copy(fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = Color.White)
                }
                project.stage == Stage.FAILED -> GlassTag("Needs attention", Modifier.align(Alignment.TopEnd).padding(8.dp), icon = Lucide.TriangleAlert)
                project.status == Status.EXPORTED -> GlassTag("Exported", Modifier.align(Alignment.TopEnd).padding(8.dp), icon = Lucide.Check)
                else -> GlassTag("Draft", Modifier.align(Alignment.TopEnd).padding(8.dp))
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(project.name, style = RCType.BodyRow.copy(fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text(Format.relative(project.updatedAt), style = RCType.Meta.copy(fontSize = 12.sp), modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/** The only reel there is: a wide card, since a single tall one would leave half the row empty. */
@Composable
fun ReelWideCard(project: Project, thumb: File?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val busy = project.stage == Stage.IMPORTING || project.stage == Stage.PROCESSING
    Row(
        modifier.fillMaxWidth().pressScale(scaleTo = 0.985f, onClick = onClick).clip(SmoothCorners(24.dp)).background(RC.Surface).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 104.dp, height = 136.dp)) {
            Thumbnail(thumb, Modifier.matchParentSize(), SmoothCorners(16.dp), contentDescription = project.name)
            if (project.stage == Stage.READY) GlassTag(Format.duration(project.editedDurationMs), Modifier.align(Alignment.TopStart).padding(7.dp))
        }
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 6.dp)) {
            Text(
                when { busy -> "Getting it ready"; project.stage == Stage.FAILED -> "Needs attention"; project.status == Status.EXPORTED -> "Exported"; else -> "Draft" },
                style = RCType.Meta, color = if (project.stage == Stage.FAILED) RC.Danger else RC.TextSecondary,
            )
            Spacer(Modifier.size(2.dp))
            Text(project.name, style = RCType.CardTitle.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.size(2.dp))
            Text("Edited ${Format.relative(project.updatedAt)}", style = RCType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.size(12.dp))
            Row(Modifier.clip(RCShapes.Pill).background(if (RC.dark) RC.SegmentThumb else RC.Card).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(12.dp), color = RC.Accent, strokeWidth = 2.dp, trackColor = RC.Border)
                    HSpacer(8.dp)
                }
                Text(if (busy) "Processing" else "Open", style = RCType.Button.copy(fontSize = 13.sp), color = RC.TextPrimary)
            }
        }
    }
}
