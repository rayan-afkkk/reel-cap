package com.reelcap.app.ui.editor

import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.TitleAction
import com.reelcap.app.ui.components.ToolSheet
import com.reelcap.app.ui.components.LabeledSlider
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.theme.SmoothCorners
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelcap.app.data.ColorFilterKind
import com.reelcap.app.data.ColorGrade
import com.reelcap.app.render.ColorMath
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Color filters with live thumbnails, plus brightness / contrast / saturation / warmth. */
@Composable
fun FiltersPanel(grade: ColorGrade, vm: EditorViewModel, onDismiss: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, vm) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = vm.thumb()
                if (!f.exists()) return@runCatching null
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()
            }.getOrNull()
        }
    }
    var tab by remember { mutableStateOf(0) }

    ToolSheet(
        "Color", { vm.previewGrade(null); onDismiss() },
        action = { if (!grade.isIdentity) TitleAction("Reset", Lucide.RotateCcw) { vm.previewGrade(null); vm.setGrade(ColorGrade()) } },
    ) {
        PillSegmented(listOf(0, 1), tab, { tab = it }, Modifier.padding(horizontal = 22.dp), label = { if (it == 0) "Filters" else "Adjust" }, height = 42.dp)
        VSpacer(14.dp)
        if (tab == 0) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ColorFilterKind.entries.forEach { k ->
                    FilterTile(k, thumb, selected = grade.filter == k) {
                        vm.setGrade(grade.copy(filter = k, intensity = if (grade.filter == k) grade.intensity else 1f))
                    }
                }
            }
            if (grade.filter != ColorFilterKind.NONE) {
                VSpacer(8.dp)
                GradeSlider("Strength", grade, { it.intensity }, { g, v -> g.copy(intensity = v) }, vm, 0f..1f)
            }
        } else {
            GradeSlider("Brightness", grade, { it.brightness }, { g, v -> g.copy(brightness = v) }, vm)
            GradeSlider("Contrast", grade, { it.contrast }, { g, v -> g.copy(contrast = v) }, vm)
            GradeSlider("Saturation", grade, { it.saturation }, { g, v -> g.copy(saturation = v) }, vm)
            GradeSlider("Warmth", grade, { it.warmth }, { g, v -> g.copy(warmth = v) }, vm)
        }
        VSpacer(12.dp)
    }
}

@Composable
private fun FilterTile(kind: ColorFilterKind, thumb: ImageBitmap?, selected: Boolean, onClick: () -> Unit) {
    val shape = SmoothCorners(14.dp)
    val filter = remember(kind) {
        if (kind == ColorFilterKind.NONE) null
        else ColorFilter.colorMatrix(ColorMatrix(ColorMath.forAndroid(ColorMath.preset(kind))))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(66.dp).pressScale(scaleTo = 0.94f, onClick = onClick)) {
        Box(
            Modifier.size(width = 66.dp, height = 88.dp).clip(shape).background(RC.Surface)
                .then(if (selected) Modifier.border(2.5.dp, RC.Accent, shape) else Modifier),
        ) {
            if (thumb != null) {
                Image(thumb, null, contentScale = ContentScale.Crop, colorFilter = filter, modifier = Modifier.fillMaxSize().padding(if (selected) 2.5.dp else 0.dp).clip(SmoothCorners(12.dp)))
            }
        }
        VSpacer(6.dp)
        Text(
            kind.label,
            style = RCType.NavLabel.copy(fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) RC.TextPrimary else RC.TextSecondary, maxLines = 1,
        )
    }
}

@Composable
private fun GradeSlider(
    label: String,
    grade: ColorGrade,
    get: (ColorGrade) -> Float,
    set: (ColorGrade, Float) -> ColorGrade,
    vm: EditorViewModel,
    range: ClosedFloatingPointRange<Float> = -1f..1f,
) {
    var local by remember(grade) { mutableStateOf(get(grade)) }
    val shown = (local * 100).roundToInt()
    LabeledSlider(
        label, if (range.start < 0 && shown > 0) "+$shown" else "$shown", local, range,
        { v ->
            // Snap to zero near the middle so "untouched" is easy to hit.
            local = if (range.start < 0 && kotlin.math.abs(v) < 0.04f) 0f else v
            vm.previewGrade(set(grade, local))
        },
        { vm.setGrade(set(grade, local)); vm.previewGrade(null) },
        Modifier.padding(horizontal = 22.dp, vertical = 2.dp), from = if (range.start < 0) 0f else null,
    )
}
