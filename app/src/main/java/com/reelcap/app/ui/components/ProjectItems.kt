package com.reelcap.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
            Text(project.name, style = RCType.BodyRow.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
