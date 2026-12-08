package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// ============================================================================
// JARVIS Signature "Warm Cotton & Sculpted 3D Clay" Light Palette (Default)
// ============================================================================
val WarmCottonCanvas = Color(0xFFF6F2EA)
val WarmCottonRecessed = Color(0xFFFFE5D9)
val WarmCottonDeepWell = Color(0xFFEDE4D8)

val SculptedClaySurface = Color(0xFFFFFDF9)
val SculptedClayHighlight = Color(0xFFFFFFFF)
val SculptedClayShadow = Color(0xFFD5CBBF)
val SculptedClayBorder = Color(0xFFE7DFD3)

val JarvisTerracotta = Color(0xFFDF5939)
val JarvisTerracottaDark = Color(0xFFB54124)
val JarvisTerracottaSoft = Color(0xFFFFE5D9)

val JarvisTeal = Color(0xFF2F7676)
val JarvisTealDark = Color(0xFF1E5656)
val JarvisTealSoft = Color(0xFFE1F0F0)

val JarvisEmerald = Color(0xFF2E8B57)
val JarvisEmeraldDark = Color(0xFF216B41)
val JarvisEmeraldSoft = Color(0xFFE1F3E8)

val JarvisAmber = Color(0xFFE5A93C)
val JarvisAmberDark = Color(0xFFB77F1A)
val JarvisAmberSoft = Color(0xFFFDF3DF)

val WarmSlateCharcoal = Color(0xFF1F1812)
val WarmUmberSecondary = Color(0xFF6B6056)
val WarmTaupeMuted = Color(0xFF9B8F83)

// ============================================================================
// JARVIS Adaptive "Warm Obsidian & Sculpted 3D Clay" Dark Palette (OLED)
// ============================================================================
val WarmObsidianCanvas = Color(0xFF191512)
val WarmObsidianRecessed = Color(0xFF1E1916)
val WarmObsidianDeepWell = Color(0xFF120F0D)

val DarkClaySurface = Color(0xFF27211C)
val DarkClayHighlight = Color(0xFF383029)
val DarkClayShadow = Color(0xFF0A0807)
val DarkClayBorder = Color(0xFF3A322B)

val DarkTerracotta = Color(0xFFEB6F52)
val DarkTerracottaOnSoft = Color(0xFFFFB4A1)
val DarkTerracottaSoft = Color(0xFF3F231C)

val DarkTeal = Color(0xFF4CA8A8)
val DarkTealOnSoft = Color(0xFF8CE0E0)
val DarkTealSoft = Color(0xFF173434)

val DarkEmerald = Color(0xFF43B073)
val DarkEmeraldOnSoft = Color(0xFF8BE2AE)
val DarkEmeraldSoft = Color(0xFF1A3224)

val DarkAmber = Color(0xFFF0B94D)
val DarkAmberOnSoft = Color(0xFFF8D283)
val DarkAmberSoft = Color(0xFF382D18)

val WarmIvoryPrimary = Color(0xFFF5EFE8)
val WarmStoneSecondary = Color(0xFFBEB4A7)
val WarmAshMuted = Color(0xFF8E8477)

@Immutable
data class JarvisClayPalette(
    val isDark: Boolean,
    val canvas: Color,
    val recessed: Color,
    val deepWell: Color,
    val surface: Color,
    val highlight: Color,
    val shadow: Color,
    val border: Color,
    val terracotta: Color,
    val terracottaDark: Color,
    val terracottaSoft: Color,
    val teal: Color,
    val tealDark: Color,
    val tealSoft: Color,
    val emerald: Color,
    val emeraldDark: Color,
    val emeraldSoft: Color,
    val amber: Color,
    val amberDark: Color,
    val amberSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val onAccent: Color
)

val LightJarvisClayPalette = JarvisClayPalette(
    isDark = false,
    canvas = WarmCottonCanvas,
    recessed = WarmCottonRecessed,
    deepWell = WarmCottonDeepWell,
    surface = SculptedClaySurface,
    highlight = SculptedClayHighlight,
    shadow = SculptedClayShadow,
    border = SculptedClayBorder,
    terracotta = JarvisTerracotta,
    terracottaDark = JarvisTerracottaDark,
    terracottaSoft = JarvisTerracottaSoft,
    teal = JarvisTeal,
    tealDark = JarvisTealDark,
    tealSoft = JarvisTealSoft,
    emerald = JarvisEmerald,
    emeraldDark = JarvisEmeraldDark,
    emeraldSoft = JarvisEmeraldSoft,
    amber = JarvisAmber,
    amberDark = JarvisAmberDark,
    amberSoft = JarvisAmberSoft,
    textPrimary = WarmSlateCharcoal,
    textSecondary = WarmUmberSecondary,
    textMuted = WarmTaupeMuted,
    onAccent = Color(0xFFFFFFFF)
)

val DarkJarvisClayPalette = JarvisClayPalette(
    isDark = true,
    canvas = WarmObsidianCanvas,
    recessed = WarmObsidianRecessed,
    deepWell = WarmObsidianDeepWell,
    surface = DarkClaySurface,
    highlight = DarkClayHighlight,
    shadow = DarkClayShadow,
    border = DarkClayBorder,
    terracotta = DarkTerracotta,
    terracottaDark = DarkTerracottaOnSoft,
    terracottaSoft = DarkTerracottaSoft,
    teal = DarkTeal,
    tealDark = DarkTealOnSoft,
    tealSoft = DarkTealSoft,
    emerald = DarkEmerald,
    emeraldDark = DarkEmeraldOnSoft,
    emeraldSoft = DarkEmeraldSoft,
    amber = DarkAmber,
    amberDark = DarkAmberOnSoft,
    amberSoft = DarkAmberSoft,
    textPrimary = WarmIvoryPrimary,
    textSecondary = WarmStoneSecondary,
    textMuted = WarmAshMuted,
    onAccent = Color(0xFF191512)
)
