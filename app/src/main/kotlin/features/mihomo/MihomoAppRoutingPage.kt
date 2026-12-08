// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.mihomo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.AppRouteEntry
import app.AppServices
import app.LocalAppServices
import app.LocalAppStateStore
import app.LocalIsWideScreen
import app.LocalMainDestinationState
import app.LocalNavigator
import app.LocalUpdateAppState
import app.MihomoOverrideScriptState
import app.MihomoProfileState
import app.MihomoRuleOverrideState
import app.R
import app.collectAppState
import app.navigation.MainDestination
import app.normalized
import engine.mihomo.CoreCapabilitiesStore
import engine.mihomo.MihomoAppRouteBuiltInTargets
import engine.mihomo.addAppRoute
import engine.mihomo.compileAppRoutesWithCatalog
import engine.mihomo.deleteAppRoute
import engine.mihomo.evaluateAppRouteAvailability
import engine.mihomo.findEnabledAppRouteByPackage
import engine.mihomo.loadMihomoAppRouteCatalog
import engine.mihomo.loadMihomoProfileObject
import engine.mihomo.moveAppRoute
import engine.mihomo.resolveMihomoAppRoutePolicyOptions
import engine.mihomo.runtime.MihomoProxyGroup
import engine.mihomo.selectedMihomoProfileOrNull
import engine.mihomo.shiftAppRoute
import engine.mihomo.updateAppRoute
import engine.proxy.ProfileApplyFailureNotice
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import system.ANDROID_APP_ICON_SIZE_DP
import system.ANDROID_PACKAGE_SCOPE_ALL
import system.InstalledPackageInfo
import ui.components.AsteriskActionButton
import ui.components.AsteriskCancelButton
import ui.components.AsteriskChipTone
import ui.components.AsteriskCodeActionButton
import ui.components.AsteriskExtendedFab
import ui.components.AsteriskInfoChip
import ui.components.AsteriskPageCard
import ui.components.AsteriskScaffold
import ui.components.AsteriskTopAppBar
import ui.components.SectionCardColor
import ui.components.SectionCardFooter
import ui.components.SectionCardHeader
import ui.components.SectionCardHeaderAction
import ui.components.SectionCardItem
import ui.components.SectionCardPart
import ui.components.animateDraggedCardLift
import ui.components.draggedCardLift
import ui.components.lazySectionCards
import ui.components.longPressReorderDragHandle
import ui.components.rememberAsteriskReorderableLazyListState
import ui.icons.AsteriskIcons as Icons
import ui.layout.LocalAdaptiveWindow
import ui.layout.avoidFold
import ui.layout.pageContentPaddingWithCutout
import ui.layout.pageListPadding
import ui.layout.pageReadableWidth
import ui.theme.AsteriskShapeTokens
import ui.theme.DvaBunnyIcon
import ui.theme.DvaMicroMissilesRouteIcon

private const val DuplicateHighlightDurationMillis = 2800L
private const val AppRouteSectionId = "app-routes"

/**
 * First-class top-level App Routing tab (`MainDestination.AppRouting`) in DvaMeta.
 * Always targets the currently active profile and persists every change live with debounced hot reload.
 */
@Composable
internal fun MihomoAppRoutingTabPage(
    padding: PaddingValues,
) {
    val stateStore = LocalAppStateStore.current
    val appState by stateStore.collectAppState()
    val updateAppState = LocalUpdateAppState.current
    val services = LocalAppServices.current
    val mainDestinationState = LocalMainDestinationState.current
    val profile = appState.selectedMihomoProfileOrNull()

    if (profile == null) {
        AsteriskScaffold(
            topBar = {
                AsteriskTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(padding)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                AsteriskPageCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = AsteriskShapeTokens.SmallContainer,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Icon(
                                imageVector = DvaBunnyIcon,
                                contentDescription = null,
                                modifier = Modifier.padding(14.dp).size(30.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_home_subtitle_no_profile),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        AsteriskActionButton(
                            text = stringResource(R.string.dva_routing_no_profile_cta),
                            icon = Icons.Rounded.Description,
                            onClick = { mainDestinationState?.select(MainDestination.Configurations) },
                        )
                    }
                }
            }
        }
        return
    }

    val sourceContent by produceState<String?>(
        initialValue = null,
        key1 = profile.id,
        key2 = profile.contentPath,
        key3 = "${profile.contentSha256}:${profile.contentSizeBytes}",
    ) {
        value = withContext(Dispatchers.IO) {
            services.mihomoProfileContentStore.readOrEmpty(profile)
        }
    }

    val latestApplyFailure by services.profileApplyFeedback.failure.collectAsState()
    val activeApplyFailure = latestApplyFailure?.takeIf { notice ->
        appState.proxyRunning &&
            profile.id == appState.selectedMihomoProfileId &&
            notice.profileId == profile.id
    }

    MihomoAppRoutingScaffold(
        outerPadding = padding,
        liveOverride = profile.ruleOverride,
        sourceContent = sourceContent,
        rawMode = profile.disableOverrides,
        profileForScript = profile,
        overrideScripts = appState.mihomoOverrideScripts,
        liveMode = true,
        applyFailure = activeApplyFailure,
        onDismissApplyFailure = { services.profileApplyFeedback.clear(profile.id) },
        onPersistOverride = { updated ->
            saveMihomoProfileRuleOverride(updateAppState, profile.id, updated.normalized())
        },
        onBack = null,
    )
}

/**
 * Dedicated App Routing page for a stored profile (`Route.MihomoAppRouting`).
 * Every change persists immediately via [saveMihomoProfileRuleOverride] so the running core picks
 * it up automatically through debounced hot reload without disturbing subscription metadata.
 */
@Composable
internal fun MihomoAppRoutingPage(
    padding: PaddingValues,
    profileId: Int,
) {
    val navigator = LocalNavigator.current
    val stateStore = LocalAppStateStore.current
    val appState by stateStore.collectAppState()
    val updateAppState = LocalUpdateAppState.current
    val services = LocalAppServices.current
    val profile = appState.mihomoProfiles.firstOrNull { it.id == profileId }

    if (profile == null) {
        AsteriskScaffold(
            topBar = {
                AsteriskTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.mihomo_profile_missing),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val sourceContent by produceState<String?>(
        initialValue = null,
        key1 = profile.id,
        key2 = profile.contentPath,
        key3 = "${profile.contentSha256}:${profile.contentSizeBytes}",
    ) {
        value = withContext(Dispatchers.IO) {
            services.mihomoProfileContentStore.readOrEmpty(profile)
        }
    }

    val latestApplyFailure by services.profileApplyFeedback.failure.collectAsState()
    val activeApplyFailure = latestApplyFailure?.takeIf { notice ->
        appState.proxyRunning &&
            profile.id == appState.selectedMihomoProfileId &&
            notice.profileId == profile.id
    }

    MihomoAppRoutingScaffold(
        outerPadding = padding,
        liveOverride = profile.ruleOverride,
        sourceContent = sourceContent,
        rawMode = profile.disableOverrides,
        profileForScript = profile,
        overrideScripts = appState.mihomoOverrideScripts,
        liveMode = true,
        applyFailure = activeApplyFailure,
        onDismissApplyFailure = { services.profileApplyFeedback.clear(profile.id) },
        onPersistOverride = { updated ->
            saveMihomoProfileRuleOverride(updateAppState, profile.id, updated.normalized())
        },
        onBack = { navigator.pop() },
    )
}

/**
 * Draft-mode App Routing dialog used inside `MihomoProfileEditPage` and `MihomoRuleOverrideEditorDialog`.
 * Nothing is persisted until the parent confirms; backing out with changes asks before discarding.
 */
@Composable
internal fun MihomoAppRoutingDialog(
    initial: MihomoRuleOverrideState,
    sourceContent: String,
    rawMode: Boolean,
    profileForScript: MihomoProfileState?,
    overrideScripts: List<MihomoOverrideScriptState>,
    onConfirm: (MihomoRuleOverrideState) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val window = LocalAdaptiveWindow.current
    var draft by remember { mutableStateOf(initial) }
    var confirmDiscard by remember { mutableStateOf(false) }

    fun requestDismiss() {
        if (draft.appRoutes == initial.appRoutes) {
            onDismissRequest()
        } else {
            confirmDiscard = true
        }
    }

    Dialog(
        onDismissRequest = ::requestDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .avoidFold(window)
                .clipToBounds(),
        ) {
            MihomoAppRoutingScaffold(
                outerPadding = PaddingValues(),
                liveOverride = draft,
                sourceContent = sourceContent,
                rawMode = rawMode,
                profileForScript = profileForScript,
                overrideScripts = overrideScripts,
                liveMode = false,
                onPersistOverride = { updated -> draft = updated },
                onBack = ::requestDismiss,
                onComplete = { onConfirm(draft.normalized()) },
            )
            if (confirmDiscard) {
                AlertDialog(
                    onDismissRequest = { confirmDiscard = false },
                    title = { Text(stringResource(R.string.mihomo_rule_override_discard_title)) },
                    text = { Text(stringResource(R.string.mihomo_app_routing_discard_message)) },
                    dismissButton = { AsteriskCancelButton(onClick = { confirmDiscard = false }) },
                    confirmButton = {
                        AsteriskActionButton(
                            text = stringResource(R.string.mihomo_rule_override_discard_confirm),
                            icon = Icons.Rounded.Delete,
                            onClick = onDismissRequest,
                        )
                    },
                )
            }
        }
    }
}

private sealed interface AppRouteListRow {
    val key: String
    val cardPart: Pair<String, SectionCardPart>? get() = null

    data object RoutingFlowHeader : AppRouteListRow {
        override val key = "banners:flow"
    }

    data object ApplyFailureBanner : AppRouteListRow {
        override val key = "banners:apply-failure"
    }

    data object AvailabilityBanners : AppRouteListRow {
        override val key = "banners:availability"
    }

    data object SourceBanner : AppRouteListRow {
        override val key = "banners:source"
    }

    data object InvalidEntriesBanner : AppRouteListRow {
        override val key = "banners:invalid"
    }

    data object SectionHeader : AppRouteListRow {
        override val key = "section:header"
        override val cardPart = AppRouteSectionId to SectionCardPart.Header
    }

    data class Entry(
        val entry: AppRouteEntry,
        val index: Int,
        val count: Int,
    ) : AppRouteListRow {
        override val key = "app-route:${entry.id}"
        override val cardPart = AppRouteSectionId to SectionCardPart.Item
    }

    data object SectionFooter : AppRouteListRow {
        override val key = "section:footer"
        override val cardPart = AppRouteSectionId to SectionCardPart.Footer
    }

    data object Empty : AppRouteListRow {
        override val key = "empty"
    }
}

@Composable
private fun MihomoAppRoutingScaffold(
    outerPadding: PaddingValues,
    liveOverride: MihomoRuleOverrideState,
    sourceContent: String?,
    rawMode: Boolean,
    profileForScript: MihomoProfileState?,
    overrideScripts: List<MihomoOverrideScriptState>,
    liveMode: Boolean,
    applyFailure: ProfileApplyFailureNotice? = null,
    onDismissApplyFailure: (() -> Unit)? = null,
    onPersistOverride: (MihomoRuleOverrideState) -> Unit,
    onBack: (() -> Unit)?,
    onComplete: (() -> Unit)? = null,
) {
    val isWideScreen = LocalIsWideScreen.current
    val stateStore = LocalAppStateStore.current
    val appState by stateStore.collectAppState()
    val coreCapabilities by CoreCapabilitiesStore.state.collectAsState()
    val services = LocalAppServices.current
    val scope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current
    val iconSizePx = with(LocalDensity.current) { ANDROID_APP_ICON_SIZE_DP.dp.roundToPx() }

    // Passively read live proxy groups only when viewing the currently selected profile;
    // performs zero refresh, zero network calls, and zero ROOT operations.
    val isSelectedProfile = profileForScript != null && profileForScript.id == appState.selectedMihomoProfileId
    val runtimeGroups by remember(services.mihomoRuntime, isSelectedProfile) {
        services.mihomoRuntime.state
            .map { state -> if (isSelectedProfile) state.proxies.groups else emptyList() }
            .distinctUntilChanged()
    }.collectAsState(
        initial = if (isSelectedProfile) services.currentMihomoProxyGroups() else emptyList(),
    )
    val runtimeGroupsByName = remember(runtimeGroups) {
        runtimeGroups.associateBy(MihomoProxyGroup::name)
    }

    // Keep local working copy so drag-reordering animates smoothly without fighting async state emissions.
    var workingOverride by remember { mutableStateOf(liveOverride) }
    var lastSyncedLive by remember { mutableStateOf(liveOverride) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(liveOverride, dragging) {
        if (!dragging && liveOverride != lastSyncedLive) {
            lastSyncedLive = liveOverride
            workingOverride = liveOverride
        }
    }

    val currentPersist by rememberUpdatedState(onPersistOverride)
    fun commitOverride(next: MihomoRuleOverrideState) {
        workingOverride = next
        currentPersist(next)
    }

    // Load current-user installed packages via non-ROOT Android PackageManager catalog.
    var appsLoadAttempt by remember { mutableIntStateOf(0) }
    var installedApps by remember { mutableStateOf<List<InstalledPackageInfo>?>(null) }
    var installedAppsFailed by remember { mutableStateOf(false) }
    LaunchedEffect(appsLoadAttempt) {
        installedAppsFailed = false
        try {
            installedApps = services.packageCatalog.getCurrentUserPackagesInfo(ANDROID_PACKAGE_SCOPE_ALL)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            installedApps = null
            installedAppsFailed = true
        }
    }
    val installedByPackageKey = remember(installedApps) {
        installedApps?.associateBy { info -> info.packageName.trim().lowercase(Locale.ROOT) }
    }

    val currentProfileId = profileForScript?.id
    val profileNamesById = remember(appState.mihomoProfiles) {
        appState.mihomoProfiles.associate { p -> p.id to p.name }
    }
    val allProfilesKey = remember(appState.mihomoProfiles) {
        appState.mihomoProfiles.map { p ->
            listOf(p.id, p.name, p.contentPath, p.contentSha256, p.contentSizeBytes, p.overrideScriptId, p.disableOverrides)
        }
    }

    // Resolve available policy groups and proxy nodes across ALL imported profiles asynchronously.
    val policyLoadState by produceState<AppRoutePolicyLoadState>(
        initialValue = AppRoutePolicyLoadState.Loading,
        key1 = sourceContent,
        key2 = Triple(profileForScript?.id, profileForScript?.overrideScriptId, profileForScript?.disableOverrides),
        key3 = allProfilesKey to overrideScripts,
    ) {
        if (sourceContent == null) {
            value = AppRoutePolicyLoadState.Loading
            return@produceState
        }
        value = AppRoutePolicyLoadState.Loading
        val currentName = profileForScript?.name.orEmpty()
        if (sourceContent.isBlank()) {
            val catalog = loadMihomoAppRouteCatalog(
                currentProfileId = currentProfileId,
                currentProfileName = currentName,
                currentOptions = null,
                allProfiles = appState.mihomoProfiles,
                overrideScripts = overrideScripts,
                readProfileContent = { p -> services.mihomoProfileContentStore.readOrEmpty(p) },
            )
            value = AppRoutePolicyLoadState.EmptySource(catalog)
            return@produceState
        }
        val sourceObj = withContext(Dispatchers.Default) {
            runCatching { sourceContent.loadMihomoProfileObject() }.getOrNull()
        }
        if (sourceObj == null) {
            value = AppRoutePolicyLoadState.InvalidYaml
            return@produceState
        }
        val options = resolveMihomoAppRoutePolicyOptions(
            source = sourceObj,
            profile = profileForScript,
            scripts = overrideScripts,
        )
        val catalog = loadMihomoAppRouteCatalog(
            currentProfileId = currentProfileId,
            currentProfileName = currentName,
            currentOptions = options,
            allProfiles = appState.mihomoProfiles,
            overrideScripts = overrideScripts,
            readProfileContent = { p -> services.mihomoProfileContentStore.readOrEmpty(p) },
        )
        value = AppRoutePolicyLoadState.Ready(options = options, catalog = catalog)
    }
    val selectableCatalog = policyLoadState.selectableCatalog

    val availability = remember(
        rawMode,
        appState.runMode,
        coreCapabilities,
        appState.mihomoFindProcessMode,
        appState.mihomoMode,
        policyLoadState.profileFindProcessModeOff,
    ) {
        evaluateAppRouteAvailability(
            rawMode = rawMode,
            runMode = appState.runMode,
            coreCapabilities = coreCapabilities,
            findProcessMode = appState.mihomoFindProcessMode,
            routingMode = appState.mihomoMode,
            profileFindProcessModeOff = policyLoadState.profileFindProcessModeOff,
        )
    }

    val compileResult = remember(
        workingOverride.appRoutes,
        currentProfileId,
        policyLoadState.catalogForValidation,
    ) {
        compileAppRoutesWithCatalog(
            entries = workingOverride.appRoutes,
            currentProfileId = currentProfileId,
            catalog = policyLoadState.catalogForValidation,
        )
    }
    val diagnosticsByEntryId = remember(compileResult) { compileResult.diagnosticsByEntryId }

    var showAppPicker by remember { mutableStateOf(false) }
    var pickerForEditSession by remember { mutableStateOf<AppRouteEditRequest?>(null) }
    var editRequest by remember { mutableStateOf<AppRouteEditRequest?>(null) }
    var editSession by remember { mutableIntStateOf(0) }
    var showPreview by remember { mutableStateOf(false) }
    var highlightedEntryId by remember { mutableStateOf<Int?>(null) }
    var highlightTrigger by remember { mutableIntStateOf(0) }

    val duplicateLocatedTemplate = stringResource(R.string.mihomo_app_routing_duplicate_located)

    val rows = remember(
        workingOverride.appRoutes,
        availability,
        policyLoadState,
        compileResult.hasInvalidEntries,
        applyFailure,
    ) {
        buildList {
            if (profileForScript != null) {
                add(AppRouteListRow.RoutingFlowHeader)
            }
            if (applyFailure != null) {
                add(AppRouteListRow.ApplyFailureBanner)
            }
            if (!availability.enabled || availability.warnings.isNotEmpty()) {
                add(AppRouteListRow.AvailabilityBanners)
            }
            if (policyLoadState is AppRoutePolicyLoadState.EmptySource ||
                policyLoadState is AppRoutePolicyLoadState.InvalidYaml
            ) {
                add(AppRouteListRow.SourceBanner)
            }
            if (compileResult.hasInvalidEntries) {
                add(AppRouteListRow.InvalidEntriesBanner)
            }
            if (workingOverride.appRoutes.isEmpty()) {
                add(AppRouteListRow.Empty)
            } else {
                add(AppRouteListRow.SectionHeader)
                workingOverride.appRoutes.forEachIndexed { index, entry ->
                    add(AppRouteListRow.Entry(entry, index, workingOverride.appRoutes.size))
                }
                add(AppRouteListRow.SectionFooter)
            }
        }
    }
    val cardParts = remember(rows) {
        rows.mapNotNull { row -> row.cardPart?.let { part -> row.key to part } }.toMap()
    }

    val listState = rememberLazyListState()
    val currentRows by rememberUpdatedState(rows)
    val currentLive by rememberUpdatedState(liveOverride)
    val reorderState = rememberAsteriskReorderableLazyListState(
        lazyListState = listState,
        itemCount = rows.size,
    ) { fromIndex, toIndex ->
        val from = currentRows.getOrNull(fromIndex) as? AppRouteListRow.Entry
            ?: return@rememberAsteriskReorderableLazyListState
        val to = currentRows.getOrNull(toIndex) as? AppRouteListRow.Entry
            ?: return@rememberAsteriskReorderableLazyListState
        workingOverride = workingOverride.moveAppRoute(from.entry.id, to.entry.id)
    }

    LaunchedEffect(highlightedEntryId, highlightTrigger) {
        val targetId = highlightedEntryId ?: return@LaunchedEffect
        val targetIndex = currentRows.indexOfFirst { row ->
            row is AppRouteListRow.Entry && row.entry.id == targetId
        }
        if (targetIndex >= 0) {
            listState.animateScrollToItem(targetIndex)
        }
        delay(DuplicateHighlightDurationMillis)
        if (highlightedEntryId == targetId) {
            highlightedEntryId = null
        }
    }

    fun locateExistingEntry(existing: AppRouteEntry, displayName: String) {
        hapticFeedback.performHapticFeedback(HapticFeedbackType.Reject)
        highlightedEntryId = existing.id
        highlightTrigger += 1
        scope.launch {
            services.tipNotifier.show(duplicateLocatedTemplate.format(displayName))
        }
    }

    fun openAddFlow() {
        pickerForEditSession = null
        showAppPicker = true
    }

    fun openEditFlow(entry: AppRouteEntry) {
        val installedInfo = installedByPackageKey?.get(entry.packageName.trim().lowercase(Locale.ROOT))
        editSession += 1
        editRequest = AppRouteEditRequest(
            session = editSession,
            existingEntryId = entry.id,
            packageName = entry.packageName,
            appLabel = installedInfo?.appLabel?.ifBlank { null } ?: entry.appLabel,
            initialTargetPolicy = entry.targetPolicy,
            initialTargetProfileId = entry.targetProfileId,
            initialTargetProfileName = entry.targetProfileName,
            initialEnabled = entry.enabled,
            initialRemark = entry.remark,
        )
    }

    val canAddNew = availability.enabled && policyLoadState !is AppRoutePolicyLoadState.InvalidYaml
    val floatingActionButtonBottomPadding = outerPadding.calculateBottomPadding()
    val profileSubtitle = profileForScript?.name?.trim()?.takeIf(String::isNotEmpty)

    AsteriskScaffold(
        topBar = {
            AsteriskTopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.mihomo_app_routing_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (profileSubtitle != null) {
                            Text(
                                text = profileSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    onBack?.let { navigateBack ->
                        IconButton(onClick = navigateBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                        }
                    }
                },
                actions = {
                    AsteriskCodeActionButton(
                        icon = Icons.Rounded.Visibility,
                        label = stringResource(R.string.mihomo_rule_override_preview),
                        onClick = { showPreview = true },
                    )
                    if (!liveMode && onComplete != null) {
                        AsteriskCodeActionButton(
                            icon = Icons.Rounded.Check,
                            label = stringResource(R.string.common_complete),
                            onClick = onComplete,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            if (canAddNew && workingOverride.appRoutes.isNotEmpty()) {
                AsteriskExtendedFab(
                    text = stringResource(R.string.mihomo_app_routing_add),
                    icon = Icons.Rounded.Add,
                    onClick = ::openAddFlow,
                    modifier = Modifier.padding(bottom = floatingActionButtonBottomPadding),
                )
            }
        },
    ) { innerPadding ->
        val contentPadding = pageContentPaddingWithCutout(
            innerPadding = innerPadding,
            outerPadding = outerPadding,
            isWideScreen = isWideScreen,
        )
        val listPadding = pageListPadding(
            contentPadding,
            bottomExtra = if (canAddNew && workingOverride.appRoutes.isNotEmpty()) 88.dp else 16.dp,
        )

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pageReadableWidth()
                    .imePadding()
                    .lazySectionCards(listState, listPadding, SectionCardColor) { key -> cardParts[key] },
                contentPadding = listPadding,
            ) {
                items(rows, key = AppRouteListRow::key) { row ->
                    when (row) {
                        AppRouteListRow.RoutingFlowHeader -> {
                            val activeName = profileForScript?.name?.ifBlank { null }
                                ?: stringResource(R.string.home_current_profile)
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                shape = AsteriskShapeTokens.SmallContainer,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = DvaMicroMissilesRouteIcon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    AsteriskInfoChip(
                                        text = stringResource(R.string.dva_routing_flow_custom),
                                        tone = AsteriskChipTone.Primary,
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.dva_routing_flow_default, activeName),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        AppRouteListRow.ApplyFailureBanner -> {
                            val notice = applyFailure
                            if (notice != null) {
                                AppRouteApplyFailureBanner(
                                    notice = notice,
                                    onDismiss = { onDismissApplyFailure?.invoke() },
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                        }

                        AppRouteListRow.AvailabilityBanners -> {
                            AppRouteAvailabilityBanners(
                                availability = availability,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }

                        AppRouteListRow.SourceBanner -> {
                            AppRouteSourceBanner(
                                policyLoadState = policyLoadState,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }

                        AppRouteListRow.InvalidEntriesBanner -> {
                            AppRouteInvalidEntriesBanner(
                                invalidCount = compileResult.diagnostics.size,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }

                        AppRouteListRow.SectionHeader -> {
                            SectionCardHeader(
                                title = stringResource(R.string.mihomo_app_routing_list_header),
                                description = stringResource(R.string.mihomo_app_routing_order_hint),
                                paintBackground = false,
                            ) {
                                AsteriskInfoChip(
                                    text = pluralStringResource(
                                        R.plurals.mihomo_app_routing_active_count,
                                        compileResult.rules.size,
                                        compileResult.rules.size,
                                        workingOverride.appRoutes.size,
                                    ),
                                    tone = if (compileResult.rules.isNotEmpty()) {
                                        AsteriskChipTone.Primary
                                    } else {
                                        AsteriskChipTone.Neutral
                                    },
                                )
                                if (canAddNew) {
                                    Spacer(Modifier.width(4.dp))
                                    SectionCardHeaderAction(
                                        icon = Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.mihomo_app_routing_add),
                                        onClick = ::openAddFlow,
                                    )
                                }
                            }
                        }

                        AppRouteListRow.SectionFooter -> {
                            SectionCardFooter(paintBackground = false)
                        }

                        AppRouteListRow.Empty -> {
                            AppRouteEmptyState(
                                addEnabled = canAddNew,
                                onAdd = ::openAddFlow,
                            )
                        }

                        is AppRouteListRow.Entry -> {
                            val entry = row.entry
                            val packageKey = entry.packageName.trim().lowercase(Locale.ROOT)
                            val installedInfo = installedByPackageKey?.get(packageKey)
                            val installed = installedByPackageKey?.let { installedInfo != null }
                            val displayLabel = installedInfo?.appLabel?.ifBlank { null }
                                ?: entry.appLabel.ifBlank { null }
                                ?: entry.packageName
                            val extProfileId = entry.targetProfileId?.takeIf {
                                it != currentProfileId && entry.targetPolicy.trim() !in MihomoAppRouteBuiltInTargets
                            }
                            val isCrossProfile = extProfileId != null
                            val targetCatalog = if (isCrossProfile) {
                                selectableCatalog?.profilesById?.get(extProfileId)
                            } else {
                                selectableCatalog?.currentProfile
                            }
                            val liveGroup = if (isCrossProfile) null else runtimeGroupsByName[entry.targetPolicy]
                            val policyGroupType = liveGroup?.type?.ifBlank { null }
                                ?: targetCatalog?.policyGroupInfoByName?.get(entry.targetPolicy)?.type
                            val isProxyNode = policyGroupType == null &&
                                targetCatalog?.proxyNodeInfoByName?.containsKey(entry.targetPolicy) == true
                            val targetDisplayText = formatAppRouteTargetLabel(
                                entry = entry,
                                currentProfileId = currentProfileId,
                                profileNamesById = profileNamesById,
                            )
                            val canDrag = availability.enabled && row.count > 1

                            ReorderableItem(reorderState.reorderableState, key = row.key) { isDragging ->
                                val lift = animateDraggedCardLift(isDragging, label = "app-route-drag")
                                val onDragFinished = {
                                    dragging = false
                                    val reordered = workingOverride
                                    if (reordered != currentLive) {
                                        currentPersist(reordered)
                                    }
                                }
                                SectionCardItem(paintBackground = false) {
                                    AppRouteCard(
                                        entry = entry,
                                        displayLabel = displayLabel,
                                        installed = installed,
                                        isSystem = installedInfo?.isSystem == true,
                                        targetDisplayText = targetDisplayText,
                                        policyGroupType = policyGroupType,
                                        isProxyNode = isProxyNode,
                                        currentNode = liveGroup?.now?.takeIf(String::isNotBlank),
                                        diagnostic = diagnosticsByEntryId[entry.id],
                                        profileNamesById = profileNamesById,
                                        highlighted = highlightedEntryId == entry.id,
                                        highlightPulseKey = highlightTrigger,
                                        controlsEnabled = availability.enabled,
                                        canDrag = canDrag,
                                        canMoveUp = row.index > 0,
                                        canMoveDown = row.index < row.count - 1,
                                        iconSizePx = iconSizePx,
                                        onEdit = { openEditFlow(entry) },
                                        onEnabledChange = { nextEnabled ->
                                            if (nextEnabled) {
                                                val duplicate = workingOverride.appRoutes.findEnabledAppRouteByPackage(
                                                    packageName = entry.packageName,
                                                    excludeEntryId = entry.id,
                                                )
                                                if (duplicate != null) {
                                                    locateExistingEntry(duplicate, displayLabel)
                                                    return@AppRouteCard
                                                }
                                            }
                                            commitOverride(
                                                workingOverride.updateAppRoute(entry.copy(enabled = nextEnabled)),
                                            )
                                        },
                                        onMove = { delta ->
                                            commitOverride(workingOverride.shiftAppRoute(entry.id, delta))
                                        },
                                        onDelete = {
                                            commitOverride(workingOverride.deleteAppRoute(entry.id))
                                        },
                                        dragHandleModifier = Modifier.draggableHandle(
                                            enabled = canDrag,
                                            onDragStarted = {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                dragging = true
                                            },
                                            onDragStopped = {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                onDragFinished()
                                            },
                                        ),
                                        modifier = Modifier
                                            .draggedCardLift(lift, AsteriskShapeTokens.InnerContainerRadius)
                                            .longPressReorderDragHandle(
                                                scope = this,
                                                enabled = canDrag,
                                                state = reorderState,
                                                onDragStarted = { dragging = true },
                                                onDragStopped = onDragFinished,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (policyLoadState is AppRoutePolicyLoadState.Loading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = contentPadding.calculateTopPadding())
                        .fillMaxWidth(),
                )
            }
        }
    }

    if (showAppPicker) {
        val excludeId = pickerForEditSession?.existingEntryId
        val configuredPolicyByPackageKey = remember(workingOverride.appRoutes, excludeId, currentProfileId, profileNamesById) {
            buildMap {
                workingOverride.appRoutes.forEach { entry ->
                    if (entry.enabled && entry.id != excludeId) {
                        val key = entry.packageName.trim().lowercase(Locale.ROOT)
                        if (key.isNotEmpty() && key !in this) {
                            put(
                                key,
                                formatAppRouteTargetLabel(
                                    entry = entry,
                                    currentProfileId = currentProfileId,
                                    profileNamesById = profileNamesById,
                                ),
                            )
                        }
                    }
                }
            }
        }
        MihomoAppPickerDialog(
            installedApps = installedApps,
            loadFailed = installedAppsFailed,
            configuredPolicyByPackageKey = configuredPolicyByPackageKey,
            iconSizePx = iconSizePx,
            onRetryLoad = { appsLoadAttempt += 1 },
            onSelectApp = { app ->
                val existingEnabled = workingOverride.appRoutes.findEnabledAppRouteByPackage(
                    packageName = app.packageName,
                    excludeEntryId = excludeId,
                )
                if (existingEnabled != null) {
                    showAppPicker = false
                    pickerForEditSession = null
                    editRequest = null
                    locateExistingEntry(existingEnabled, app.appLabel.ifBlank { app.packageName })
                    return@MihomoAppPickerDialog
                }

                showAppPicker = false
                val prior = pickerForEditSession
                pickerForEditSession = null
                editSession += 1
                editRequest = if (prior != null) {
                    prior.copy(
                        session = editSession,
                        packageName = app.packageName,
                        appLabel = app.appLabel,
                    )
                } else {
                    AppRouteEditRequest(
                        session = editSession,
                        existingEntryId = null,
                        packageName = app.packageName,
                        appLabel = app.appLabel,
                        initialTargetPolicy = "",
                        initialEnabled = true,
                        initialRemark = "",
                    )
                }
            },
            onDismissRequest = {
                showAppPicker = false
                pickerForEditSession = null
            },
        )
    }

    val activeEdit = editRequest
    val activeEditInstalledInfo = remember(activeEdit, installedByPackageKey) {
        val pkgKey = activeEdit?.packageName?.trim()?.lowercase(Locale.ROOT) ?: return@remember null
        installedByPackageKey?.get(pkgKey)
    }
    val activeEditInstalled = remember(activeEdit, installedByPackageKey, activeEditInstalledInfo) {
        if (activeEdit == null || installedByPackageKey == null) null else activeEditInstalledInfo != null
    }
    val activeEditDuplicateEnabled = remember(activeEdit, workingOverride.appRoutes) {
        if (activeEdit == null) {
            false
        } else {
            workingOverride.appRoutes.findEnabledAppRouteByPackage(
                packageName = activeEdit.packageName,
                excludeEntryId = activeEdit.existingEntryId,
            ) != null
        }
    }
    MihomoAppRouteEditSheet(
        request = activeEdit,
        currentProfileId = currentProfileId,
        profileNamesById = profileNamesById,
        installed = activeEditInstalled,
        isSystem = activeEditInstalledInfo?.isSystem == true,
        policyLoadState = policyLoadState,
        runtimeGroupsByName = runtimeGroupsByName,
        hasDuplicateEnabledForPackage = activeEditDuplicateEnabled,
        iconSizePx = iconSizePx,
        onRequestChangeApp = { selectedPolicy, selectedProfileId, selectedProfileName, enabled, remark ->
            pickerForEditSession = activeEdit?.copy(
                initialTargetPolicy = selectedPolicy,
                initialTargetProfileId = selectedProfileId,
                initialTargetProfileName = selectedProfileName,
                initialEnabled = enabled,
                initialRemark = remark,
            )
            showAppPicker = true
        },
        onConfirm = { targetPolicy, targetProfileId, targetProfileName, enabled, remark ->
            val current = activeEdit ?: return@MihomoAppRouteEditSheet
            val normalizedProfileId = targetProfileId?.takeIf {
                it != currentProfileId && targetPolicy.trim() !in MihomoAppRouteBuiltInTargets
            }
            val normalizedProfileName = if (normalizedProfileId != null) targetProfileName.trim() else ""
            val updated = if (current.existingEntryId == null) {
                workingOverride.addAppRoute(
                    packageName = current.packageName,
                    appLabel = current.appLabel,
                    targetPolicy = targetPolicy,
                    enabled = enabled,
                    remark = remark,
                    targetProfileId = normalizedProfileId,
                    targetProfileName = normalizedProfileName,
                )
            } else {
                workingOverride.updateAppRoute(
                    AppRouteEntry(
                        id = current.existingEntryId,
                        packageName = current.packageName.trim(),
                        appLabel = current.appLabel.trim(),
                        targetPolicy = targetPolicy.trim(),
                        enabled = enabled,
                        remark = remark.trim(),
                        targetProfileId = normalizedProfileId,
                        targetProfileName = normalizedProfileName,
                    ),
                )
            }
            commitOverride(updated)
            editRequest = null
        },
        onDismissRequest = { editRequest = null },
    )

    if (showPreview) {
        MihomoAppRoutingPreviewDialog(
            compileResult = compileResult,
            profileNamesById = profileNamesById,
            onDismissRequest = { showPreview = false },
        )
    }
}

private fun AppServices.currentMihomoProxyGroups(): List<MihomoProxyGroup> =
    mihomoRuntime.state.value.proxies.groups
