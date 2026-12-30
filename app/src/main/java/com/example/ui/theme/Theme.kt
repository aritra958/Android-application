package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val BatshieldDarkColorScheme = darkColorScheme(
    primary = Cyan,
    onPrimary = Bg,
    primaryContainer = CyanDeep,
    onPrimaryContainer = CyanBright,
    secondary = Gold,
    onSecondary = Bg,
    secondaryContainer = ButtonAltBg,
    onSecondaryContainer = TextPrimary,
    tertiary = Green,
    onTertiary = Bg,
    background = Bg,
    onBackground = TextPrimary,
    surface = Panel,
    onSurface = TextPrimary,
    surfaceVariant = Card,
    onSurfaceVariant = Muted,
    outline = Border,
    outlineVariant = TrackBg,
    error = Red,
    onError = TextPrimary,
    errorContainer = AlertRedBg,
    onErrorContainer = Red
)

val BatshieldShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun BatshieldTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BatshieldDarkColorScheme,
        typography = BatshieldTypography,
        shapes = BatshieldShapes,
        content = content
    )
}
