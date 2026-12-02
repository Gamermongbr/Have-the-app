package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

import com.example.data.model.AppThemeMode

private val FolioDarkColorScheme = darkColorScheme(
    primary = LuminousIndigo,
    onPrimary = ObsidianBackground,
    primaryContainer = LuminousIndigoContainer,
    onPrimaryContainer = LuminousOnIndigoContainer,
    secondary = LuminousAmber,
    onSecondary = ObsidianBackground,
    secondaryContainer = LuminousAmberContainer,
    onSecondaryContainer = LuminousOnAmberContainer,
    tertiary = LuminousAmber,
    background = ObsidianBackground,
    onBackground = CreamInkPrimary,
    surface = ObsidianSurface,
    onSurface = CreamInkPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = CreamInkSecondary,
    surfaceContainer = ObsidianSurfaceContainer,
    outline = OutlineDark,
    error = StatusErrorDark
)

private val FolioPitchBlackColorScheme = darkColorScheme(
    primary = LuminousIndigo,
    onPrimary = PitchBlackBackground,
    primaryContainer = LuminousIndigoContainer,
    onPrimaryContainer = LuminousOnIndigoContainer,
    secondary = LuminousAmber,
    onSecondary = PitchBlackBackground,
    secondaryContainer = LuminousAmberContainer,
    onSecondaryContainer = LuminousOnAmberContainer,
    tertiary = LuminousAmber,
    background = PitchBlackBackground,
    onBackground = CreamInkPrimary,
    surface = PitchBlackSurface,
    onSurface = CreamInkPrimary,
    surfaceVariant = PitchBlackSurfaceVariant,
    onSurfaceVariant = CreamInkSecondary,
    surfaceContainer = PitchBlackSurfaceContainer,
    outline = PitchBlackOutline,
    error = StatusErrorDark
)

private val FolioLightColorScheme = lightColorScheme(
    primary = EditorialCobalt,
    onPrimary = PaperSurface,
    primaryContainer = EditorialCobaltContainer,
    onPrimaryContainer = EditorialOnCobaltContainer,
    secondary = WarmGoldAccent,
    onSecondary = PaperSurface,
    secondaryContainer = WarmGoldContainer,
    onSecondaryContainer = WarmGoldOnContainer,
    tertiary = WarmGoldAccent,
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    surfaceContainer = PaperSurfaceContainer,
    outline = OutlineLight,
    error = StatusErrorLight
)

val FolioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FolioTheme(
    themeMode: AppThemeMode = if (isSystemInDarkTheme()) AppThemeMode.DARK else AppThemeMode.LIGHT,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        AppThemeMode.LIGHT -> FolioLightColorScheme
        AppThemeMode.DARK -> FolioDarkColorScheme
        AppThemeMode.OLED_BLACK -> FolioPitchBlackColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = FolioShapes,
        content = content
    )
}
