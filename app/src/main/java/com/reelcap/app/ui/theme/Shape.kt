package com.reelcap.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object RCShapes {
    val BigCard = RoundedCornerShape(22.dp)
    val Card = RoundedCornerShape(16.dp)
    val SmallCard = RoundedCornerShape(14.dp)
    val Button = RoundedCornerShape(14.dp)
    val Tile = RoundedCornerShape(12.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Sheet = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
}

object RCDimens {
    val ScreenPadding = 22.dp
    val GridGap = 12.dp
    val SectionGap = 20.dp
    val MinTouch = 44.dp
}

val RCMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RCShapes.Tile,
    medium = RCShapes.Card,
    large = RCShapes.BigCard,
    extraLarge = RCShapes.BigCard,
)
