package com.localtruco.app.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Menu/lobby design tokens. Every spacing value is on the 8-point grid (4 for hairlines), and the menus
 * use only the four text sizes below, so screens stay consistent as they are added.
 * The table renderer has its own scale (it is sized relative to the table, not the screen).
 */
object Space {
    val xxs = 4.dp
    val xs = 8.dp
    val s = 12.dp
    val m = 16.dp
    val l = 24.dp
    val xl = 32.dp
    val xxl = 48.dp

    /** Minimum touch target (Apple HIG 44pt, Material 48dp). */
    val touch = 48.dp
    val buttonHeight = 56.dp
}

object TypeScale {
    /** Screen titles. */
    val display = 32.sp
    /** Card titles, button labels, room names. */
    val title = 20.sp
    /** Body and row labels. */
    val body = 16.sp
    /** Hints, captions, section labels. */
    val caption = 13.sp
}

/** Text on the dark felt: hierarchy through opacity, not extra colours. */
object Ink {
    val primary = Color.White
    val body = Color.White.copy(alpha = 0.82f)
    val secondary = Color.White.copy(alpha = 0.62f)
    val faint = Color.White.copy(alpha = 0.40f)
}
