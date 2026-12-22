package com.reelcap.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object RCShapes {
    val BigCard = SmoothCorners(24.dp)
    val Card = SmoothCorners(18.dp)
    val SmallCard = SmoothCorners(16.dp)
    val Button = SmoothCorners(16.dp)
    val Tile = SmoothCorners(13.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Sheet = SmoothCorners(topStart = 28.dp, topEnd = 28.dp)
}

object RCDimens {
    val ScreenPadding = 22.dp
    val GridGap = 12.dp
    val SectionGap = 20.dp
    val MinTouch = 44.dp
}

val RCMaterialShapes = Shapes(
    extraSmall = SmoothCorners(10.dp),
    small = RCShapes.Tile,
    medium = RCShapes.Card,
    large = RCShapes.BigCard,
    extraLarge = RCShapes.BigCard,
)
