package com.reelcap.app.ui.templates

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.reelcap.app.R
import com.reelcap.app.caption.Camera
import com.reelcap.app.caption.CaptionRenderer
import com.reelcap.app.caption.EditSample
import com.reelcap.app.data.EditStyle
import com.reelcap.app.ui.components.RCBottomSheet
import com.reelcap.app.ui.components.Text
import com.reelcap.app.ui.components.VSpacer
import com.reelcap.app.ui.components.pressScale
import com.reelcap.app.ui.components.rememberLoopClock
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import com.reelcap.app.ui.theme.SmoothCorners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Width over height of one preview. */
private const val RATIO = 0.68f

// Where the hair starts and the chin ends in the photo, and its height for a width of 1.
private const val HAIR = 0.18f
private const val CHIN = 0.415f
private const val PHOTO = 1700f / 900f

/** The ways a video can be edited, side by side: the same short talk, edited each way by the code that edits real videos. */
@Composable
fun EditStylePicker(picked: EditStyle, renderer: CaptionRenderer, modifier: Modifier = Modifier, onPick: (EditStyle) -> Unit) {
    // One clock for both, so the same words are on both at the same time.
    val clock = rememberLoopClock(EditSample.LENGTH_MS)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EditStyle.starts.forEach { s ->
            val on = s == picked
            Column(Modifier.weight(1f).semantics { selected = on }.pressScale(scaleTo = 0.97f) { if (!on) onPick(s) }) {
                Box(Modifier.border(2.5.dp, if (on) RC.Accent else Color.Transparent, SmoothCorners(23.dp)).padding(5.dp)) {
                    Preview(s, renderer, clock)
                }
                VSpacer(6.dp)
                Text(s.label, style = RCType.BodyRow.copy(fontSize = 17.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 7.dp))
                Text(s.blurb, style = RCType.Meta, modifier = Modifier.padding(horizontal = 7.dp))
            }
        }
    }
}

@Composable
private fun Preview(style: EditStyle, renderer: CaptionRenderer, clock: State<Long>) {
    // Planning the edit takes a moment, so it isn't done while the page is opening.
    val sample by produceState<EditSample?>(null, style) {
        value = withContext(Dispatchers.Default) { EditSample.of(style, 680, 1000, HAIR * PHOTO * RATIO, CHIN * PHOTO * RATIO) }
    }
    val cam = remember { Camera() }
    Box(Modifier.fillMaxWidth().aspectRatio(RATIO).clip(SmoothCorners(18.dp)).background(RC.VideoBg)) {
        coil.compose.AsyncImage(
            R.drawable.man_a, null,
            Modifier.fillMaxSize().graphicsLayer {
                // The camera moves the way it does in a real video.
                val s = sample ?: return@graphicsLayer
                s.timeline.camera(clock.value, cam)
                scaleX = cam.scale; scaleY = cam.scale
                translationX = cam.dx * size.width; translationY = cam.dy * size.height
                rotationZ = cam.rotation
                transformOrigin = TransformOrigin(0.5f, 0.4f)
            },
            contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -1f),
        )
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.4f)), startY = size.height * 0.5f))
            val s = sample ?: return@Canvas
            drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), clock.value, s.timeline, s.project.style, s.project.effects) }
        }
    }
}

/** Picks the style of one video. */
@Composable
fun EditStyleSheet(picked: EditStyle, onPick: (EditStyle) -> Unit, onDismiss: () -> Unit) {
    val vm: TemplatesViewModel = hiltViewModel()
    RCBottomSheet(onDismiss = onDismiss) {
        Text(
            "Editing style", style = RCType.SubTitle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp),
        )
        Text(
            "For this video. You can set the style for every new video in Settings.", style = RCType.Meta,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 10.dp),
        )
        EditStylePicker(picked, vm.renderer, Modifier.padding(horizontal = 14.dp), onPick)
        VSpacer(12.dp)
    }
}
