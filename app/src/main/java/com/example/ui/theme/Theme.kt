package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val DanteDarkColorScheme = darkColorScheme(
    primary = DanteCyan,
    onPrimary = DanteOnCyan,
    primaryContainer = DanteSurfaceElevated,
    onPrimaryContainer = DanteCyanLight,
    secondary = DanteCyanLight,
    onSecondary = DanteOnCyan,
    secondaryContainer = DanteSurfaceAlt,
    onSecondaryContainer = DanteText,
    tertiary = DanteWarning,
    onTertiary = DanteOnCyan,
    background = DanteBg,
    onBackground = DanteText,
    surface = DanteSurface,
    onSurface = DanteText,
    surfaceVariant = DanteSurfaceAlt,
    onSurfaceVariant = DanteMuted,
    outline = DanteLine,
    outlineVariant = DanteSurfaceElevated,
    error = DanteDanger,
    onError = DanteOnCyan,
    errorContainer = DanteDangerBg,
    onErrorContainer = DanteDanger,
)

private val DanteShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun DanteCutTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DanteDarkColorScheme,
        typography = DanteTypography,
        shapes = DanteShapes,
        content = content,
    )
}
