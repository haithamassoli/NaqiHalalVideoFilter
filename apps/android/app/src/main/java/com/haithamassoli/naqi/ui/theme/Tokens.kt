package com.haithamassoli.naqi.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Brand tokens beyond the Material3 roles.
 *
 * Spacing sits on an 8dp grid (4dp only for the tightest pairings, like an icon beside its label):
 * 16dp screen gutters and card insets, 24dp between sections. Two corner radii: [shapeCard] for a card
 * of mixed content (the same 16dp a segmented list gives its outer corners), [shapePill] for things that
 * are round by nature. Buttons and list rows take their Material 3 Expressive shapes from the library
 * instead, because a fixed shape would switch off their press morph.
 */
object NaqiTokens {
    val space1 = 4.dp
    val space2 = 8.dp
    val space3 = 12.dp
    val space4 = 16.dp
    val space5 = 24.dp
    val space6 = 32.dp
    val space7 = 48.dp

    /** Screen gutter: the same 16dp a card insets its own rows by, so text lines up down the page. */
    val gutter = space4

    /** Gap between two sections of a screen. */
    val sectionGap = space5

    /** Rows that hold a control are at least this tall: a 48dp target plus breathing room. */
    val rowMinHeight = 56.dp

    val shapeCard = RoundedCornerShape(16.dp)
    val shapePill = RoundedCornerShape(999.dp)

    /** Critically damped: state changes settle without overshoot, which suits a calm, minimal UI. */
    fun <T> calmSpring() =
        spring<T>(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy)
}
