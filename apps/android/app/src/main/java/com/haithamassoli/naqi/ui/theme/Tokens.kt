package com.haithamassoli.naqi.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// Brand tokens beyond the Material3 roles. Expressive design tokens.
object NaqiTokens {
    // Spacing scale (4dp base)
    val space1 = 4.dp
    val space2 = 8.dp
    val space3 = 12.dp
    val space4 = 16.dp
    val space5 = 24.dp
    val space6 = 32.dp
    val space7 = 48.dp

    // M3 Expressive Shapes — soft, organic, friendly.
    val shapeCard = RoundedCornerShape(24.dp)
    val shapeButton = RoundedCornerShape(20.dp)
    val shapePill = RoundedCornerShape(999.dp)

    // M3 Expressive Spring Motion Specs
    fun <T> expressiveSpring() =
        spring<T>(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy)

    // Edge padding for the screen gutter
    val gutter = 20.dp
}

