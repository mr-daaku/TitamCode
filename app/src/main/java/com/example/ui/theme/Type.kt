package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

enum class CodeFontId(val label: String) {
  JETBRAINS_MONO("JetBrains Mono"),
  FIRA_CODE("Fira Code (Ligatures)"),
  IBM_PLEX_MONO("IBM Plex Mono"),
}

val InterFontFamily = FontFamily(
  Font(R.font.inter, FontWeight.Normal),
)

val JetBrainsMonoFamily = FontFamily(
  Font(R.font.jetbrains_mono, FontWeight.Normal),
)

val FiraCodeFamily = FontFamily(
  Font(R.font.fira_code, FontWeight.Normal),
)

val IbmPlexMonoFamily = FontFamily(
  Font(R.font.ibm_plex_mono, FontWeight.Normal),
)

fun CodeFontId.toFontFamily(): FontFamily = when (this) {
  CodeFontId.JETBRAINS_MONO -> JetBrainsMonoFamily
  CodeFontId.FIRA_CODE -> FiraCodeFamily
  CodeFontId.IBM_PLEX_MONO -> IbmPlexMonoFamily
}

val TitanTypography = Typography(
  titleLarge = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 18.sp,
    lineHeight = 24.sp,
  ),
  titleMedium = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp,
    lineHeight = 20.sp,
  ),
  bodyLarge = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
  ),
  bodyMedium = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 18.sp,
  ),
  bodySmall = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 16.sp,
  ),
  labelMedium = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 16.sp,
  ),
  labelSmall = TextStyle(
    fontFamily = InterFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    lineHeight = 14.sp,
  ),
)
