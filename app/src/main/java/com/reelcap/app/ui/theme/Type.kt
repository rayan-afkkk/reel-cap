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
    val ScreenTitle: TextStyle get() = if (RC.dark) ScreenTitleDark else ScreenTitleLight
    private val ScreenTitleLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 36.sp, letterSpacing = (-0.04).em, color = RC.TextPrimaryDay, lineHeight = 40.sp)
    private val ScreenTitleDark by lazy { ScreenTitleLight.copy(color = RC.TextPrimaryNight) }
    val SubTitle: TextStyle get() = if (RC.dark) SubTitleDark else SubTitleLight
    private val SubTitleLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, letterSpacing = (-0.02).em, color = RC.TextPrimaryDay)
    private val SubTitleDark by lazy { SubTitleLight.copy(color = RC.TextPrimaryNight) }
    val CardTitle: TextStyle get() = if (RC.dark) CardTitleDark else CardTitleLight
    private val CardTitleLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 18.sp, letterSpacing = (-0.02).em, color = RC.TextPrimaryDay, lineHeight = 22.sp)
    private val CardTitleDark by lazy { CardTitleLight.copy(color = RC.TextPrimaryNight) }
    val BodyRow: TextStyle get() = if (RC.dark) BodyRowDark else BodyRowLight
    private val BodyRowLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = RC.TextPrimaryDay, lineHeight = 21.sp)
    private val BodyRowDark by lazy { BodyRowLight.copy(color = RC.TextPrimaryNight) }
    val Body: TextStyle get() = if (RC.dark) BodyDark else BodyLight
    private val BodyLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 14.sp, color = RC.TextSecondaryDay, lineHeight = 20.sp)
    private val BodyDark by lazy { BodyLight.copy(color = RC.TextSecondaryNight) }
    val Meta: TextStyle get() = if (RC.dark) MetaDark else MetaLight
    private val MetaLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 13.sp, color = RC.TextSecondaryDay, lineHeight = 17.sp)
    private val MetaDark by lazy { MetaLight.copy(color = RC.TextSecondaryNight) }
    val Section: TextStyle get() = if (RC.dark) SectionDark else SectionLight
    private val SectionLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 0.08.em, color = RC.TextSecondaryDay)
    private val SectionDark by lazy { SectionLight.copy(color = RC.TextSecondaryNight) }
    val NavLabel = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 12.sp)

    val Button = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = (-0.01).em)

    val OnboardTitle: TextStyle get() = if (RC.dark) OnboardTitleDark else OnboardTitleLight
    private val OnboardTitleLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.04).em, color = RC.TextPrimaryDay, lineHeight = 34.sp)
    private val OnboardTitleDark by lazy { OnboardTitleLight.copy(color = RC.TextPrimaryNight) }
    val OnboardBody: TextStyle get() = if (RC.dark) OnboardBodyDark else OnboardBodyLight
    private val OnboardBodyLight = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 16.sp, color = RC.TextSecondaryDay, lineHeight = 23.sp)
    private val OnboardBodyDark by lazy { OnboardBodyLight.copy(color = RC.TextSecondaryNight) }
}

/** Built per theme so Material components pick up the right text colors. */
fun rcTypography() = Typography(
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
