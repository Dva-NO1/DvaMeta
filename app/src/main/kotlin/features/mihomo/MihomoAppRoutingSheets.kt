// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.mihomo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.LocalIsWideScreen
import app.R
import engine.mihomo.AppRouteCompileResult
import engine.mihomo.MihomoAppRouteBuiltInTargets
import engine.mihomo.MihomoAppRouteCatalog
import engine.mihomo.MihomoAppRouteProfileCatalog
import engine.mihomo.runtime.MihomoProxyGroup
import java.util.Locale
import kotlinx.coroutines.delay
import system.InstalledPackageInfo
import ui.components.AsteriskCancelButton
import ui.components.AsteriskChipTone
import ui.components.AsteriskCodeCopyButton
import ui.components.AsteriskCodePreviewDialog
import ui.components.AsteriskExpansionIndicator
import ui.components.AsteriskFilterChip
import ui.components.AsteriskInfoChip
import ui.components.AsteriskModalBottomSheet
import ui.components.AsteriskSaveButton
import ui.components.AsteriskScaffold
import ui.components.AsteriskSearchField
import ui.components.AsteriskSelectionCard
import ui.components.AsteriskTonalButton
import ui.components.AsteriskTopAppBar
import ui.components.AsteriskTopBarControls
import ui.components.LocalTopBarContent
import ui.icons.AsteriskIcons as Icons
import ui.layout.CodeEditorFocusLayout
import ui.layout.LocalAdaptiveWindow
import ui.layout.avoidFold
import ui.layout.pageContentPaddingWithCutout
import ui.layout.pageListPadding
import ui.layout.pageReadableWidth
import ui.layout.rememberCodeEditorFocusState
import ui.theme.AsteriskMotion
import ui.theme.AsteriskShapeTokens

private const val AppPickerSearchDebounceMillis = 150L
private const val PolicyFilterThreshold = 8
private const val InlineProxyNodesThreshold = 5
private val AppPickerContentWidth = 840.dp
private val GroupedCardInnerRadius = 6.dp

internal data class AppRouteEditRequest(
    val session: Int,
    val existingEntryId: Int?,
    val packageName: String,
    val appLabel: String,
    val initialTargetPolicy: String,
    val initialTargetProfileId: Int? = null,
    val initialTargetProfileName: String = "",
    val initialEnabled: Boolean,
    val initialRemark: String,
)

private data class SelectedAppRouteTarget(
    val targetPolicy: String,
    val targetProfileId: Int?,
    val targetProfileName: String,
)

private fun isValidAppRouteSelection(
    target: SelectedAppRouteTarget?,
    catalog: MihomoAppRouteCatalog?,
    currentProfileId: Int?,
): Boolean {
    if (target == null || catalog == null) return false
    val policy = target.targetPolicy.trim()
    if (policy.isEmpty()) return false
    if (policy in catalog.builtInTargets) return true
    val extId = target.targetProfileId?.takeIf { it != currentProfileId }
    return if (extId == null) {
        policy in catalog.currentAvailableTargetSet
    } else {
        val ext = catalog.profilesById[extId]
        ext != null && !ext.loadFailed && ext.hasTarget(policy)
    }
}

private enum class PickerCardPosition {
    Single,
    First,
    Middle,
    Last,
}

private fun pickerCardShape(position: PickerCardPosition): Shape = when (position) {
    PickerCardPosition.Single -> AsteriskShapeTokens.ListCard
    PickerCardPosition.First -> RoundedCornerShape(
        topStart = AsteriskShapeTokens.ListCardRadius,
        topEnd = AsteriskShapeTokens.ListCardRadius,
        bottomStart = GroupedCardInnerRadius,
        bottomEnd = GroupedCardInnerRadius,
    )
    PickerCardPosition.Middle -> RoundedCornerShape(GroupedCardInnerRadius)
    PickerCardPosition.Last -> RoundedCornerShape(
        topStart = GroupedCardInnerRadius,
        topEnd = GroupedCardInnerRadius,
        bottomStart = AsteriskShapeTokens.ListCardRadius,
        bottomEnd = AsteriskShapeTokens.ListCardRadius,
    )
}

/**
 * Step 1 of the App Routing flow: picks an installed app from the non-ROOT current-user catalog.
 * Displays existing policy assignments on already-configured apps and intercepts duplicates cleanly.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MihomoAppPickerDialog(
    installedApps: List<InstalledPackageInfo>?,
    loadFailed: Boolean,
    configuredPolicyByPackageKey: Map<String, String>,
    iconSizePx: Int,
    onRetryLoad: () -> Unit,
    onSelectApp: (InstalledPackageInfo) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val isWideScreen = LocalIsWideScreen.current
    val window = LocalAdaptiveWindow.current
    val hapticFeedback = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            debouncedQuery = ""
        } else {
            delay(AppPickerSearchDebounceMillis)
            debouncedQuery = query
        }
    }

    val filteredApps = remember(installedApps, debouncedQuery, showSystemApps) {
        val list = installedApps ?: return@remember emptyList()
        val needle = debouncedQuery.trim()
        list.filter { app ->
            (showSystemApps || !app.isSystem) && (
                needle.isEmpty() ||
                    app.appLabel.contains(needle, ignoreCase = true) ||
                    app.packageName.contains(needle, ignoreCase = true)
                )
        }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        AsteriskScaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .avoidFold(window)
                .clipToBounds(),
            topBar = {
                Column {
                    AsteriskTopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.mihomo_app_routing_picker_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismissRequest) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                            }
                        },
                    )
                    AsteriskTopBarControls(
                        modifier = Modifier.pageReadableWidth(maxWidth = AppPickerContentWidth),
                    ) {
                        AsteriskSearchField(
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = stringResource(R.string.mihomo_app_routing_picker_search),
                            clearContentDescription = stringResource(R.string.common_clear),
                            highlightContainerOnFocus = false,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Keep an explicit outline on the toggle chip even inside the glass header.
                            CompositionLocalProvider(LocalTopBarContent provides false) {
                                AsteriskFilterChip(
                                    selected = showSystemApps,
                                    onClick = {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                        showSystemApps = !showSystemApps
                                    },
                                    label = stringResource(R.string.mihomo_app_routing_show_system_apps),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (showSystemApps) Icons.Rounded.Check else Icons.Rounded.Apps,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                )
                            }
                            if (installedApps != null && !loadFailed) {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.mihomo_app_routing_picker_count,
                                        filteredApps.size,
                                        filteredApps.size,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            val contentPadding = pageContentPaddingWithCutout(
                innerPadding = innerPadding,
                outerPadding = PaddingValues(),
                isWideScreen = isWideScreen,
            )
            val listPadding = pageListPadding(contentPadding, bottomExtra = 16.dp)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pageReadableWidth(maxWidth = AppPickerContentWidth)
                    .imePadding(),
            ) {
                when {
                    installedApps == null && !loadFailed -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(listPadding),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.5.dp,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.proxy_app_list_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    loadFailed -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(listPadding)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.mihomo_app_routing_picker_load_failed),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.size(12.dp))
                            AsteriskTonalButton(
                                text = stringResource(R.string.common_retry),
                                icon = Icons.Rounded.Refresh,
                                onClick = onRetryLoad,
                            )
                        }
                    }

                    filteredApps.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(listPadding)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.mihomo_app_routing_picker_empty),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    else -> {
                        val lastIndex = filteredApps.lastIndex
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = listPadding,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(
                                items = filteredApps,
                                key = { _, app -> "${app.uid}:${app.packageName}" },
                            ) { index, app ->
                                val packageKey = app.packageName.trim().lowercase(Locale.ROOT)
                                val configuredPolicy = configuredPolicyByPackageKey[packageKey]
                                val configured = configuredPolicy != null
                                val position = when {
                                    lastIndex == 0 -> PickerCardPosition.Single
                                    index == 0 -> PickerCardPosition.First
                                    index == lastIndex -> PickerCardPosition.Last
                                    else -> PickerCardPosition.Middle
                                }
                                val containerColor = when {
                                    configured -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                                    app.isSystem -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                }

                                Surface(
                                    onClick = {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                        onSelectApp(app)
                                    },
                                    shape = pickerCardShape(position),
                                    color = containerColor,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 68.dp)
                                            .padding(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        MihomoAppRouteIcon(
                                            packageName = app.packageName,
                                            contentDescription = null,
                                            iconSizePx = iconSizePx,
                                            installed = true,
                                            isSystem = app.isSystem,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = app.appLabel.ifBlank { app.packageName },
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = app.packageName,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (configured || app.isSystem) {
                                                FlowRow(
                                                    modifier = Modifier.padding(top = 4.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    if (configured) {
                                                        val policyText = configuredPolicy.orEmpty()
                                                        val chipLabel = if (policyText.isNotBlank()) {
                                                            stringResource(
                                                                R.string.mihomo_app_routing_configured_policy_chip,
                                                                policyText,
                                                            )
                                                        } else {
                                                            stringResource(R.string.mihomo_app_routing_configured_chip)
                                                        }
                                                        AppRoutePolicyPill(
                                                            text = chipLabel,
                                                            icon = policyTargetIcon(policyText),
                                                            tone = policyChipTone(policyText),
                                                        )
                                                    }
                                                    if (app.isSystem) {
                                                        AsteriskInfoChip(
                                                            text = stringResource(R.string.mihomo_app_routing_system_app_chip),
                                                            tone = AsteriskChipTone.Neutral,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Icon(
                                            imageVector = if (configured) {
                                                Icons.Rounded.MyLocation
                                            } else {
                                                Icons.AutoMirrored.Rounded.KeyboardArrowRight
                                            },
                                            contentDescription = null,
                                            tint = if (configured) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Step 2 of the App Routing flow: picks the target policy group or proxy node exclusively from
 * the edited profile, any other imported profile (cross-profile), or built-in targets
 * (DIRECT / REJECT). Free-text policy input is deliberately disallowed.
 */
@Composable
internal fun MihomoAppRouteEditSheet(
    request: AppRouteEditRequest?,
    currentProfileId: Int?,
    profileNamesById: Map<Int, String>,
    installed: Boolean?,
    isSystem: Boolean,
    policyLoadState: AppRoutePolicyLoadState,
    runtimeGroupsByName: Map<String, MihomoProxyGroup>,
    hasDuplicateEnabledForPackage: Boolean,
    iconSizePx: Int,
    onRequestChangeApp: (
        selectedPolicy: String,
        selectedProfileId: Int?,
        selectedProfileName: String,
        enabled: Boolean,
        remark: String,
    ) -> Unit,
    onConfirm: (
        targetPolicy: String,
        targetProfileId: Int?,
        targetProfileName: String,
        enabled: Boolean,
        remark: String,
    ) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var shown by remember { mutableStateOf(request) }
    if (request != null) shown = request
    val current = shown ?: return

    key(current.session, current.packageName) {
        val hapticFeedback = LocalHapticFeedback.current
        val selectableCatalog = policyLoadState.selectableCatalog
        val isNew = current.existingEntryId == null

        val initialNormalizedProfileId = current.initialTargetProfileId?.takeIf {
            it != currentProfileId && current.initialTargetPolicy.trim() !in MihomoAppRouteBuiltInTargets
        }
        val initialProfileDisplayName = if (initialNormalizedProfileId != null) {
            profileNamesById[initialNormalizedProfileId]?.trim()?.takeIf(String::isNotEmpty)
                ?: current.initialTargetProfileName.trim()
        } else {
            ""
        }
        val initialCandidate = current.initialTargetPolicy.trim().takeIf(String::isNotEmpty)?.let { policy ->
            SelectedAppRouteTarget(
                targetPolicy = policy,
                targetProfileId = initialNormalizedProfileId,
                targetProfileName = initialProfileDisplayName,
            )
        }

        var selectedTarget by remember {
            mutableStateOf(
                initialCandidate?.takeIf { isValidAppRouteSelection(it, selectableCatalog, currentProfileId) },
            )
        }
        var enabled by remember { mutableStateOf(current.initialEnabled) }
        var remark by remember { mutableStateOf(current.initialRemark) }
        var remarkExpanded by remember { mutableStateOf(current.initialRemark.isNotBlank()) }
        var policyQuery by remember { mutableStateOf("") }

        // If the aggregated catalog finished loading after the sheet opened, preserve a valid saved target.
        LaunchedEffect(selectableCatalog, currentProfileId) {
            if (selectedTarget == null && isValidAppRouteSelection(initialCandidate, selectableCatalog, currentProfileId)) {
                selectedTarget = initialCandidate
            } else if (selectedTarget != null && !isValidAppRouteSelection(selectedTarget, selectableCatalog, currentProfileId)) {
                selectedTarget = null
            }
        }

        val initialTargetInvalid = !isNew &&
            initialCandidate != null &&
            policyLoadState is AppRoutePolicyLoadState.Ready &&
            !isValidAppRouteSelection(initialCandidate, selectableCatalog, currentProfileId)
        val staleSourceProfileMissing = initialTargetInvalid &&
            initialNormalizedProfileId != null &&
            selectableCatalog?.profilesById?.get(initialNormalizedProfileId)?.let { it.loadFailed } != false

        val duplicateEnableBlocked = enabled && hasDuplicateEnabledForPackage
        val validSelected = selectedTarget?.takeIf { isValidAppRouteSelection(it, selectableCatalog, currentProfileId) }
        val canSave = selectableCatalog != null &&
            validSelected != null &&
            !duplicateEnableBlocked

        AsteriskModalBottomSheet(
            show = request != null,
            onDismissRequest = onDismissRequest,
            title = stringResource(
                if (isNew) R.string.mihomo_app_routing_add else R.string.mihomo_app_routing_edit_title,
            ),
            startAction = { AsteriskCancelButton(onClick = onDismissRequest) },
            endAction = {
                AsteriskSaveButton(
                    enabled = canSave,
                    onClick = {
                        val confirmed = validSelected ?: return@AsteriskSaveButton
                        if (canSave) {
                            onConfirm(
                                confirmed.targetPolicy,
                                confirmed.targetProfileId,
                                confirmed.targetProfileName,
                                enabled,
                                remark.trim(),
                            )
                        }
                    },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Selected app summary header
                Surface(
                    shape = AsteriskShapeTokens.ListCard,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MihomoAppRouteIcon(
                            packageName = current.packageName,
                            contentDescription = null,
                            iconSizePx = iconSizePx,
                            installed = installed,
                            isSystem = isSystem,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = current.appLabel.ifBlank { current.packageName },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = current.packageName,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (installed == false) {
                                AsteriskInfoChip(
                                    text = stringResource(R.string.mihomo_app_routing_uninstalled),
                                    tone = AsteriskChipTone.Neutral,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                val carry = selectedTarget ?: initialCandidate
                                onRequestChangeApp(
                                    carry?.targetPolicy.orEmpty(),
                                    carry?.targetProfileId,
                                    carry?.targetProfileName.orEmpty(),
                                    enabled,
                                    remark,
                                )
                            },
                            shape = AsteriskShapeTokens.Pill,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.mihomo_app_routing_change_app),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                if (initialTargetInvalid) {
                    val stalePolicy = initialCandidate.targetPolicy
                    val staleMessage = when {
                        staleSourceProfileMissing && initialProfileDisplayName.isNotEmpty() ->
                            stringResource(R.string.mihomo_app_routing_stale_profile_banner, initialProfileDisplayName)
                        staleSourceProfileMissing ->
                            stringResource(R.string.mihomo_app_routing_stale_profile_banner_unnamed)
                        initialNormalizedProfileId != null && initialProfileDisplayName.isNotEmpty() ->
                            stringResource(
                                R.string.mihomo_app_routing_stale_cross_policy_banner,
                                stalePolicy,
                                initialProfileDisplayName,
                            )
                        else ->
                            stringResource(
                                R.string.mihomo_app_routing_stale_policy_banner,
                                stalePolicy,
                            )
                    }
                    AppRouteStatusBanner(
                        icon = Icons.Rounded.Warning,
                        title = null,
                        message = staleMessage,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }

                when (policyLoadState) {
                    AppRoutePolicyLoadState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                        }
                    }

                    AppRoutePolicyLoadState.InvalidYaml -> {
                        AppRouteStatusBanner(
                            icon = Icons.Rounded.Warning,
                            title = null,
                            message = stringResource(R.string.mihomo_app_routing_source_invalid),
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }

                    is AppRoutePolicyLoadState.EmptySource, is AppRoutePolicyLoadState.Ready -> {
                        if (policyLoadState is AppRoutePolicyLoadState.EmptySource) {
                            AppRouteSourceBanner(policyLoadState = policyLoadState)
                        }
                        val catalog = requireNotNull(selectableCatalog)
                        val builtInSet = catalog.builtInTargets.toSet()
                        val needle = policyQuery.trim()
                        val isSearching = needle.isNotEmpty()

                        if (catalog.totalSelectableTargetCount > PolicyFilterThreshold) {
                            AsteriskSearchField(
                                query = policyQuery,
                                onQueryChange = { policyQuery = it },
                                placeholder = stringResource(R.string.mihomo_app_routing_policy_search),
                                clearContentDescription = stringResource(R.string.common_clear),
                            )
                        }

                        val currentProfileCatalog = catalog.currentProfile
                        val externalProfileCatalogs = remember(catalog.externalProfiles) {
                            catalog.externalProfiles.filter { !it.loadFailed && it.totalTargetCount > 0 }
                        }
                        val filteredBuiltIns = remember(catalog.builtInTargets, needle) {
                            if (needle.isEmpty()) {
                                catalog.builtInTargets
                            } else {
                                catalog.builtInTargets.filter { it.contains(needle, ignoreCase = true) }
                            }
                        }

                        var anyProfileMatched = false

                        if (currentProfileCatalog != null) {
                            val profileMatchesQuery = isSearching &&
                                currentProfileCatalog.profileName.contains(needle, ignoreCase = true)
                            val visibleGroups = currentProfileCatalog.policyGroups
                                .filterNot { it.name in builtInSet }
                                .filter { group ->
                                    !isSearching || profileMatchesQuery ||
                                        group.name.contains(needle, ignoreCase = true)
                                }
                            val visibleNodes = currentProfileCatalog.proxyNodes.filter { node ->
                                !isSearching || profileMatchesQuery ||
                                    node.name.contains(needle, ignoreCase = true) ||
                                    node.type.displayMihomoProtocolName().contains(needle, ignoreCase = true)
                            }
                            val showEmptyCurrentNote = !isSearching &&
                                currentProfileCatalog.policyGroups.none { it.name !in builtInSet } &&
                                currentProfileCatalog.proxyNodes.isEmpty()

                            if (visibleGroups.isNotEmpty() || visibleNodes.isNotEmpty() || showEmptyCurrentNote) {
                                if (visibleGroups.isNotEmpty() || visibleNodes.isNotEmpty()) {
                                    anyProfileMatched = true
                                }
                                val currentHeaderTitle = currentProfileCatalog.profileName.trim()
                                    .takeIf(String::isNotEmpty)
                                    ?.let { name -> stringResource(R.string.mihomo_app_routing_current_profile_header, name) }
                                    ?: stringResource(R.string.mihomo_app_routing_current_profile_unnamed)
                                ProfileTargetSection(
                                    profileCatalog = currentProfileCatalog,
                                    headerTitle = currentHeaderTitle,
                                    isCrossProfile = false,
                                    visibleGroups = visibleGroups,
                                    visibleNodes = visibleNodes,
                                    isSearching = isSearching,
                                    showEmptyCurrentNote = showEmptyCurrentNote,
                                    selectedTarget = selectedTarget,
                                    runtimeGroupsByName = runtimeGroupsByName,
                                    onSelect = { targetName ->
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                        selectedTarget = SelectedAppRouteTarget(
                                            targetPolicy = targetName,
                                            targetProfileId = null,
                                            targetProfileName = "",
                                        )
                                    },
                                )
                            }
                        }

                        externalProfileCatalogs.forEach { extCatalog ->
                            val profileMatchesQuery = isSearching &&
                                extCatalog.profileName.contains(needle, ignoreCase = true)
                            val visibleGroups = extCatalog.policyGroups
                                .filterNot { it.name in builtInSet }
                                .filter { group ->
                                    !isSearching || profileMatchesQuery ||
                                        group.name.contains(needle, ignoreCase = true)
                                }
                            val visibleNodes = extCatalog.proxyNodes.filter { node ->
                                !isSearching || profileMatchesQuery ||
                                    node.name.contains(needle, ignoreCase = true) ||
                                    node.type.displayMihomoProtocolName().contains(needle, ignoreCase = true)
                            }
                            if (visibleGroups.isNotEmpty() || visibleNodes.isNotEmpty()) {
                                anyProfileMatched = true
                                key(extCatalog.profileId) {
                                    ProfileTargetSection(
                                        profileCatalog = extCatalog,
                                        headerTitle = extCatalog.profileName.ifBlank { "#${extCatalog.profileId}" },
                                        isCrossProfile = true,
                                        visibleGroups = visibleGroups,
                                        visibleNodes = visibleNodes,
                                        isSearching = isSearching,
                                        showEmptyCurrentNote = false,
                                        selectedTarget = selectedTarget,
                                        runtimeGroupsByName = emptyMap(),
                                        onSelect = { targetName ->
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                            selectedTarget = SelectedAppRouteTarget(
                                                targetPolicy = targetName,
                                                targetProfileId = extCatalog.profileId,
                                                targetProfileName = extCatalog.profileName,
                                            )
                                        },
                                    )
                                }
                            }
                        }

                        if (filteredBuiltIns.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PolicySectionTitle(
                                    title = stringResource(R.string.mihomo_app_routing_builtin_policies_section),
                                    count = filteredBuiltIns.size,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    filteredBuiltIns.forEach { target ->
                                        val hint = when (target) {
                                            "DIRECT" -> stringResource(R.string.mihomo_app_routing_policy_direct_hint)
                                            "REJECT" -> stringResource(R.string.mihomo_app_routing_policy_reject_hint)
                                            else -> null
                                        }
                                        PolicyOptionCard(
                                            title = target,
                                            metadata = null,
                                            supportingText = hint,
                                            icon = policyTargetIcon(target),
                                            tone = policyChipTone(target),
                                            selected = selectedTarget?.targetProfileId == null &&
                                                selectedTarget?.targetPolicy == target,
                                            onClick = {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                                selectedTarget = SelectedAppRouteTarget(
                                                    targetPolicy = target,
                                                    targetProfileId = null,
                                                    targetProfileName = "",
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (isSearching && !anyProfileMatched && filteredBuiltIns.isEmpty()) {
                            Surface(
                                shape = AsteriskShapeTokens.InnerContainer,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.mihomo_app_routing_target_search_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            }
                        }
                    }
                }

                // Rule enable switch card
                Surface(
                    shape = AsteriskShapeTokens.InnerContainer,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                enabled = !enabled
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                tint = if (enabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.mihomo_app_routing_enable_entry),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = enabled,
                                onCheckedChange = {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                    enabled = it
                                },
                            )
                        }
                        if (duplicateEnableBlocked) {
                            Text(
                                text = stringResource(R.string.mihomo_app_routing_duplicate_enable_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                // Compact collapsible optional remark section so policy groups retain prime space
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = { remarkExpanded = !remarkExpanded },
                        shape = AsteriskShapeTokens.InnerContainer,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = null,
                                tint = if (remark.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = remark.ifBlank {
                                    stringResource(R.string.mihomo_app_routing_add_remark)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (remark.isNotBlank()) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            AsteriskExpansionIndicator(
                                expanded = remarkExpanded,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = remarkExpanded,
                        enter = AsteriskMotion.contentEnter(),
                        exit = AsteriskMotion.contentExit(),
                    ) {
                        OutlinedTextField(
                            value = remark,
                            onValueChange = { remark = it },
                            label = { Text(stringResource(R.string.mihomo_rule_remark)) },
                            singleLine = true,
                            shape = AsteriskShapeTokens.InnerContainer,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileTargetSection(
    profileCatalog: MihomoAppRouteProfileCatalog,
    headerTitle: String,
    isCrossProfile: Boolean,
    visibleGroups: List<engine.mihomo.MihomoAppRoutePolicyGroupInfo>,
    visibleNodes: List<engine.mihomo.MihomoAppRouteProxyNodeInfo>,
    isSearching: Boolean,
    showEmptyCurrentNote: Boolean,
    selectedTarget: SelectedAppRouteTarget?,
    runtimeGroupsByName: Map<String, MihomoProxyGroup>,
    onSelect: (targetName: String) -> Unit,
) {
    val selectedPolicyInThisProfile = selectedTarget
        ?.takeIf { target ->
            if (isCrossProfile) {
                target.targetProfileId == profileCatalog.profileId
            } else {
                target.targetProfileId == null
            }
        }
        ?.targetPolicy
    val selectedIsNodeInThisProfile = selectedPolicyInThisProfile != null &&
        visibleNodes.any { it.name == selectedPolicyInThisProfile }
    val collapsibleNodes = visibleGroups.isNotEmpty() && visibleNodes.size > InlineProxyNodesThreshold
    var nodesExpanded by remember(profileCatalog.profileId) {
        mutableStateOf(!collapsibleNodes || selectedIsNodeInThisProfile)
    }
    val showNodes = !collapsibleNodes || isSearching || selectedIsNodeInThisProfile || nodesExpanded

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PolicySectionTitle(
            title = headerTitle,
            count = visibleGroups.size + visibleNodes.size,
            badgeText = if (isCrossProfile) stringResource(R.string.mihomo_app_routing_cross_profile_badge) else null,
        )

        if (showEmptyCurrentNote) {
            Surface(
                shape = AsteriskShapeTokens.InnerContainer,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.mihomo_app_routing_policy_groups_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }

        if (visibleGroups.isNotEmpty()) {
            if (visibleNodes.isNotEmpty()) {
                SubSectionLabel(
                    title = stringResource(R.string.mihomo_app_routing_policy_groups_section),
                    count = visibleGroups.size,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleGroups.forEach { groupInfo ->
                    val liveGroup = if (isCrossProfile) null else runtimeGroupsByName[groupInfo.name]
                    val rawType = liveGroup?.type?.ifBlank { null } ?: groupInfo.type
                    val displayType = rawType.takeIf(String::isNotBlank)?.displayMihomoProtocolName()
                    val memberCount = liveGroup?.all?.size?.takeIf { it > 0 } ?: groupInfo.proxyCount
                    val metadataLine = listOfNotNull(
                        displayType,
                        memberCount.takeIf { it > 0 }?.toString(),
                    ).joinToString(" · ").takeIf(String::isNotBlank)
                    val liveNode = liveGroup?.now?.takeIf(String::isNotBlank)

                    PolicyOptionCard(
                        title = groupInfo.name,
                        metadata = metadataLine,
                        supportingText = liveNode?.let { node ->
                            stringResource(R.string.mihomo_app_routing_current_node, node)
                        },
                        icon = policyGroupTypeIcon(rawType),
                        tone = AsteriskChipTone.Primary,
                        selected = selectedPolicyInThisProfile == groupInfo.name,
                        onClick = { onSelect(groupInfo.name) },
                    )
                }
            }
        }

        if (visibleNodes.isNotEmpty()) {
            if (collapsibleNodes && !isSearching) {
                Surface(
                    onClick = { nodesExpanded = !nodesExpanded },
                    shape = AsteriskShapeTokens.InnerContainer,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_proxy_nodes_section),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        AsteriskInfoChip(
                            text = visibleNodes.size.toString(),
                            tone = AsteriskChipTone.Neutral,
                        )
                        AsteriskExpansionIndicator(
                            expanded = showNodes,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (visibleGroups.isNotEmpty()) {
                SubSectionLabel(
                    title = stringResource(R.string.mihomo_app_routing_proxy_nodes_section),
                    count = visibleNodes.size,
                )
            }

            if (showNodes) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleNodes.forEach { nodeInfo ->
                        val protocolLabel = nodeInfo.type.takeIf(String::isNotBlank)?.displayMihomoProtocolName()
                        PolicyOptionCard(
                            title = nodeInfo.name,
                            metadata = protocolLabel,
                            supportingText = null,
                            icon = Icons.Rounded.Public,
                            tone = AsteriskChipTone.Primary,
                            selected = selectedPolicyInThisProfile == nodeInfo.name,
                            onClick = { onSelect(nodeInfo.name) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubSectionLabel(
    title: String,
    count: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "$title · $count",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PolicySectionTitle(
    title: String,
    count: Int,
    badgeText: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (!badgeText.isNullOrBlank()) {
            AsteriskInfoChip(
                text = badgeText,
                tone = AsteriskChipTone.Secondary,
            )
        }
        AsteriskInfoChip(
            text = count.toString(),
            tone = AsteriskChipTone.Neutral,
        )
    }
}

@Composable
private fun PolicyOptionCard(
    title: String,
    metadata: String?,
    supportingText: String?,
    icon: ImageVector,
    tone: AsteriskChipTone,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val selectedIconContainer = when (tone) {
        AsteriskChipTone.Secondary -> MaterialTheme.colorScheme.secondaryContainer
        AsteriskChipTone.Tertiary -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val selectedIconTint = when (tone) {
        AsteriskChipTone.Secondary -> MaterialTheme.colorScheme.onSecondaryContainer
        AsteriskChipTone.Tertiary -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    AsteriskSelectionCard(
        selected = selected,
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                this.selected = selected
                role = Role.RadioButton
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = AsteriskShapeTokens.ExtraSmallContainer,
                color = if (selected) selectedIconContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (selected) selectedIconTint else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (!metadata.isNullOrBlank()) {
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!supportingText.isNullOrBlank()) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected && metadata != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Spacer(Modifier.width(22.dp))
            }
        }
    }
}

/**
 * Read-only preview of the exact rules produced by `compileAppRoutes`, rendered in AsteriskMETA's
 * native line-numbered code preview surface with search and copy support.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MihomoAppRoutingPreviewDialog(
    compileResult: AppRouteCompileResult,
    profileNamesById: Map<Int, String> = emptyMap(),
    onDismissRequest: () -> Unit,
) {
    // Strictly render ONLY the compiler's emitted rule strings; never concatenate rules in UI.
    val previewText = remember(compileResult.rules) {
        compileResult.rules.joinToString("\n")
    }
    val hasRules = previewText.isNotEmpty()
    val editorState = remember(previewText) {
        MihomoCodeEditorState(previewText, placeCursorAtEnd = false)
    }
    val editorFocus = rememberCodeEditorFocusState(
        editorFocused = editorState.isFocused,
        clearEditorFocus = editorState::clearFocus,
    )

    AsteriskCodePreviewDialog(
        title = stringResource(R.string.mihomo_app_routing_preview_title),
        onDismissRequest = onDismissRequest,
        searchAvailable = hasRules,
        focusState = editorFocus,
        actions = {
            if (hasRules) {
                AsteriskCodeCopyButton(editorState::snapshotText)
            }
        },
    ) { searchState, editorModifier ->
        CodeEditorFocusLayout(
            expanded = editorFocus.expanded,
            modifier = Modifier.fillMaxSize(),
            supportingContent = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AsteriskInfoChip(
                            text = stringResource(R.string.mihomo_app_routing_preview_count, compileResult.rules.size),
                            tone = if (hasRules) AsteriskChipTone.Primary else AsteriskChipTone.Neutral,
                        )
                        if (compileResult.hasCrossProfileRules) {
                            AsteriskInfoChip(
                                text = stringResource(
                                    R.string.mihomo_app_routing_preview_cross_profile_chip,
                                    compileResult.crossProfileEntryIds.size,
                                ),
                                tone = AsteriskChipTone.Secondary,
                            )
                        }
                        if (compileResult.diagnostics.isNotEmpty()) {
                            AsteriskInfoChip(
                                text = stringResource(
                                    R.string.mihomo_app_routing_preview_skipped_chip,
                                    compileResult.diagnostics.size,
                                ),
                                tone = AsteriskChipTone.Error,
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.mihomo_app_routing_preview_order_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (compileResult.hasCrossProfileRules) {
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_preview_cross_profile_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (compileResult.diagnostics.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = AsteriskShapeTokens.InnerContainer,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 128.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.mihomo_app_routing_preview_skipped,
                                        compileResult.diagnostics.size,
                                        compileResult.diagnostics.size,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                compileResult.diagnostics.forEach { diagnostic ->
                                    Text(
                                        text = "• ${diagnostic.packageName.ifBlank { "#${diagnostic.entryId}" }}: ${diagnostic.localizedReason(profileNamesById)}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { modifier ->
            if (!hasRules) {
                Surface(
                    modifier = modifier.fillMaxSize(),
                    shape = AsteriskShapeTokens.SmallContainer,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = AsteriskShapeTokens.SmallContainer,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_preview_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                PlainTextCodeEditor(
                    state = editorState,
                    readOnly = true,
                    searchState = searchState,
                    modifier = modifier.then(editorModifier),
                )
            }
        }
    }
}
