package com.reelcap.app.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.reelcap.app.ui.theme.RC
import com.reelcap.app.ui.theme.RCType
import java.io.File

/**
 * The reel while it is being worked on: dim and grey at first, with its colour rising from the bottom as the work
 * gets done. [progress] null leaves it in full colour.
 */
@Composable
fun ReelPicture(picture: Any?, progress: Float?, modifier: Modifier = Modifier, shape: Shape, number: Boolean = true) {
    val context = LocalContext.current
    val model = remember(picture) {
        when (picture) {
            // The file is written again when the video is imported: its time is part of its name in the cache.
            is File -> ImageRequest.Builder(context).data(picture).memoryCacheKey("${picture.path}:${picture.lastModified()}").crossfade(true).build()
            is Bitmap -> ImageRequest.Builder(context).data(picture).crossfade(true).build()
            else -> null
        }
    }
    val done by animateFloatAsState(progress?.coerceIn(0f, 1f) ?: 1f, tween(700, easing = LinearOutSlowInEasing), label = "reveal")
    val grey = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    Box(modifier.clip(shape).background(RC.VideoBg), contentAlignment = Alignment.Center) {
        if (model == null) Shimmer(Modifier.fillMaxSize(), shape)
        else {
            if (done < 1f) {
                AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = grey)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
            }
            AsyncImage(
                model, null,
                Modifier.fillMaxSize().drawWithContent { clipRect(top = size.height * (1f - done)) { this@drawWithContent.drawContent() } },
                contentScale = ContentScale.Crop,
            )
        }
        if (number && progress != null) {
            // Keeps the number readable once the colour has passed it.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)))
            Text("${(progress.coerceIn(0f, 1f) * 100).toInt()}%", style = RCType.ScreenTitle.copy(fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold), color = Color.White)
        }
    }
}
