package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val LocalTitanTokens = staticCompositionLocalOf { DarkPlusTokens }

object TitanTheme {
  val tokens: TitanDesignTokens
    @Composable
    @ReadOnlyComposable
    get() = LocalTitanTokens.current
}

private val TitanShapes = Shapes(
  extraSmall = RoundedCornerShape(4.dp),
  small = RoundedCornerShape(4.dp),
  medium = RoundedCornerShape(6.dp),
  large = RoundedCornerShape(8.dp),
)

@Composable
fun TitanCodeTheme(
  themeId: TitanThemeId = TitanThemeId.DARK_PLUS,
  content: @Composable () -> Unit,
) {
  val tokens = when (themeId) {
    TitanThemeId.DARK_PLUS -> DarkPlusTokens
    TitanThemeId.LIGHT_PLUS -> LightPlusTokens
    TitanThemeId.HIGH_CONTRAST -> HighContrastTokens
  }

  val colorScheme = if (tokens.isDark) {
    darkColorScheme(
      primary = tokens.accent,
      onPrimary = Color.White,
      secondary = tokens.tokType,
      onSecondary = tokens.bgEditor,
      background = tokens.bgEditor,
      onBackground = tokens.fg,
      surface = tokens.bgSidebar,
      onSurface = tokens.fg,
      surfaceVariant = tokens.bgInput,
      onSurfaceVariant = tokens.fgMuted,
      outline = tokens.border,
      error = tokens.error,
      onError = Color.White,
    )
  } else {
    lightColorScheme(
      primary = tokens.accent,
      onPrimary = Color.White,
      secondary = tokens.tokType,
      onSecondary = Color.White,
      background = tokens.bgEditor,
      onBackground = tokens.fg,
      surface = tokens.bgSidebar,
      onSurface = tokens.fg,
      surfaceVariant = tokens.bgInput,
      onSurfaceVariant = tokens.fgMuted,
      outline = tokens.border,
      error = tokens.error,
      onError = Color.White,
    )
  }

  CompositionLocalProvider(LocalTitanTokens provides tokens) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = TitanTypography,
      shapes = TitanShapes,
      content = content,
    )
  }
}
