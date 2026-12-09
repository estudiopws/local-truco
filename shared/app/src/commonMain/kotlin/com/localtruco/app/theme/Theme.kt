package com.localtruco.app.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Table palette: felt greens, warm wood, brass. */
object Palette {
    val FeltCenter = Color(0xFF1F6B4A)
    val FeltMid = Color(0xFF135238)
    val FeltEdge = Color(0xFF0A2E20)
    val WoodLight = Color(0xFF6B4527)
    val WoodDark = Color(0xFF3A2414)
    val Brass = Color(0xFFE8B04B)
    val BrassDim = Color(0xFFB0843A)
    val Ink = Color(0xFF0B1A13)
    val Cream = Color(0xFFFBF5E6)
    val CardEdge = Color(0xFFD9CBAA)
    val Danger = Color(0xFFE0604A)

    // Team colors: orange vs blue (safe for the common color-blindness types), each with a shape too.
    val Team0 = Color(0xFFF2A541)
    val Team1 = Color(0xFF5AB0E8)
    val TeamNeutral = Color(0xFFB8C4BC)

    // Suits: color-coded, but every suit also has a distinct glyph shape.
    val Oros = Color(0xFFD69A12)
    val Copas = Color(0xFFC23B32)
    val Espadas = Color(0xFF2F64B0)
    val Bastos = Color(0xFF2E7D3A)

    val CardBack = Color(0xFF7A1F2B)
    val CardBackDark = Color(0xFF4E1019)

    fun team(index: Int?): Color = when (index) {
        0 -> Team0
        1 -> Team1
        else -> TeamNeutral
    }
}

/** User-level visual settings. */
data class VisualSettings(val reducedMotion: Boolean = false)

val LocalVisualSettings = staticCompositionLocalOf { VisualSettings() }

private val TrucoColors = darkColorScheme(
    primary = Palette.Brass,
    onPrimary = Palette.Ink,
    primaryContainer = Color(0xFF5A4318),
    onPrimaryContainer = Color(0xFFFFE3A8),
    secondary = Color(0xFF7FC8A9),
    onSecondary = Palette.Ink,
    secondaryContainer = Color(0xFF1E4A3A),
    onSecondaryContainer = Color(0xFFCDEFE0),
    tertiary = Palette.Team1,
    background = Color(0xFF0B1F17),
    onBackground = Color(0xFFE7EFE9),
    surface = Color(0xFF12291F),
    onSurface = Color(0xFFE7EFE9),
    surfaceVariant = Color(0xFF2A2219),
    onSurfaceVariant = Color(0xFFD8CBB8),
    surfaceContainer = Color(0xFF173226),
    surfaceContainerHigh = Color(0xFF1D3A2D),
    surfaceContainerHighest = Color(0xFF244536),
    outline = Color(0xFF6E7F74),
    error = Palette.Danger,
)

@Composable
fun TrucoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TrucoColors, content = content)
}
