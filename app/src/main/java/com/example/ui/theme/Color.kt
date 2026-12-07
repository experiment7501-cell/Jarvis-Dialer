package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// ============================================================================
// JARVIS Signature "Warm Cotton & Sculpted 3D Clay" Light Palette (Default)
// ============================================================================
val WarmCottonCanvas = Color(0xFFF6F3EE)
val WarmCottonRecessed = Color(0xFFEFEAE2)
val WarmCottonDeepWell = Color(0xFFE5DFD4)

val SculptedClaySurface = Color(0xFFFAF8F5)
val SculptedClayHighlight = Color(0xFFFFFFFF)
val SculptedClayShadow = Color(0xFFD2C9BC)
val SculptedClayBorder = Color(0xFFE8E2D8)

val JarvisTerracotta = Color(0xFFD96B43)
val JarvisTerracottaDark = Color(0xFFB8522D)
val JarvisTerracottaSoft = Color(0xFFF9E6DF)

val JarvisEmerald = Color(0xFF2E8B57)
val JarvisEmeraldDark = Color(0xFF216B41)
val JarvisEmeraldSoft = Color(0xFFE1F3E8)

val JarvisAmber = Color(0xFFE5A93C)
val JarvisAmberDark = Color(0xFFB77F1A)
val JarvisAmberSoft = Color(0xFFFDF3DF)

val WarmSlateCharcoal = Color(0xFF23211E)
val WarmUmberSecondary = Color(0xFF6B655C)
val WarmTaupeMuted = Color(0xFF9B9387)

// ============================================================================
// JARVIS Adaptive "Warm Obsidian & Sculpted 3D Clay" Dark Palette (OLED)
// ============================================================================
val WarmObsidianCanvas = Color(0xFF141210)
val WarmObsidianRecessed = Color(0xFF1A1715)
val WarmObsidianDeepWell = Color(0xFF0E0C0B)

val DarkClaySurface = Color(0xFF221E1B)
val DarkClayHighlight = Color(0xFF332E29)
val DarkClayShadow = Color(0xFF070605)
val DarkClayBorder = Color(0xFF352F29)

val DarkTerracotta = Color(0xFFE8825B)
val DarkTerracottaOnSoft = Color(0xFFFFB296)
val DarkTerracottaSoft = Color(0xFF3B241C)

val DarkEmerald = Color(0xFF43B073)
val DarkEmeraldOnSoft = Color(0xFF8BE2AE)
val DarkEmeraldSoft = Color(0xFF1A3224)

val DarkAmber = Color(0xFFF0B94D)
val DarkAmberOnSoft = Color(0xFFF8D283)
val DarkAmberSoft = Color(0xFF382D18)

val WarmIvoryPrimary = Color(0xFFF4EFE8)
val WarmStoneSecondary = Color(0xFFB7AEA2)
val WarmAshMuted = Color(0xFF8A8175)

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
    emerald = DarkEmerald,
    emeraldDark = DarkEmeraldOnSoft,
    emeraldSoft = DarkEmeraldSoft,
    amber = DarkAmber,
    amberDark = DarkAmberOnSoft,
    amberSoft = DarkAmberSoft,
    textPrimary = WarmIvoryPrimary,
    textSecondary = WarmStoneSecondary,
    textMuted = WarmAshMuted,
    onAccent = Color(0xFF141210)
)
