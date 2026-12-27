package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.util.Format
import java.io.File

fun Project.metaLine(): String = when (stage) {
    Stage.IMPORTING, Stage.PROCESSING -> "Processing…"
    Stage.FAILED -> "Needs attention"
    Stage.READY -> "${Format.duration(editedDurationMs)} · Edited ${Format.relative(updatedAt)}"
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
    line: Boolean = true,
    side: androidx.compose.ui.unit.Dp = 22.dp,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .pressScale(scaleTo = 0.985f, onClick = onClick)
            .background(RC.Bg)
            .padding(horizontal = side)
            .then(if (line) Modifier.bottomLine(RC.Border) else Modifier)
            .padding(vertical = if (line) 12.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Thumbnail(thumb, Modifier.size(width = 54.dp, height = 72.dp), SmoothCorners(12.dp))
        Column(Modifier.weight(1f)) {
            Text(project.name, style = RCType.BodyRow.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            ProjectMenu(project, menu, { menu = false }, onRename, onDuplicate, onDelete)
        }
    }
}

@Composable
private fun ProjectMenu(project: Project, open: Boolean, onClose: () -> Unit, onRename: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onClose, containerColor = RC.SurfaceRaised, shape = SmoothCorners(14.dp)) {
        DropdownMenuItem(text = { Text("Rename", style = RCType.BodyRow) }, leadingIcon = { LIcon(Lucide.Pencil, null, size = 18.dp) }, onClick = { onClose(); onRename() })
        // A video still being made has nothing finished to copy.
        if (project.stage == Stage.READY) DropdownMenuItem(text = { Text("Duplicate", style = RCType.BodyRow) }, leadingIcon = { LIcon(Lucide.Copy, null, size = 18.dp) }, onClick = { onClose(); onDuplicate() })
        DropdownMenuItem(text = { Text("Delete", style = RCType.BodyRow, color = RC.Danger) }, leadingIcon = { LIcon(Lucide.Trash2, null, tint = RC.Danger, size = 18.dp) }, onClick = { onClose(); onDelete() })
    }
}

/** One reel in the grid of Projects: its picture with how long it is, its name, and what can be done with it. */
@Composable
fun ProjectCard(
    project: Project,
    thumb: File?,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = SmoothCorners(22.dp)
    Column(modifier.pressScale(scaleTo = 0.975f, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.78f).clip(shape)) {
            Thumbnail(thumb, Modifier.fillMaxSize(), shape)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f))))
            when (project.stage) {
                Stage.READY -> {
                    Text(
                        Format.duration(project.editedDurationMs), style = RCType.Meta.copy(fontWeight = FontWeight.SemiBold), color = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 13.dp, bottom = 11.dp),
                    )
                    if (project.status == Status.EXPORTED) Box(
                        Modifier.align(Alignment.BottomEnd).padding(10.dp).size(22.dp).clip(CircleShape).background(RC.Success), contentAlignment = Alignment.Center,
                    ) { LIcon(Lucide.Check, "Exported", tint = Color.White, size = 13.dp, strokeWidth = 3f) }
                }
                Stage.FAILED -> Flag("Needs attention", RC.Danger, Modifier.align(Alignment.BottomStart))
                Stage.IMPORTING, Stage.PROCESSING -> Flag("Making", RC.Accent, Modifier.align(Alignment.BottomStart), busy = true)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(project.name, style = RCType.BodyRow.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Format.relative(project.updatedAt).replaceFirstChar { it.uppercase() }, style = RCType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.offset(x = 8.dp)) {
                HeaderIconButton(Lucide.EllipsisVertical, "More options for ${project.name}", { menu = true }, tint = RC.TextSecondary, size = 20.dp)
                ProjectMenu(project, menu, { menu = false }, onRename, onDuplicate, onDelete)
            }
        }
    }
}

@Composable
private fun Flag(text: String, color: Color, modifier: Modifier, busy: Boolean = false) {
    Row(modifier.padding(10.dp).clip(CircleShape).background(color).padding(start = 9.dp, end = 11.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (busy) CircularProgressIndicator(Modifier.size(11.dp), color = Color.White, strokeWidth = 1.8.dp)
        else LIcon(Lucide.TriangleAlert, null, tint = Color.White, size = 12.dp, strokeWidth = 2.4f)
        Text(text, style = RCType.NavLabel.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
    }
}
