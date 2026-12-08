// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.theme.LocalReduceMotion

/** Shared tint for navigation items, top-bar options and service controls. */
@Composable
internal fun asteriskPillSelectionColor(): Color {
    val colors = MaterialTheme.colorScheme
    val tintAlpha = if (colors.surface.luminance() < 0.5f) 0.20f else 0.13f
    return colors.primary.copy(alpha = tintAlpha)
}

/**
 * Fade and expand at this item's center, never travel across other destinations.
 * Renders a sleek D.Va pink-to-cyan MEKA pill gradient + crisp hairline border cached in
 * `drawWithCache` for zero per-frame allocations.
 */
@Composable
internal fun Modifier.asteriskNavigationSelection(selected: Boolean, cornerRadius: Dp? = null): Modifier {
    val reduceMotion = LocalReduceMotion.current
    val opacity = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 220),
        label = "navigation-selection-opacity",
    )
    val scale = animateFloatAsState(
        targetValue = if (selected) 1f else 0.84f,
        animationSpec = if (reduceMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.82f, stiffness = 600f)
        },
        label = "navigation-selection-scale",
    )
    val colors = MaterialTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val primary = colors.primary
    val secondary = colors.secondary

    return drawWithCache {
        val fillAlpha = if (isDark) 0.22f else 0.14f
        val borderAlpha = if (isDark) 0.52f else 0.38f
        val fillBrush = Brush.horizontalGradient(
            colors = listOf(
                primary.copy(alpha = fillAlpha),
                secondary.copy(alpha = fillAlpha * 0.85f),
            ),
        )
        val borderBrush = Brush.horizontalGradient(
            colors = listOf(
                primary.copy(alpha = borderAlpha),
                secondary.copy(alpha = borderAlpha * 0.90f),
            ),
        )
        val strokeWidthPx = 1.dp.toPx()
        val stroke = Stroke(width = strokeWidthPx)
        val baseCornerPx = cornerRadius?.toPx()

        onDrawBehind {
            val alpha = opacity.value.coerceIn(0f, 1f)
            if (alpha <= 0f) return@onDrawBehind
            val indicatorScale = scale.value
            val width = size.width * indicatorScale
            val height = size.height * indicatorScale
            val topLeft = Offset((size.width - width) / 2f, (size.height - height) / 2f)
            val pillSize = Size(width, height)
            val radius = CornerRadius(baseCornerPx?.times(indicatorScale) ?: (height / 2f))
            drawRoundRect(
                brush = fillBrush,
                topLeft = topLeft,
                size = pillSize,
                cornerRadius = radius,
                alpha = alpha,
            )
            drawRoundRect(
                brush = borderBrush,
                topLeft = Offset(topLeft.x + strokeWidthPx / 2f, topLeft.y + strokeWidthPx / 2f),
                size = Size(
                    width = (width - strokeWidthPx).coerceAtLeast(0f),
                    height = (height - strokeWidthPx).coerceAtLeast(0f),
                ),
                cornerRadius = radius,
                alpha = alpha,
                style = stroke,
            )
        }
    }
}
