package com.tamamusic.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TamaDarkColors = darkColorScheme(
    primary = Gold,
    onPrimary = Ink,
    primaryContainer = Color(0xFF3B2F1A),
    onPrimaryContainer = Gold,
    secondary = Color(0xFFC7B59D),
    onSecondary = Ink,
    secondaryContainer = Color(0xFF2A2520),
    onSecondaryContainer = Cream,
    tertiary = SuccessGreen,
    onTertiary = Ink,
    background = Ink,
    onBackground = Cream,
    surface = Ink,
    onSurface = Cream,
    surfaceVariant = InkRaised,
    onSurfaceVariant = Muted,
    surfaceContainer = InkElevated,
    surfaceContainerHigh = InkRaised,
    surfaceContainerHighest = Color(0xFF232028),
    surfaceContainerLow = Color(0xFF0E0D11),
    surfaceContainerLowest = Ink,
    outline = Color(0x2EFFFFFF),
    outlineVariant = Hairline,
    error = ErrorRed,
    onError = Ink,
    errorContainer = Color(0xFF3B1B19),
    onErrorContainer = ErrorRed,
    scrim = Color(0xCC000000),
    inverseSurface = Cream,
    inverseOnSurface = Ink,
)

private val TamaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun TamaMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TamaDarkColors,
        typography = TamaTypography,
        shapes = TamaShapes,
        content = content,
    )
}
