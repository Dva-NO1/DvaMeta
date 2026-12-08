// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.mihomo

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.AppRouteEntry
import app.R
import coil3.compose.AsyncImage
import engine.mihomo.AppRouteAvailability
import engine.mihomo.AppRouteCompileDiagnostic
import engine.mihomo.AppRouteInvalidReason
import engine.mihomo.AppRouteRuntimeWarning
import engine.mihomo.AppRouteUnavailableReason
import engine.mihomo.MihomoAppRouteBuiltInTargets
import engine.mihomo.MihomoAppRouteCatalog
import engine.mihomo.MihomoAppRoutePolicyOptions
import engine.mihomo.MihomoAppRouteProfileCatalog
import engine.proxy.ProfileApplyFailure
import engine.proxy.ProfileApplyFailureNotice
import features.proxy.app.model.ProxyAppIconRequest
import system.ANDROID_APP_ICON_SIZE_DP
import ui.components.AsteriskChipTone
import ui.components.AsteriskInfoChip
import ui.components.AsteriskPageCard
import ui.components.AsteriskTonalButton
import ui.icons.AsteriskIcons as Icons
import ui.theme.AsteriskMotion
import ui.theme.AsteriskShapeTokens
import ui.theme.DvaMicroMissilesRouteIcon
import ui.theme.LocalReduceMotion

private const val DisabledAppRouteAlpha = 0.55f
private const val DisabledAppIconAlpha = 0.42f
private val DisabledIconColorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

internal sealed interface AppRoutePolicyLoadState {
    data object Loading : AppRoutePolicyLoadState
    data class EmptySource(
        val catalog: MihomoAppRouteCatalog = MihomoAppRouteCatalog(),
    ) : AppRoutePolicyLoadState
    data object InvalidYaml : AppRoutePolicyLoadState
    data class Ready(
        val options: MihomoAppRoutePolicyOptions,
        val catalog: MihomoAppRouteCatalog = MihomoAppRouteCatalog(
            profiles = listOf(
                MihomoAppRouteProfileCatalog(
                    profileId = 0,
                    profileName = "",
                    isCurrentProfile = true,
                    policyGroups = options.policyGroupInfos,
                    proxyNodes = options.proxyNodeInfos,
                ),
            ),
            builtInTargets = options.builtInTargets,
            profileFindProcessModeOff = options.profileFindProcessModeOff,
        ),
    ) : AppRoutePolicyLoadState
}

internal val AppRoutePolicyLoadState.selectableCatalog: MihomoAppRouteCatalog?
    get() = when (this) {
        is AppRoutePolicyLoadState.Ready -> catalog
        is AppRoutePolicyLoadState.EmptySource -> catalog
        AppRoutePolicyLoadState.Loading, AppRoutePolicyLoadState.InvalidYaml -> null
    }

internal val AppRoutePolicyLoadState.catalogForValidation: MihomoAppRouteCatalog?
    get() = (this as? AppRoutePolicyLoadState.Ready)?.catalog

internal val AppRoutePolicyLoadState.profileFindProcessModeOff: Boolean
    get() = (this as? AppRoutePolicyLoadState.Ready)?.options?.profileFindProcessModeOff == true

internal fun formatAppRouteTargetLabel(
    entry: AppRouteEntry,
    currentProfileId: Int?,
    profileNamesById: Map<Int, String>,
): String {
    val target = entry.targetPolicy.trim()
    val extProfileId = entry.targetProfileId?.takeIf {
        it != currentProfileId && target !in MihomoAppRouteBuiltInTargets
    } ?: return target
    val profileName = profileNamesById[extProfileId]?.trim()?.takeIf(String::isNotEmpty)
        ?: entry.targetProfileName.trim()
    return if (profileName.isNotEmpty()) "$profileName · $target" else target
}

private enum class AppIconLoadState {
    Loading,
    Loaded,
    Failed,
}

/**
 * Loads an Android app icon via Coil 3's [ProxyAppIconRequest] fetcher, framed identically to
 * `ProxyAppListComponents` / `ConnectionsPage` (`44.dp`, `SmallContainer` `16.dp` radius, tonal
 * backing, and smooth grayscale desaturation when disabled or uninstalled).
 */
@Composable
internal fun MihomoAppRouteIcon(
    packageName: String,
    contentDescription: String?,
    iconSizePx: Int,
    modifier: Modifier = Modifier,
    installed: Boolean? = null,
    isSystem: Boolean = false,
    enabled: Boolean = true,
    animateStateChanges: Boolean = false,
) {
    var loadState by remember(packageName) { mutableStateOf(AppIconLoadState.Loading) }
    val showFallbackOnly = installed == false || packageName.isBlank() || loadState == AppIconLoadState.Failed
    val visuallyEnabled = enabled && installed != false

    val targetBackgroundColor = when {
        !visuallyEnabled || showFallbackOnly -> MaterialTheme.colorScheme.surfaceContainerHighest
        isSystem -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val targetIconAlpha = if (visuallyEnabled) 1f else DisabledAppIconAlpha
    val backgroundColor = if (animateStateChanges) {
        animateColorAsState(
            targetValue = targetBackgroundColor,
            animationSpec = AsteriskMotion.effects(),
            label = "app-route-icon-bg",
        ).value
    } else {
        targetBackgroundColor
    }
    val iconAlpha = if (animateStateChanges) {
        animateFloatAsState(
            targetValue = targetIconAlpha,
            animationSpec = AsteriskMotion.effects(),
            label = "app-route-icon-alpha",
        ).value
    } else {
        targetIconAlpha
    }
    val iconColorFilter = if (visuallyEnabled) null else DisabledIconColorFilter

    Box(
        modifier = modifier
            .size(ANDROID_APP_ICON_SIZE_DP.dp)
            .clip(AsteriskShapeTokens.SmallContainer)
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        if (showFallbackOnly || loadState == AppIconLoadState.Loading) {
            Icon(
                imageVector = Icons.Rounded.Apps,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (showFallbackOnly) 0.85f else 0.45f,
                ),
                modifier = Modifier.size(22.dp),
            )
        }
        if (!showFallbackOnly) {
            AsyncImage(
                model = ProxyAppIconRequest(packageName = packageName, sizePx = iconSizePx),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                colorFilter = iconColorFilter,
                onSuccess = { loadState = AppIconLoadState.Loaded },
                onError = { loadState = AppIconLoadState.Failed },
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (iconAlpha < 1f) Modifier.graphicsLayer { alpha = iconAlpha }
                        else Modifier,
                    ),
            )
        }
    }
}

@Composable
internal fun AppRouteAvailabilityBanners(
    availability: AppRouteAvailability,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!availability.enabled) {
            val (titleRes, messageRes, icon) = when (availability.unavailableReason) {
                AppRouteUnavailableReason.RawConfigMode -> Triple(
                    R.string.mihomo_app_routing_unavailable_raw_title,
                    R.string.mihomo_app_routing_unavailable_raw_message,
                    Icons.Rounded.Lock,
                )
                AppRouteUnavailableReason.CoreRunModeUnsupported -> Triple(
                    R.string.mihomo_app_routing_unavailable_run_mode_title,
                    R.string.mihomo_app_routing_unavailable_run_mode_message,
                    Icons.Rounded.Warning,
                )
                AppRouteUnavailableReason.ProcessMatchingUnavailableInMode, null -> Triple(
                    R.string.mihomo_app_routing_unavailable_process_title,
                    R.string.mihomo_app_routing_unavailable_process_message,
                    Icons.Rounded.Warning,
                )
            }
            AppRouteStatusBanner(
                icon = icon,
                title = stringResource(titleRes),
                message = stringResource(messageRes),
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        availability.warnings.forEach { warning ->
            val messageRes = when (warning) {
                AppRouteRuntimeWarning.FindProcessModeOff -> R.string.mihomo_app_routing_warning_find_process_off
                AppRouteRuntimeWarning.NonRuleRoutingMode -> R.string.mihomo_app_routing_warning_non_rule_mode
            }
            AppRouteStatusBanner(
                icon = Icons.Rounded.Warning,
                title = null,
                message = stringResource(messageRes),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
internal fun AppRouteSourceBanner(
    policyLoadState: AppRoutePolicyLoadState,
    modifier: Modifier = Modifier,
) {
    when (policyLoadState) {
        is AppRoutePolicyLoadState.EmptySource -> AppRouteStatusBanner(
            icon = Icons.Rounded.Info,
            title = null,
            message = stringResource(R.string.mihomo_app_routing_source_empty),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = modifier,
        )
        AppRoutePolicyLoadState.InvalidYaml -> AppRouteStatusBanner(
            icon = Icons.Rounded.Warning,
            title = null,
            message = stringResource(R.string.mihomo_app_routing_source_invalid),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = modifier,
        )
        AppRoutePolicyLoadState.Loading, is AppRoutePolicyLoadState.Ready -> Unit
    }
}

@Composable
internal fun AppRouteInvalidEntriesBanner(
    invalidCount: Int,
    modifier: Modifier = Modifier,
) {
    if (invalidCount <= 0) return
    AppRouteStatusBanner(
        icon = Icons.Rounded.Warning,
        title = null,
        message = pluralStringResource(
            R.plurals.mihomo_app_routing_preview_skipped,
            invalidCount,
            invalidCount,
        ),
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = modifier,
    )
}

@Composable
internal fun AppRouteApplyFailureBanner(
    notice: ProfileApplyFailureNotice,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = when (notice.failure) {
        ProfileApplyFailure.NotPrepared -> stringResource(R.string.proxy_service_apply_not_prepared, notice.detail)
        ProfileApplyFailure.Rejected -> stringResource(R.string.proxy_service_apply_rejected, notice.detail)
        ProfileApplyFailure.Unconfirmed -> stringResource(R.string.proxy_service_apply_unconfirmed)
        ProfileApplyFailure.RuntimeFileNotSaved -> stringResource(R.string.proxy_service_apply_file_not_saved)
    }
    AppRouteStatusBanner(
        icon = Icons.Rounded.Warning,
        title = null,
        message = message,
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        onDismiss = onDismiss,
        modifier = modifier,
    )
}

@Composable
internal fun AppRouteStatusBanner(
    icon: ImageVector,
    title: String?,
    message: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AsteriskShapeTokens.InnerContainer,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(
                start = 16.dp,
                top = 12.dp,
                end = if (onDismiss != null) 4.dp else 16.dp,
                bottom = 12.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.padding(top = 2.dp).size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AppRoutePolicyPill(
    text: String,
    icon: ImageVector,
    tone: AsteriskChipTone,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    onClick: (() -> Unit)? = null,
) {
    val containerColor = when (tone) {
        AsteriskChipTone.Neutral -> MaterialTheme.colorScheme.surfaceContainerHighest
        AsteriskChipTone.Primary -> MaterialTheme.colorScheme.primaryContainer
        AsteriskChipTone.Secondary -> MaterialTheme.colorScheme.secondaryContainer
        AsteriskChipTone.Tertiary -> MaterialTheme.colorScheme.tertiaryContainer
        AsteriskChipTone.Error -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (tone) {
        AsteriskChipTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
        AsteriskChipTone.Primary -> MaterialTheme.colorScheme.onPrimaryContainer
        AsteriskChipTone.Secondary -> MaterialTheme.colorScheme.onSecondaryContainer
        AsteriskChipTone.Tertiary -> MaterialTheme.colorScheme.onTertiaryContainer
        AsteriskChipTone.Error -> MaterialTheme.colorScheme.onErrorContainer
    }
    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (onClick != null) {
        // The enclosing AppRouteCard already provides a >=48dp touch target for onEdit,
        // so suppress M3's 48dp minimum-size inflation to keep FlowRow spacing crisp.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
            Surface(
                onClick = onClick,
                modifier = modifier.heightIn(min = 26.dp),
                shape = AsteriskShapeTokens.Pill,
                color = containerColor,
                contentColor = contentColor,
                border = border,
                content = pillContent,
            )
        }
    } else {
        Surface(
            modifier = modifier.heightIn(min = 26.dp),
            shape = AsteriskShapeTokens.Pill,
            color = containerColor,
            contentColor = contentColor,
            border = border,
            content = pillContent,
        )
    }
}

/**
 * Compact, directly clickable M3 Expressive tonal pill used across META top-level screens
 * (Proxies top bar and selected Profile card) for 1-tap entry to App Routing.
 */
@Composable
internal fun AppRouteShortcutPill(
    activeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rawMode: Boolean = false,
    showChevron: Boolean = false,
) {
    val label = if (!rawMode && activeCount > 0) {
        stringResource(R.string.mihomo_app_routing_shortcut_count, activeCount)
    } else {
        stringResource(R.string.mihomo_app_routing_title)
    }
    val containerColor = when {
        rawMode -> MaterialTheme.colorScheme.surfaceContainerHighest
        activeCount > 0 -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        rawMode -> MaterialTheme.colorScheme.onSurfaceVariant
        activeCount > 0 -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 34.dp),
        shape = AsteriskShapeTokens.SmallContainer,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(
                start = 10.dp,
                end = if (showChevron) 6.dp else 10.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = DvaMicroMissilesRouteIcon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showChevron) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppRouteCard(
    entry: AppRouteEntry,
    displayLabel: String,
    installed: Boolean?,
    isSystem: Boolean,
    targetDisplayText: String,
    policyGroupType: String?,
    isProxyNode: Boolean,
    currentNode: String?,
    diagnostic: AppRouteCompileDiagnostic?,
    profileNamesById: Map<Int, String>,
    highlighted: Boolean,
    highlightPulseKey: Int,
    controlsEnabled: Boolean,
    canDrag: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    iconSizePx: Int,
    onEdit: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onMove: (delta: Int) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val hapticFeedback = LocalHapticFeedback.current
    val reducedMotion = LocalReduceMotion.current
    val editLabel = stringResource(R.string.common_edit)
    val moveUpLabel = stringResource(R.string.mihomo_rule_move_up)
    val moveDownLabel = stringResource(R.string.mihomo_rule_move_down)
    val deleteLabel = stringResource(R.string.common_delete)

    val isError = diagnostic != null
    val highlightScale: Float
    val containerColor: Color
    val border: BorderStroke?
    if (highlighted) {
        val highlightPulse = remember { Animatable(0f) }
        LaunchedEffect(highlightPulseKey, reducedMotion) {
            if (reducedMotion) {
                highlightPulse.snapTo(1f)
            } else {
                highlightPulse.snapTo(0.4f)
                highlightPulse.animateTo(1f, tween(durationMillis = 260))
                highlightPulse.animateTo(0.55f, tween(durationMillis = 320))
                highlightPulse.animateTo(1f, tween(durationMillis = 280))
                highlightPulse.animateTo(0.75f, tween(durationMillis = 420))
            }
        }
        highlightScale = animateFloatAsState(
            targetValue = if (!reducedMotion) 1.012f else 1f,
            animationSpec = AsteriskMotion.fastSpatial(),
            label = "app-route-card-highlight-scale",
        ).value
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(
            alpha = 0.22f + 0.22f * highlightPulse.value,
        )
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        highlightScale = 1f
        containerColor = if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
        border = if (isError) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
        } else {
            null
        }
    }

    Card(
        onClick = onEdit,
        enabled = controlsEnabled,
        shape = AsteriskShapeTokens.InnerContainer,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            disabledContainerColor = containerColor.copy(alpha = 0.72f),
        ),
        border = border,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (highlightScale != 1f) {
                    Modifier.graphicsLayer {
                        scaleX = highlightScale
                        scaleY = highlightScale
                    }
                } else {
                    Modifier
                },
            )
            .semantics {
                if (controlsEnabled) {
                    customActions = buildList {
                        add(CustomAccessibilityAction(editLabel) { onEdit(); true })
                        if (canMoveUp) add(CustomAccessibilityAction(moveUpLabel) { onMove(-1); true })
                        if (canMoveDown) add(CustomAccessibilityAction(moveDownLabel) { onMove(1); true })
                        add(CustomAccessibilityAction(deleteLabel) { onDelete(); true })
                    }
                }
            },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 6.dp,
                        top = 12.dp,
                        end = 4.dp,
                        bottom = if (diagnostic != null) 8.dp else 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(26.dp)
                        .heightIn(min = 44.dp)
                        .then(dragHandleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragIndicator,
                        contentDescription = if (canDrag) {
                            stringResource(R.string.mihomo_app_routing_drag_handle)
                        } else {
                            null
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                            alpha = when {
                                !controlsEnabled -> 0.2f
                                canDrag -> 0.58f
                                else -> 0.34f
                            },
                        ),
                        modifier = Modifier.size(18.dp),
                    )
                }
                MihomoAppRouteIcon(
                    packageName = entry.packageName,
                    contentDescription = null,
                    iconSizePx = iconSizePx,
                    installed = installed,
                    isSystem = isSystem,
                    enabled = entry.enabled && controlsEnabled,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp, end = 6.dp)
                        .alpha(if (entry.enabled && controlsEnabled) 1f else DisabledAppRouteAlpha),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.packageName.isNotBlank() && displayLabel != entry.packageName) {
                        Text(
                            text = entry.packageName,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (entry.targetPolicy.isNotBlank()) {
                            AppRoutePolicyPill(
                                text = targetDisplayText.ifBlank { entry.targetPolicy },
                                icon = policyTargetIcon(
                                    targetPolicy = entry.targetPolicy,
                                    groupType = policyGroupType,
                                    isProxyNode = isProxyNode,
                                    isError = isError,
                                ),
                                tone = if (isError) AsteriskChipTone.Error else policyChipTone(entry.targetPolicy),
                                border = if (highlighted && !isError) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                                } else {
                                    null
                                },
                                onClick = if (controlsEnabled) onEdit else null,
                            )
                        }
                        if (
                            !isError &&
                            !currentNode.isNullOrBlank() &&
                            currentNode != entry.targetPolicy
                        ) {
                            AsteriskInfoChip(
                                text = "→ $currentNode",
                                tone = AsteriskChipTone.Neutral,
                            )
                        }
                        if (installed == false) {
                            AsteriskInfoChip(
                                text = stringResource(R.string.mihomo_app_routing_uninstalled),
                                tone = AsteriskChipTone.Neutral,
                            )
                        }
                        if (highlighted) {
                            Surface(
                                modifier = Modifier.heightIn(min = 24.dp),
                                shape = AsteriskShapeTokens.Pill,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.mihomo_app_routing_located_chip),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (entry.remark.isNotBlank()) {
                        Row(
                            modifier = Modifier.padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = entry.remark,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Switch(
                    checked = entry.enabled,
                    onCheckedChange = { nextEnabled ->
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                        onEnabledChange(nextEnabled)
                    },
                    enabled = controlsEnabled,
                )
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        enabled = controlsEnabled,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.mihomo_app_routing_actions),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(editLabel) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(moveUpLabel) },
                            leadingIcon = { Icon(Icons.Rounded.ArrowUpward, contentDescription = null) },
                            enabled = canMoveUp,
                            onClick = {
                                menuExpanded = false
                                onMove(-1)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(moveDownLabel) },
                            leadingIcon = { Icon(Icons.Rounded.ArrowDownward, contentDescription = null) },
                            enabled = canMoveDown,
                            onClick = {
                                menuExpanded = false
                                onMove(1)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(deleteLabel) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
            if (diagnostic != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    shape = AsteriskShapeTokens.ExtraSmallContainer,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = diagnostic.localizedReason(profileNamesById),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (controlsEnabled) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppRouteEmptyState(
    addEnabled: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsteriskPageCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = AsteriskShapeTokens.SmallContainer,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.mihomo_app_routing_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.mihomo_app_routing_empty_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AsteriskTonalButton(
                    text = stringResource(R.string.mihomo_app_routing_add),
                    icon = Icons.Rounded.Add,
                    enabled = addEnabled,
                    onClick = onAdd,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(top = 4.dp),
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = AsteriskShapeTokens.ListCard,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppRouteGuideRow(
                    icon = Icons.Rounded.Apps,
                    text = stringResource(R.string.mihomo_app_routing_empty_step_pick),
                )
                AppRouteGuideRow(
                    icon = Icons.Rounded.Route,
                    text = stringResource(R.string.mihomo_app_routing_empty_step_policy),
                )
                AppRouteGuideRow(
                    icon = Icons.Rounded.Tune,
                    text = stringResource(R.string.mihomo_app_routing_empty_step_priority),
                )
            }
        }
    }
}

@Composable
private fun AppRouteGuideRow(
    icon: ImageVector,
    text: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            shape = AsteriskShapeTokens.ExtraSmallContainer,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun policyChipTone(targetPolicy: String): AsteriskChipTone = when (targetPolicy) {
    "DIRECT" -> AsteriskChipTone.Secondary
    "REJECT" -> AsteriskChipTone.Tertiary
    else -> AsteriskChipTone.Primary
}

internal fun policyTargetIcon(
    targetPolicy: String,
    groupType: String? = null,
    isProxyNode: Boolean = false,
    isError: Boolean = false,
): ImageVector {
    if (isError) return Icons.Rounded.Warning
    return when {
        targetPolicy == "DIRECT" -> Icons.AutoMirrored.Rounded.AltRoute
        targetPolicy == "REJECT" -> Icons.Rounded.Block
        isProxyNode -> Icons.Rounded.Public
        else -> policyGroupTypeIcon(groupType)
    }
}

internal fun policyGroupTypeIcon(groupType: String?): ImageVector {
    val normalized = groupType?.trim()?.lowercase()?.replace("_", "-")?.replace(" ", "-").orEmpty()
    return when (normalized) {
        "select", "selector" -> Icons.Rounded.Tune
        "url-test", "urltest" -> Icons.Rounded.Speed
        "fallback" -> Icons.Rounded.SwapHoriz
        "load-balance", "loadbalance" -> Icons.Rounded.Hub
        else -> Icons.Rounded.Route
    }
}

@Composable
internal fun AppRouteCompileDiagnostic.localizedReason(
    profileNamesById: Map<Int, String> = emptyMap(),
): String = when (reason) {
    AppRouteInvalidReason.MissingSourceProfile -> {
        val profileName = targetProfileId?.let { profileNamesById[it]?.trim()?.takeIf(String::isNotEmpty) }
            ?: targetProfileName.trim()
        if (profileName.isNotEmpty()) {
            stringResource(R.string.mihomo_app_routing_error_missing_source_profile, profileName)
        } else {
            stringResource(R.string.mihomo_app_routing_error_missing_source_profile_unnamed)
        }
    }
    AppRouteInvalidReason.MissingPolicyGroup -> {
        val profileName = targetProfileId?.let { id ->
            profileNamesById[id]?.trim()?.takeIf(String::isNotEmpty) ?: targetProfileName.trim()
        }.orEmpty()
        if (targetProfileId != null && profileName.isNotEmpty()) {
            stringResource(R.string.mihomo_app_routing_error_missing_policy_in_profile, targetPolicy, profileName)
        } else {
            stringResource(R.string.mihomo_app_routing_error_missing_policy, targetPolicy)
        }
    }
    AppRouteInvalidReason.DuplicatePackage ->
        stringResource(R.string.mihomo_app_routing_error_duplicate_package)
    AppRouteInvalidReason.InvalidPackageName ->
        stringResource(R.string.mihomo_app_routing_error_invalid_package)
    AppRouteInvalidReason.BlankTargetPolicy ->
        stringResource(R.string.mihomo_app_routing_error_blank_policy)
}
