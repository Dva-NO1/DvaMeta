// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.R
import ui.theme.DvaPalette
import ui.theme.ExpressiveInteractionState
import ui.theme.FocusDensity
import ui.theme.dvaMekaHeroDecoration
import ui.theme.focusShapeRole

private const val PrimaryActionStackFontScale = 1.3f

@Composable
private fun RowScope.FocusTitleAndSummary(
    title: String,
    summary: String?,
    contentColor: Color,
    summaryStyle: TextStyle,
    summaryContentDescription: String? = null,
) {
    Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (summary != null) {
            Text(
                text = summary,
                modifier = if (summaryContentDescription != null) {
                    Modifier.semantics { contentDescription = summaryContentDescription }
                } else {
                    Modifier
                },
                style = summaryStyle,
                color = contentColor.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DvaHeroPilotBadge(
    stateIcon: ImageVector?,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier.size(46.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.dva_avatar),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .border(
                    width = 2.dp,
                    brush = DvaPalette.AvatarRingBrush,
                    shape = CircleShape,
                ),
        )
        if (stateIcon != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(contentColor, CircleShape)
                    .border(1.5.dp, containerColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = stateIcon,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = containerColor,
                )
            }
        }
    }
}

@Composable
internal fun AsteriskFocusSurface(
    title: String,
    modifier: Modifier = Modifier,
    density: FocusDensity = FocusDensity.Medium,
    summary: String? = null,
    summaryStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    summaryContentDescription: String? = null,
    stateIcon: ImageVector? = null,
    shapeOverride: Shape? = null,
    primaryAction: (@Composable BoxScope.() -> Unit)? = null,
    forcePrimaryActionStacked: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val shape = shapeOverride ?: rememberExpressiveShape(
        role = focusShapeRole(density),
        state = ExpressiveInteractionState.Rest,
    )
    val stackPrimaryAction = forcePrimaryActionStacked ||
        LocalDensity.current.fontScale >= PrimaryActionStackFontScale
    val horizontalPadding = when (density) {
        FocusDensity.Large -> 20.dp
        FocusDensity.Medium -> 20.dp
        FocusDensity.Compact -> 16.dp
    }
    // Tighter top/bottom padding leaves room for the runtime line under the
    // status title without growing the card.
    val verticalPadding = when (density) {
        FocusDensity.Large -> 12.dp
        FocusDensity.Medium -> 16.dp
        FocusDensity.Compact -> 12.dp
    }
    val heroAccentHighlight = lerp(contentColor, Color.White, 0.45f)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = contentColor.copy(alpha = 0.20f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dvaMekaHeroDecoration(
                    accentStart = heroAccentHighlight,
                    accentEnd = DvaPalette.MekaHoloCyan,
                    contentColor = contentColor,
                    showWatermark = density == FocusDensity.Large,
                )
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                // Center-aligned: the trailing action is a single chip, so
                // its center matches the state icon's center regardless of
                // how many lines the title column has.
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (density == FocusDensity.Large) {
                    DvaHeroPilotBadge(
                        stateIcon = stateIcon,
                        containerColor = containerColor,
                        contentColor = contentColor,
                    )
                } else if (stateIcon != null) {
                    Icon(
                        imageVector = stateIcon,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = contentColor,
                    )
                }
                FocusTitleAndSummary(
                    title = title,
                    summary = summary,
                    contentColor = contentColor,
                    summaryStyle = summaryStyle,
                    summaryContentDescription = summaryContentDescription,
                )
                if (!stackPrimaryAction && primaryAction != null) {
                    Box(content = primaryAction)
                }
            }
            if (stackPrimaryAction && primaryAction != null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterEnd,
                    content = primaryAction,
                )
            }
        }
    }
}
