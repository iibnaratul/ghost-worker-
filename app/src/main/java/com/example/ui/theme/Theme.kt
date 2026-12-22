package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorElevatedHigh = androidx.compose.ui.graphics.Color(0xFF222222)

private val GhostDarkColorScheme = darkColorScheme(
    primary = GlyphWhite,
    onPrimary = OledBlack,
    primaryContainer = SurfaceElevated,
    onPrimaryContainer = GlyphWhite,
    secondary = SignalRed,
    onSecondary = GlyphWhite,
    secondaryContainer = SignalRedDim,
    onSecondaryContainer = GlyphWhite,
    tertiary = SignalAmber,
    onTertiary = OledBlack,
    tertiaryContainer = SignalAmberDim,
    onTertiaryContainer = SignalAmber,
    background = OledBlack,
    onBackground = GlyphWhite,
    surface = SurfaceVoid,
    onSurface = GlyphWhite,
    surfaceVariant = SurfacePanel,
    onSurfaceVariant = GlyphGrey,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = SurfaceVoid,
    surfaceContainer = SurfacePanel,
    surfaceContainerHigh = SurfaceElevated,
    surfaceContainerHighest = ColorElevatedHigh,
    outline = HairlineBorder,
    outlineVariant = GlyphMuted,
    error = SignalRed,
    onError = GlyphWhite,
    errorContainer = SignalRedDim,
    onErrorContainer = GlyphWhite,
)

private val GhostShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(4.dp),
    extraLarge = RoundedCornerShape(4.dp),
)

@Composable
fun GhostWorkerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GhostDarkColorScheme,
        typography = GhostTypography,
        shapes = GhostShapes,
        content = content,
    )
}
