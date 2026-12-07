package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.rupam.jarvis.phone.data.JarvisThemeMode

val LocalJarvisColors = staticCompositionLocalOf { LightJarvisClayPalette }

object JarvisTheme {
    val colors: JarvisClayPalette
        @Composable get() = LocalJarvisColors.current
}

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

private val JarvisWarmObsidianColorScheme = darkColorScheme(
    primary = DarkTerracotta,
    onPrimary = WarmObsidianCanvas,
    primaryContainer = DarkTerracottaSoft,
    onPrimaryContainer = DarkTerracottaOnSoft,
    secondary = DarkEmerald,
    onSecondary = WarmObsidianCanvas,
    secondaryContainer = DarkEmeraldSoft,
    onSecondaryContainer = DarkEmeraldOnSoft,
    tertiary = DarkAmber,
    onTertiary = WarmObsidianCanvas,
    tertiaryContainer = DarkAmberSoft,
    onTertiaryContainer = DarkAmberOnSoft,
    background = WarmObsidianCanvas,
    onBackground = WarmIvoryPrimary,
    surface = DarkClaySurface,
    onSurface = WarmIvoryPrimary,
    surfaceVariant = WarmObsidianRecessed,
    onSurfaceVariant = WarmStoneSecondary,
    outline = DarkClayBorder
)

@Composable
fun MyApplicationTheme(
    themeMode: JarvisThemeMode = JarvisThemeMode.WARM_COTTON_LIGHT,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        JarvisThemeMode.WARM_COTTON_LIGHT -> false
        JarvisThemeMode.WARM_OBSIDIAN_DARK -> true
        JarvisThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }

    val palette = if (useDark) DarkJarvisClayPalette else LightJarvisClayPalette
    val colorScheme = if (useDark) JarvisWarmObsidianColorScheme else JarvisWarmCottonColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDark
            insetsController.isAppearanceLightNavigationBars = !useDark
        }
    }

    CompositionLocalProvider(LocalJarvisColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
