package com.lala360.app

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Lala360 Design System 1.0 — color tokens.
 * Extracted from the existing UI; this centralizes the palette without redesigning screens.
 */
internal object LalaDesignTokens {
    // Dark theme
    val darkPrimary = Color(0xFF65E5EF)
    val darkOnPrimary = Color(0xFF00363D)
    val darkSecondary = Color(0xFFB9A4FF)
    val darkOnSecondary = Color(0xFF24134F)
    val darkTertiary = Color(0xFF8DECF3)
    val darkBackground = Color(0xFF0B0916)
    val darkSurface = Color(0xFF141126)
    val darkSurfaceVariant = Color(0xFF211C38)
    val darkSecondaryContainer = Color(0xFF30264F)
    val darkOnSurface = Color(0xFFF4F0FF)
    val darkOnSurfaceVariant = Color(0xFFC4BCD9)
    val darkOutline = Color(0xFF655B80)

    // Light theme
    val lightPrimary = Color(0xFF006874)
    val lightSecondary = Color(0xFF6250A4)
    val lightTertiary = Color(0xFF006A73)
    val lightBackground = Color(0xFFF8F6FC)
    val lightSurface = Color(0xFFFFFBFF)
    val lightSurfaceVariant = Color(0xFFECE7F3)
    val lightSecondaryContainer = Color(0xFFE9DFFF)
    val lightOnSurface = Color(0xFF1C1B22)
    val lightOnSurfaceVariant = Color(0xFF494653)
    val lightOutline = Color(0xFF797583)

    // Existing brand and Orb gradients
    val brandCyan = Color(0xFF20D9E8)
    val brandViolet = Color(0xFF8B5CF6)
    val brandDeepViolet = Color(0xFF4C3C91)
    val brandInk = Color(0xFF090817)
    val orbInnerViolet = Color(0xFF211A40)
    val orbInnerTeal = Color(0xFF102B39)
    val orbCore = Color(0xFFE9FCFF)
    val orbGlowCyan = Color(0x8065E5EF)
    val orbGlowViolet = Color(0x408B5CF6)

    fun colorScheme(darkTheme: Boolean): ColorScheme =
        if (darkTheme) {
            darkColorScheme(
                primary = darkPrimary,
                onPrimary = darkOnPrimary,
                secondary = darkSecondary,
                onSecondary = darkOnSecondary,
                tertiary = darkTertiary,
                background = darkBackground,
                surface = darkSurface,
                surfaceVariant = darkSurfaceVariant,
                secondaryContainer = darkSecondaryContainer,
                onSurface = darkOnSurface,
                onSurfaceVariant = darkOnSurfaceVariant,
                outline = darkOutline
            )
        } else {
            lightColorScheme(
                primary = lightPrimary,
                onPrimary = Color.White,
                secondary = lightSecondary,
                onSecondary = Color.White,
                tertiary = lightTertiary,
                background = lightBackground,
                surface = lightSurface,
                surfaceVariant = lightSurfaceVariant,
                secondaryContainer = lightSecondaryContainer,
                onSurface = lightOnSurface,
                onSurfaceVariant = lightOnSurfaceVariant,
                outline = lightOutline
            )
        }
}
