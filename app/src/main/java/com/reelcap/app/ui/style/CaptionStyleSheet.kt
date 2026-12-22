package com.reelcap.app.ui.style

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.reelcap.app.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.CaptionTimeline
import com.reelcap.app.caption.RenderGroup
import com.reelcap.app.caption.RenderWord
import com.reelcap.app.data.CaptionAnimation
import com.reelcap.app.data.CaptionFont
import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionSize
import com.reelcap.app.data.CaptionStyle
import com.reelcap.app.data.CaptionStyleType
import com.reelcap.app.ui.components.PillSegmented
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.RCChip
import com.reelcap.app.ui.components.RCSwitch
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberHaptic
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCShapes
import com.reelcap.app.ui.theme.RCType

@Composable
fun CaptionStyleSheet(
    style: CaptionStyle,
    sampleText: String,
    renderer: CaptionRenderer,
    onChange: (CaptionStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptic = rememberHaptic()
    RCBottomSheet(onDismiss = onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Caption style", style = RCType.SubTitle, modifier = Modifier.weight(1f))
            if (!com.reelcap.app.ui.components.LocalDockedSheet.current) {
                Text("Done", style = RCType.Button, color = RC.AccentSoft, modifier = Modifier.pressScale(onClick = onDismiss).padding(10.dp))
            } else androidx.compose.foundation.layout.Spacer(Modifier.width(44.dp))
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            // Live preview (the docked editor already shows the real video above)
            if (!com.reelcap.app.ui.components.LocalDockedSheet.current) {
                LivePreview(style, sampleText, renderer, Modifier.fillMaxWidth().height(200.dp))
                VSpacer(18.dp)
            }

            // Style grid (3 columns)
            CaptionStyleType.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    row.forEach { type ->
                        StyleTile(type, style, renderer, selected = style.type == type, modifier = Modifier.weight(1f)) {
                            haptic.tick(); onChange(style.copy(type = type))
                        }
                    }
                }
            }
            VSpacer(8.dp)
            Label("Highlight color")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RC.HighlightPresets.forEach { argb ->
                    val selected = style.highlightColor == argb
                    val ring by animateDpAsState(if (selected) 3.dp else 0.dp, spring(0.55f, Spring.StiffnessMedium), label = "ring")
                    Box(
                        Modifier.size(36.dp).semantics { contentDescription = "Highlight color" }
                            .border(ring, RC.TextPrimary, CircleShape).padding(ring + 2.dp).clip(CircleShape).background(Color(argb))
                            .pressScale(scaleTo = 0.9f) { haptic.tick(); onChange(style.copy(highlightColor = argb)) },
                    )
                }
            }
            VSpacer(18.dp)
            Label("Font")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionFont.entries.forEach { f -> RCChip(f.label, style.font == f, { onChange(style.copy(font = f)) }) }
            }
            VSpacer(18.dp)
            Label("Size")
            PillSegmented(CaptionSize.entries, style.size, { onChange(style.copy(size = it)) }, label = { it.label }, height = 42.dp)
            VSpacer(18.dp)
            Label("Position")
            PillSegmented(CaptionPosition.entries, style.position, { onChange(style.copy(position = it, place = null)) }, label = { it.label }, height = 42.dp)
            VSpacer(18.dp)
            Label("Words per line")
            PillSegmented(listOf(1, 2, 3, 4), style.wordsPerLine, { onChange(style.copy(wordsPerLine = it)) }, label = { it.toString() }, height = 42.dp)
            VSpacer(18.dp)
            Label("Animation")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionAnimation.entries.forEach { a -> RCChip(a.label, style.animation == a, { onChange(style.copy(animation = a)) }) }
            }
            VSpacer(12.dp)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Uppercase", style = RCType.BodyRow, modifier = Modifier.weight(1f))
                RCSwitch(style.uppercase, { onChange(style.copy(uppercase = it)) }, description = "Uppercase")
            }
            VSpacer(16.dp)
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text.uppercase(), style = RCType.Section, modifier = Modifier.padding(bottom = 10.dp))
}

@Composable
private fun LivePreview(style: CaptionStyle, sampleText: String, renderer: CaptionRenderer, modifier: Modifier) {
    val timeline = remember(sampleText, style.uppercase, style.wordsPerLine) {
        val tokens = sampleText.split(" ").filter { it.isNotBlank() }.take(8).ifEmpty { listOf("Your", "captions", "here") }
        val words = tokens.mapIndexed { i, t -> RenderWord(if (style.uppercase) t.uppercase() else t, i * 380L, (i + 1) * 380L, i == tokens.size / 2) }
        val groups = words.chunked(style.wordsPerLine.coerceIn(1, 4)).mapIndexed { i, ws -> RenderGroup("p$i", ws.first().startMs, ws.last().endMs, ws) }
        CaptionTimeline(groups, emptyList(), words.size * 380L + 500)
    }
    val t by rememberLoopClock(timeline.durationMs + 400)
    Box(
        modifier.clip(RCShapes.Card).background(Brush.verticalGradient(listOf(Color(0xFF3B2B22), RC.VideoBg))).border(1.dp, RC.Border, RCShapes.Card),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), t, timeline, style.copy(position = CaptionPosition.MIDDLE)) }
        }
    }
}

@Composable
private fun StyleTile(type: CaptionStyleType, base: CaptionStyle, renderer: CaptionRenderer, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val border by animateColorAsState(if (selected) RC.Accent else RC.Border, label = "tileBorder")
    val timeline = remember { CaptionTimeline(listOf(RenderGroup("tile", 0, 2000, listOf(RenderWord("WOW", 0, 2000, false)))), emptyList(), 2000) }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(RC.SurfaceRaised)
            .border(if (selected) 1.5.dp else 1.dp, border, RoundedCornerShape(14.dp))
            .pressScale(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.3f).clip(RoundedCornerShape(10.dp)).background(RC.VideoBg)) {
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas {
                    renderer.draw(
                        it.nativeCanvas, size.width.toInt(), size.height.toInt(), 1200, timeline,
                        base.copy(type = type, position = CaptionPosition.MIDDLE, size = CaptionSize.XL, animation = CaptionAnimation.FADE),
                    )
                }
            }
        }
        VSpacer(6.dp)
        Text(type.label, style = RCType.NavLabel, color = if (selected) RC.TextPrimary else RC.TextSecondary)
    }
}

