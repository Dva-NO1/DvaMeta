// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ui.theme.AsteriskShapeTokens
import ui.theme.dvaTopBeam
import dev.chrisbanes.haze.HazeState
import ui.DialogSystemBarAppearance
import ui.theme.AsteriskMotion

internal val LocalChromeBackdrop = compositionLocalOf<HazeState?> { null }
internal val LocalTopBarContent = compositionLocalOf { false }

private const val TopBarSurfaceAlpha = 0.96f
private const val FloatingChromeSurfaceAlpha = 0.94f
private const val TopBarBorderAlpha = 0.28f
private const val FloatingChromeBorderAlpha = 0.35f

/**
 * Shared page scaffold with crisp tonal top bar chrome and zero real-time blur or offscreen
 * compositing passes. [backdrop] is retained as a no-op parameter for caller compatibility.
 */
@Composable
internal fun AsteriskScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    @Suppress("UNUSED_PARAMETER") backdrop: HazeState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    DialogSystemBarAppearance()
    val topBarContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = TopBarSurfaceAlpha)
    val topBarBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = TopBarBorderAlpha)
    Scaffold(
        modifier = modifier,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(topBarContainerColor)
                    .drawBehind {
                        if (size.height <= 0f) return@drawBehind
                        val strokePx = 0.5.dp.toPx()
                        drawLine(
                            color = topBarBorderColor,
                            start = Offset(0f, size.height - strokePx / 2f),
                            end = Offset(size.width, size.height - strokePx / 2f),
                            strokeWidth = strokePx,
                        )
                    },
            ) {
                CompositionLocalProvider(LocalTopBarContent provides true) {
                    topBar()
                }
            }
        },
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        containerColor = containerColor,
        contentColor = contentColor,
        contentWindowInsets = contentWindowInsets,
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize()) {
            content(padding)
        }
    }
}

@Composable
internal fun AsteriskTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
    centerTitle: Boolean = false,
) {
    val colors = TopAppBarDefaults.topAppBarColors(
        containerColor = Color.Transparent,
        scrolledContainerColor = Color.Transparent,
    )
    if (centerTitle) {
        CenterAlignedTopAppBar(
            title = title,
            modifier = modifier,
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
            colors = colors,
        )
    } else {
        TopAppBar(
            title = title,
            modifier = modifier,
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
            colors = colors,
        )
    }
}

/** Crisp tonal surface background for floating controls without GPU blur passes. */
@Composable
internal fun Modifier.chromeBackground(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tintOpacity: Float = FloatingChromeSurfaceAlpha,
): Modifier = background(containerColor.copy(alpha = tintOpacity))

/** The shared floating surface: tonal elevation, crisp container fill, and hairline border. */
@Composable
internal fun Modifier.floatingChrome(shape: Shape = CircleShape): Modifier {
    val colors = MaterialTheme.colorScheme
    return shadow(
        elevation = 4.dp,
        shape = shape,
        ambientColor = colors.scrim.copy(alpha = 0.16f),
        spotColor = colors.scrim.copy(alpha = 0.22f),
    )
        .clip(shape)
        .background(colors.surfaceContainerHigh.copy(alpha = FloatingChromeSurfaceAlpha))
        .border(0.75.dp, colors.outlineVariant.copy(alpha = FloatingChromeBorderAlpha), shape)
}

/** Apply behind action content so its icon and progress remain sharp. */
@Composable
internal fun Modifier.floatingActionChrome(selected: Boolean, shape: Shape = CircleShape): Modifier {
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.surfaceContainerHigh.copy(alpha = FloatingChromeSurfaceAlpha),
        animationSpec = AsteriskMotion.effects(),
        label = "floating-action-container-color",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else colors.outlineVariant.copy(alpha = FloatingChromeBorderAlpha),
        animationSpec = AsteriskMotion.effects(),
        label = "floating-action-border-color",
    )
    return shadow(
        elevation = 4.dp,
        shape = shape,
        ambientColor = colors.scrim.copy(alpha = 0.16f),
        spotColor = colors.scrim.copy(alpha = 0.22f),
    )
        .clip(shape)
        .background(containerColor)
        .border(0.75.dp, borderColor, shape)
}

@Composable
internal fun floatingActionContentColor(selected: Boolean): Color {
    val color by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = AsteriskMotion.effects(),
        label = "floating-action-content-color",
    )
    return color
}

@Composable
private fun floatingNavigationContentColor(selected: Boolean): Color {
    val color by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = AsteriskMotion.fastEffects(),
        label = "navigation-item-color",
    )
    return color
}

@Composable
internal fun AsteriskFloatingNavigationAction(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val contentColor = floatingActionContentColor(selected)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(64.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize().floatingActionChrome(selected),
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(CircleShape)
                .asteriskNavigationSelection(selected)
                .indication(interactionSource, ripple()),
        )
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)
        }
    }
}

@Composable
internal fun AsteriskFloatingNavigationBar(
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Box(Modifier.matchParentSize().floatingChrome())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
            trailingAction?.invoke()
        }
    }
}

@Composable
internal fun RowScope.AsteriskFloatingNavigationItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
) {
    val contentColor = floatingNavigationContentColor(selected)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .weight(1f)
            .asteriskNavigationSelection(selected)
            .selectable(
                selected = selected,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        // Clip only the pressed feedback; large labels must not be cut by the pill curve.
        Box(
            Modifier
                .matchParentSize()
                .clip(CircleShape)
                .indication(interactionSource, ripple()),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = contentColor,
            )
            Text(
                text = label,
                color = contentColor,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal val TopBarBottomSpacing = 4.dp

/**
 * Full-width docked MEKA console navigation bar for DvaMeta:
 * flush edge-to-edge dock with a zero-alloc pink-cyan-lime neon top hairline beam,
 * top glowing tab indicator, and angular chamfered active icon capsule.
 */
@Composable
internal fun DvaBottomDock(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer)
            .dvaTopBeam(
                primaryColor = colors.primary,
                secondaryColor = colors.secondary,
                thickness = 1.5.dp,
            )
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
internal fun RowScope.DvaBottomDockItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    badgeCount: Int = 0,
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = floatingNavigationContentColor(selected)
    val interactionSource = remember { MutableInteractionSource() }
    val indicatorBrush = remember(colors.primary, colors.secondary) {
        Brush.horizontalGradient(listOf(colors.primary, colors.secondary))
    }

    Column(
        modifier = Modifier
            .weight(1f)
            .clip(AsteriskShapeTokens.SmallContainer)
            .selectable(
                selected = selected,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick,
            )
            .padding(top = 2.dp, bottom = 6.dp, start = 2.dp, end = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .width(26.dp)
                .height(3.dp)
                .clip(CircleShape)
                .background(if (selected) indicatorBrush else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))),
        )
        Box(
            modifier = Modifier
                .clip(AsteriskShapeTokens.SmallContainer)
                .background(
                    if (selected) colors.primaryContainer.copy(alpha = 0.80f) else Color.Transparent,
                )
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(21.dp),
                tint = if (selected) colors.onPrimaryContainer else contentColor,
            )
            if (badgeCount > 0 && !selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
        }
        Text(
            text = label,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
