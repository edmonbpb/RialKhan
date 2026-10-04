package com.rialkhan.app.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** DESIGN_SYSTEM.md §1 — the 8dp grid, as the single source of layout dimensions. */
object Space {
    val Micro: Dp = 4.dp
    val Small: Dp = 8.dp
    val Medium: Dp = 12.dp
    val Large: Dp = 16.dp
    val XL: Dp = 20.dp
    val X2L: Dp = 24.dp
}

object Radius {
    val Small: Dp = 8.dp
    val Medium: Dp = 12.dp
    val Large: Dp = 16.dp
    val Card: Dp = 22.dp
    val CardCompact: Dp = 20.dp
}

/** TASKS.md §6.3 / DESIGN_SYSTEM.md §5 — the minimum Google accessibility touch target. */
val MinTouchTarget = 48.dp
