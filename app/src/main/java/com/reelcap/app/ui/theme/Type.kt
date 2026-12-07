package com.reelcap.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.reelcap.app.R

val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
    Font(R.font.geist_black, FontWeight.Black),
    // ExtraBold (800) is requested by the paywall headline; Black is the closest bundled cut.
    Font(R.font.geist_black, FontWeight.ExtraBold),
)

/** Text styles from the ReelCap type scale. */
object RCType {
    val ScreenTitle = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 36.sp, letterSpacing = (-0.04).em, color = RC.TextPrimary, lineHeight = 40.sp)
    val SubTitle = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, letterSpacing = (-0.02).em, color = RC.TextPrimary)
    val CardTitle = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = (-0.02).em, color = RC.TextPrimary, lineHeight = 22.sp)
    val BodyRow = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = RC.TextPrimary, lineHeight = 21.sp)
    val Body = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 14.sp, color = RC.TextSecondary, lineHeight = 20.sp)
    val Meta = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 13.sp, color = RC.TextSecondary, lineHeight = 17.sp)
    val Section = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 0.08.em, color = RC.TextSecondary)
    val NavLabel = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 12.sp)
    val Button = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = (-0.01).em)
    val OnboardTitle = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.04).em, color = RC.TextPrimary, lineHeight = 34.sp)
    val OnboardBody = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 16.sp, color = RC.TextSecondary, lineHeight = 23.sp)
}

val RCTypography = Typography(
    displayLarge = RCType.ScreenTitle,
    headlineMedium = RCType.ScreenTitle.copy(fontSize = 28.sp),
    titleLarge = RCType.SubTitle,
    titleMedium = RCType.CardTitle,
    bodyLarge = RCType.BodyRow,
    bodyMedium = RCType.Body,
    bodySmall = RCType.Meta,
    labelLarge = RCType.Button,
    labelMedium = RCType.Section,
    labelSmall = RCType.NavLabel,
)
