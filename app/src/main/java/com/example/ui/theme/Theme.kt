package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val JarvisWarmCottonColorScheme = lightColorScheme(
    primary = JarvisTerracotta,
    onPrimary = SculptedClayHighlight,
    primaryContainer = JarvisTerracottaSoft,
    onPrimaryContainer = JarvisTerracottaDark,
    secondary = JarvisEmerald,
    onSecondary = SculptedClayHighlight,
    secondaryContainer = JarvisEmeraldSoft,
    onSecondaryContainer = JarvisEmeraldDark,
    tertiary = JarvisAmber,
    onTertiary = WarmSlateCharcoal,
    tertiaryContainer = JarvisAmberSoft,
    onTertiaryContainer = JarvisAmberDark,
    background = WarmCottonCanvas,
    onBackground = WarmSlateCharcoal,
    surface = SculptedClaySurface,
    onSurface = WarmSlateCharcoal,
    surfaceVariant = WarmCottonRecessed,
    onSurfaceVariant = WarmUmberSecondary,
    outline = SculptedClayBorder
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JarvisWarmCottonColorScheme,
        typography = Typography,
        content = content
    )
}
