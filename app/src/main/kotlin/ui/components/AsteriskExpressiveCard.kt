// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import ui.theme.ExpressiveInteractionState
import ui.theme.ExpressiveShapeRole
import ui.theme.expressiveShape

@Composable
internal fun rememberExpressiveShape(
    role: ExpressiveShapeRole,
    @Suppress("UNUSED_PARAMETER") state: ExpressiveInteractionState,
): Shape = expressiveShape(role)

@Composable
internal fun AsteriskExpressiveCard(
    modifier: Modifier = Modifier,
    role: ExpressiveShapeRole = ExpressiveShapeRole.ContentCard,
    selected: Boolean = false,
    expanded: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    selectedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val interactionState = when {
        !enabled -> ExpressiveInteractionState.Disabled
        expanded -> ExpressiveInteractionState.Expanded
        selected -> ExpressiveInteractionState.Selected
        else -> ExpressiveInteractionState.Rest
    }
    val shape = rememberExpressiveShape(role, interactionState)
    val cardModifier = if (onClick == null) modifier else modifier.heightIn(min = 48.dp)
    val colors = CardDefaults.cardColors(
        containerColor = if (selected) selectedContainerColor else containerColor,
    )
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val idleOutlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val resolvedBorder = border ?: if (selected) {
        remember(primaryColor, secondaryColor) {
            BorderStroke(
                width = 1.5.dp,
                brush = Brush.linearGradient(colors = listOf(primaryColor, secondaryColor)),
            )
        }
    } else {
        remember(idleOutlineColor) {
            BorderStroke(width = 1.dp, color = idleOutlineColor)
        }
    }

    if (onClick == null) {
        Card(
            modifier = cardModifier,
            shape = shape,
            colors = colors,
            border = resolvedBorder,
            content = content,
        )
    } else {
        Card(
            onClick = onClick,
            modifier = cardModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            border = resolvedBorder,
            interactionSource = interactionSource,
            content = content,
        )
    }
}
