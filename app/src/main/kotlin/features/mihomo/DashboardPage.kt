// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

@file:OptIn(
    kotlinx.coroutines.FlowPreview::class,
)

package features.mihomo

import androidx.compose.foundation.layout.fillMaxHeight
import android.os.SystemClock
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.AppServices
import app.LocalAppServices
import app.LocalAppStateStore
import app.LocalHomeServiceControl
import app.LocalIsWideScreen
import app.LocalMainDestinationState
import app.LocalNavigator
import app.LocalUpdateAppState
import app.R
import app.collectAppState
import app.modes.MainSwitchLocationHomeCard
import app.modes.MihomoModeDirect
import app.modes.MihomoModeGlobal
import app.modes.MihomoModeRule
import app.modes.NetworkActivityStyleLines
import app.modes.RunModeBpf2Socks
import app.modes.RunModeTproxy
import app.modes.RunModeTun
import app.modes.RunModeTun2Socks
import app.modes.isRootRunMode
import app.navigation.MainDestination
import app.navigation.Navigator
import engine.mihomo.CoreCapabilitiesStore
import engine.mihomo.MihomoFindProcessModeFollowProfile
import engine.mihomo.isProfileFindProcessModeOff
import engine.mihomo.loadMihomoProfileObject
import engine.mihomo.mihomoModeName
import engine.mihomo.raw.MihomoRawConfigParser
import engine.mihomo.runtime.MihomoDelayStatus
import engine.mihomo.runtime.MihomoDelayTarget
import engine.mihomo.runtime.MihomoProxyNodeId
import engine.mihomo.runtime.MihomoProxiesState
import engine.mihomo.runtime.MihomoRuntimeRepository
import engine.mihomo.runtime.MihomoRuntimeState
import engine.mihomo.runtime.MihomoTrafficSample
import engine.mihomo.runtime.activeNodeId
import engine.mihomo.runtime.canStartProxyDelayTest
import engine.mihomo.runtime.delayTestingNodeIds
import engine.mihomo.runtime.MihomoTrafficState
import engine.mihomo.selectedMihomoProfileOrNull
import features.home.HomeControllerState
import features.home.HomeMonitoringOverviewState
import features.home.HomeNetworkActivityState
import features.home.HomeServiceOperation
import features.home.HomeNetworkRowKind
import features.home.HomeNetworkSampleLimit
import features.home.HomePrimaryRowKind
import features.home.HomeServiceStatus
import features.home.HomeSubscriptionSummary
import features.home.HomeUnavailableValue
import features.home.buildHomeControllerRuntimeState
import features.home.buildHomeControllerState
import features.home.buildHomeModeChange
import features.home.buildHomeMonitoringOverviewState
import ui.charts.buildNetworkActivityLineBands
import features.home.buildHomeSubscriptionContent
import features.home.formatHomeRuntimeBytes
import features.home.formatHomeServiceUptime
import features.home.toHomeSubscriptionSummaryOrNull
import features.home.toMihomoModeOrNull
import features.mihomo.provider.MihomoProviderUsageItem
import features.mihomo.provider.MihomoProviderUsageKind
import features.mihomo.provider.MihomoProviderUsageLoadState
import features.mihomo.provider.resolveSharedMihomoProviderUsageState
import features.mihomo.provider.selectedMihomoProviderUsageLoadKeyOrNull
import features.monitoring.MonitoringIntent
import features.monitoring.ObserveMonitoring
import features.monitoring.resource.ProcessStatsSourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.layout.LocalAdaptiveWindow
import ui.components.AsteriskChipTone
import ui.components.AsteriskFocusSurface
import ui.components.AsteriskInfoChip
import ui.components.AsteriskPageCard
import ui.components.AsteriskScaffold
import ui.components.AsteriskSegmentItem
import ui.components.AsteriskSegmentedControl
import ui.components.AsteriskTopAppBar
import ui.charts.DottedWaveformDotRadius
import ui.charts.buildNetworkActivityWaveform
import ui.charts.drawDottedWaveform
import ui.charts.drawDualSmoothAreaLines
import ui.charts.rememberDottedWaveformRamp
import ui.layout.pageContentPaddingWithCutout
import ui.layout.pageListPadding
import ui.theme.AsteriskMotion
import ui.theme.AsteriskShapeTokens
import ui.theme.DvaBoostersNodeIcon
import ui.theme.DvaCheekMarks
import ui.theme.DvaMekaVaultIcon
import ui.theme.DvaMicroMissilesRouteIcon
import ui.theme.DvaPalette
import ui.theme.FocusDensity
import ui.theme.dvaMekaHeroDecoration
import ui.theme.dvaUltChargeRing
import utils.toReadableBytes
import kotlin.time.Duration.Companion.milliseconds
import app.navigation.Route as AppRoute
import ui.icons.AsteriskIcons as Icons
import utils.toReadableDateOrDash

private data class HomeTrafficPresentation(
    val traffic: MihomoTrafficState,
    val samples: List<MihomoTrafficSample>,
)

private fun AppServices.homeControllerRuntimeSnapshot() =
    buildHomeControllerRuntimeState(mihomoRuntime.state.value)

private fun AppServices.homeTrafficPresentationSnapshot(): HomeTrafficPresentation {
    val runtimeState = mihomoRuntime.state.value
    return HomeTrafficPresentation(
        traffic = runtimeState.traffic,
        samples = mihomoRuntime.trafficHistorySnapshot(HomeNetworkSampleLimit),
    )
}

private fun AppServices.homeMonitoringOverviewSnapshot() =
    buildHomeMonitoringOverviewState(monitoring.state.value)

private fun AppServices.homeAccumulatedTrafficSnapshot(): Pair<Long, Long> =
    mihomoRuntime.state.value.traffic.let { it.totalUp to it.totalDown }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MihomoDashboardPage(
    padding: PaddingValues,
) {
    val stateStore = LocalAppStateStore.current
    val appState by stateStore.collectAppState()
    val updateAppState = LocalUpdateAppState.current
    val services = LocalAppServices.current
    val controllerRuntimeState by remember(services.mihomoRuntime) {
        services.mihomoRuntime.state
            .map(::buildHomeControllerRuntimeState)
            .distinctUntilChanged()
    }.collectAsState(initial = services.homeControllerRuntimeSnapshot())
    val navigator = LocalNavigator.current
    val isWideScreen = LocalIsWideScreen.current
    val mainDestinationState = LocalMainDestinationState.current
    val listState = rememberLazyListState()
    ObserveMonitoring(MonitoringIntent.Home)
    val serviceControl = LocalHomeServiceControl.current
    val showServiceSwitch = appState.mainSwitchLocation == MainSwitchLocationHomeCard
    val operationInProgress = serviceControl.busy
    val selectedProfile = appState.selectedMihomoProfileOrNull()
    val keyedProviderUsageState by services.mihomoProviderUsage.state.collectAsState()
    val providerUsageLoadKey = appState.selectedMihomoProviderUsageLoadKeyOrNull()
    val providerUsageState = resolveSharedMihomoProviderUsageState(
        keyedState = keyedProviderUsageState,
        expectedKey = providerUsageLoadKey,
    )
    val providerUsagePending = providerUsageLoadKey != null &&
        keyedProviderUsageState.loadKey != providerUsageLoadKey
    val rawMihomoMode by produceState<Int?>(
        initialValue = null,
        key1 = selectedProfile?.id,
        key2 = selectedProfile?.contentSha256,
        key3 = selectedProfile?.disableOverrides,
    ) {
        value = if (selectedProfile?.disableOverrides == true && selectedProfile.hasContent) {
            withContext(Dispatchers.IO) {
                runCatching {
                    MihomoRawConfigParser.parse(
                        services.mihomoProfileContentStore.readBytes(selectedProfile),
                    ).snapshot?.mode?.value.toMihomoModeOrNull()
                }.getOrNull()
            }
        } else {
            null
        }
    }
    val controllerState = remember(appState, controllerRuntimeState, rawMihomoMode) {
        buildHomeControllerState(appState, controllerRuntimeState, rawMihomoMode)
    }
    val coreCapabilities by CoreCapabilitiesStore.state.collectAsState()
    val profileFindProcessModeOff by produceState(
        initialValue = false,
        key1 = selectedProfile?.id,
        key2 = selectedProfile?.contentSha256,
        key3 = Pair(selectedProfile?.disableOverrides, appState.mihomoFindProcessMode),
    ) {
        value = if (
            selectedProfile != null &&
            !selectedProfile.disableOverrides &&
            selectedProfile.hasContent &&
            appState.mihomoFindProcessMode == MihomoFindProcessModeFollowProfile
        ) {
            withContext(Dispatchers.IO) {
                runCatching {
                    services.mihomoProfileContentStore.readOrEmpty(selectedProfile)
                        .loadMihomoProfileObject()
                        ?.isProfileFindProcessModeOff() == true
                }.getOrDefault(false)
            }
        } else {
            false
        }
    }
    val appRoutingEntryState = remember(
        selectedProfile,
        appState.runMode,
        coreCapabilities,
        appState.mihomoFindProcessMode,
        controllerState.mihomoMode,
        profileFindProcessModeOff,
    ) {
        reduceHomeAppRoutingEntryState(
            selectedProfile = selectedProfile,
            runMode = appState.runMode,
            coreCapabilities = coreCapabilities,
            findProcessMode = appState.mihomoFindProcessMode,
            routingMode = controllerState.mihomoMode,
            profileFindProcessModeOff = profileFindProcessModeOff,
        )
    }
    val currentAppRoutingProfileId by rememberUpdatedState(appRoutingEntryState.profileId)
    val openAppRouting = remember(navigator, mainDestinationState) {
        {
            if (mainDestinationState != null) {
                mainDestinationState.select(MainDestination.AppRouting)
            } else {
                val targetProfileId = currentAppRoutingProfileId
                if (targetProfileId != null) {
                    navigator.push(AppRoute.MihomoAppRouting(profileId = targetProfileId))
                } else {
                    navigator.push(AppRoute.MihomoProfileList)
                }
            }
        }
    }
    val routingPreviewLines = remember(selectedProfile, appState.mihomoProfiles) {
        val profile = selectedProfile ?: return@remember emptyList<String>()
        if (profile.disableOverrides) return@remember emptyList<String>()
        val profilesById = appState.mihomoProfiles.associateBy { it.id }
        profile.ruleOverride.appRoutes
            .asSequence()
            .filter { it.enabled && it.packageName.isNotBlank() && it.targetPolicy.isNotBlank() }
            .take(2)
            .map { entry ->
                val appTitle = entry.appLabel.ifBlank { entry.packageName.substringAfterLast('.') }
                val sourceName = entry.targetProfileId
                    ?.takeIf { it != profile.id }
                    ?.let { id -> profilesById[id]?.name?.ifBlank { entry.targetProfileName } ?: entry.targetProfileName }
                    .orEmpty()
                val targetText = if (sourceName.isNotBlank()) "$sourceName·${entry.targetPolicy}" else entry.targetPolicy
                "$appTitle → $targetText"
            }
            .toList()
    }
    val onOpenConfiguration = remember(mainDestinationState) {
        {
            mainDestinationState?.select(MainDestination.Configurations)
            Unit
        }
    }
    val onOpenNode = remember(mainDestinationState) {
        {
            mainDestinationState?.select(MainDestination.Proxies)
            Unit
        }
    }
    val onProviderUsageRetry = remember(services, stateStore) {
        { services.mihomoProviderUsage.refresh(stateStore.state.value) }
    }
    val latestAppState = rememberUpdatedState(appState)
    val latestControllerState = rememberUpdatedState(controllerState)

    val modeFailedMessage = stringResource(R.string.home_mode_change_failed)
    val onModeSelected = remember(serviceControl, services, updateAppState, modeFailedMessage) {
        { mode: Int ->
            if (!serviceControl.busy) {
                val stateSnapshot = latestAppState.value
                val modeChange = buildHomeModeChange(
                    appState = stateSnapshot,
                    currentMode = latestControllerState.value.mihomoMode,
                    requestedMode = mode,
                )
                if (modeChange != null) {
                    val previousMode = stateSnapshot.mihomoMode
                    if (modeChange.persistSelection) {
                        updateAppState { state -> state.copy(mihomoMode = mode) }
                    }
                    if (modeChange.patchRuntime) {
                        serviceControl.modeOperationInProgress = true
                        services.appScope.launch {
                            try {
                                services.mihomoRuntime.patchMode(
                                    modeChange.runtimeAppState,
                                    modeChange.runtimeAppState.mihomoModeName(),
                                )
                                    .onFailure { error ->
                                        if (modeChange.persistSelection) {
                                            updateAppState { state ->
                                                if (state.mihomoMode == mode) state.copy(mihomoMode = previousMode) else state
                                            }
                                        }
                                        services.tipNotifier.showError(error, modeFailedMessage)
                                    }
                            } finally {
                                serviceControl.modeOperationInProgress = false
                            }
                        }
                    }
                }
            }
        }
    }

    AsteriskScaffold(
        topBar = {
            AsteriskTopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .border(1.5.dp, DvaPalette.AvatarRingBrush, CircleShape)
                                .padding(2.dp)
                                .clip(CircleShape),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.dva_avatar),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                        )
                        DvaCheekMarks(
                            color = MaterialTheme.colorScheme.primary,
                            secondaryColor = MaterialTheme.colorScheme.secondary,
                        )
                        AsteriskInfoChip(
                            text = runModeLabel(controllerState.runMode),
                            tone = if (controllerState.serviceStatus == HomeServiceStatus.Enabled) {
                                AsteriskChipTone.Primary
                            } else {
                                AsteriskChipTone.Secondary
                            },
                        )
                    }
                },
                actions = {
                    Surface(
                        onClick = { navigator.push(AppRoute.CoreLogs) },
                        shape = AsteriskShapeTokens.SmallContainer,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.secondary,
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        ),
                        modifier = Modifier.padding(end = 8.dp).size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = stringResource(R.string.core_logs_title),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val contentPadding = pageContentPaddingWithCutout(
            innerPadding = innerPadding,
            outerPadding = padding,
            isWideScreen = isWideScreen,
        )
        val listPadding = pageListPadding(contentPadding)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("reactor") {
                DvaCoreReactorCard(
                    controllerState = controllerState,
                    operationInProgress = operationInProgress,
                    onModeSelected = onModeSelected,
                    onOpenConfiguration = onOpenConfiguration,
                    onOpenNode = onOpenNode,
                )
            }
            item("bento") {
                Row(
                    modifier = HomeContentModifier,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HomeCompactSpeedBentoTile(
                        proxyRunning = appState.proxyRunning,
                        onClick = { navigator.push(AppRoute.TrafficMonitor) },
                        modifier = Modifier.weight(1.08f),
                    )
                    DvaAppRoutingBentoTile(
                        state = appRoutingEntryState,
                        previewLines = routingPreviewLines,
                        onClick = openAppRouting,
                        modifier = Modifier.weight(0.92f),
                    )
                }
            }
            item("telemetry_strip") {
                HomeCompactTelemetryStrip(
                    navigator = navigator,
                )
            }
            item("subscription") {
                SubscriptionSummaryCard(
                    summary = controllerState.subscription,
                    providerUsageState = providerUsageState,
                    providerUsagePending = providerUsagePending,
                    onProviderUsageRetry = onProviderUsageRetry,
                )
            }
        }
    }
}

/**
 * DvaMeta signature centerpiece: asymmetric MEKA Core Reactor panel with a large tactile
 * circular power reactor on the left, live status + exit node + profile on the right,
 * and integrated 3-way routing mode strip along the bottom.
 */
@Composable
private fun DvaCoreReactorCard(
    controllerState: HomeControllerState,
    operationInProgress: Boolean,
    onModeSelected: (Int) -> Unit,
    onOpenConfiguration: () -> Unit,
    onOpenNode: () -> Unit,
) {
    val serviceEnabled = controllerState.serviceStatus == HomeServiceStatus.Enabled
    val serviceControl = LocalHomeServiceControl.current
    val colors = MaterialTheme.colorScheme
    val statusHeadline = serviceControl.inProgressLabelRes?.let { stringResource(it) }
        ?: stringResource(
            if (serviceEnabled) R.string.dva_home_core_online else R.string.dva_home_core_standby,
        )
    val activeNodeValue = controllerState.primaryRows
        .firstOrNull { it.kind == HomePrimaryRowKind.Node }
        ?.value
    val activeProfileValue = controllerState.primaryRows
        .firstOrNull { it.kind == HomePrimaryRowKind.Configuration }
        ?.value
        ?: stringResource(R.string.mihomo_dashboard_no_profile)

    val reactorCoreBrush = remember(serviceEnabled) {
        if (serviceEnabled) {
            Brush.radialGradient(
                colors = listOf(Color(0xFFFF6EB6), DvaPalette.HotPink, Color(0xFFBE1464)),
            )
        } else {
            Brush.radialGradient(
                colors = listOf(Color(0xFF4C1F4D), Color(0xFF28193B), Color(0xFF17132B)),
            )
        }
    }
    val reactorInnerRimBrush = remember(serviceEnabled, colors.primary, colors.secondary) {
        if (serviceEnabled) {
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.85f), DvaPalette.MekaHoloCyan))
        } else {
            Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.85f), colors.secondary.copy(alpha = 0.85f)))
        }
    }
    val reactorCoreFg = Color.White

    Surface(
        modifier = HomeContentModifier,
        shape = AsteriskShapeTokens.HeroContainer,
        color = colors.surfaceContainerHigh,
        border = androidx.compose.foundation.BorderStroke(
            width = if (serviceEnabled) 1.5.dp else 1.dp,
            brush = if (serviceEnabled) {
                Brush.linearGradient(listOf(colors.primary, colors.secondary))
            } else {
                Brush.linearGradient(listOf(colors.outlineVariant, colors.outlineVariant.copy(alpha = 0.5f)))
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dvaMekaHeroDecoration(
                    accentStart = colors.primary,
                    accentEnd = colors.secondary,
                    contentColor = colors.onSurface,
                    showWatermark = true,
                )
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Authentic Overwatch D.Va Self-Destruct Ultimate Button with 12-segment Ult Gauge
                val powerLabel = stringResource(
                    serviceControl.inProgressLabelRes
                        ?: if (serviceEnabled) R.string.home_service_stop else R.string.home_service_start,
                )
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .dvaUltChargeRing(
                            active = serviceEnabled,
                            primaryColor = colors.primary,
                            secondaryColor = colors.secondary,
                            idleColor = colors.outlineVariant,
                        )
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(reactorCoreBrush)
                        .border(1.5.dp, reactorInnerRimBrush, CircleShape)
                        .clickable(
                            enabled = !serviceControl.busy,
                            role = Role.Button,
                            onClick = serviceControl.toggleService,
                        )
                        .semantics { contentDescription = powerLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    if (serviceControl.serviceOperationInProgress) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(30.dp),
                            strokeWidth = 3.dp,
                            color = reactorCoreFg,
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_dva_ult_self_destruct),
                            contentDescription = null,
                            tint = reactorCoreFg,
                            modifier = Modifier.size(50.dp),
                        )
                    }
                }

                // Status + Live Uptime + Quick Node & Profile Pills
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (serviceEnabled) DvaPalette.HeadsetLime else colors.outline),
                        )
                        Text(
                            text = statusHeadline,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DvaReactorUptimeLine(
                        serviceEnabled = serviceEnabled,
                        runMode = controllerState.runMode,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onOpenConfiguration,
                            shape = AsteriskShapeTokens.SmallContainer,
                            color = colors.surfaceContainerHighest,
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = DvaMekaVaultIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = colors.secondary,
                                )
                                Text(
                                    text = activeProfileValue,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Surface(
                            onClick = onOpenNode,
                            shape = AsteriskShapeTokens.SmallContainer,
                            color = colors.surfaceContainerHighest,
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = DvaBoostersNodeIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = colors.primary,
                                )
                                Text(
                                    text = activeNodeValue ?: stringResource(R.string.home_no_proxy),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Integrated Angular Chamfered 3-Way MEKA Mode Switcher
            DvaModeSegmentedBar(
                options = homeModeOptions(),
                selectedMode = controllerState.mihomoMode,
                enabled = !controllerState.mihomoModeReadOnly && !operationInProgress,
                onSelected = onModeSelected,
            )
        }
    }
}

@Composable
private fun DvaModeSegmentedBar(
    options: List<HomeModeOption>,
    selectedMode: Int,
    enabled: Boolean,
    onSelected: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val selected = option.mode == selectedMode
            val bgColor by animateColorAsState(
                targetValue = if (selected) colors.primary else colors.surfaceContainerHighest,
                animationSpec = AsteriskMotion.fastEffects(),
                label = "dva-mode-bg",
            )
            val fgColor by animateColorAsState(
                targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                animationSpec = AsteriskMotion.fastEffects(),
                label = "dva-mode-fg",
            )
            Surface(
                onClick = { if (!selected) onSelected(option.mode) },
                enabled = enabled,
                shape = AsteriskShapeTokens.SmallContainer,
                color = bgColor,
                contentColor = fgColor,
                border = if (selected) {
                    null
                } else {
                    androidx.compose.foundation.BorderStroke(
                        width = 0.75.dp,
                        color = colors.outlineVariant.copy(alpha = 0.45f),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Isolated 1Hz leaf so uptime clock ticks never recompose [DvaCoreReactorCard]. */
@Composable
private fun DvaReactorUptimeLine(
    serviceEnabled: Boolean,
    runMode: Int,
) {
    val uptime = rememberServiceUptimeText(proxyRunning = serviceEnabled, runMode = runMode)
    val text = when {
        uptime != null -> "${stringResource(R.string.dva_home_tap_to_stop)} · $uptime"
        serviceEnabled -> stringResource(R.string.dva_home_tap_to_stop)
        else -> stringResource(R.string.dva_home_tap_to_start)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(
            fontFamily = if (uptime != null) FontFamily.Monospace else null,
            fontFeatureSettings = "tnum",
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Isolated 1Hz Bento left tile: live upload/download telemetry + compact dual area sparkline. */
@Composable
private fun HomeCompactSpeedBentoTile(
    proxyRunning: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val services = LocalAppServices.current
    val trafficPresentation by remember(services.mihomoRuntime) {
        services.mihomoRuntime.state
            .map { state -> state.traffic }
            .sample(HomeUiSampleIntervalMillis.milliseconds)
            .map { traffic ->
                HomeTrafficPresentation(
                    traffic = traffic,
                    samples = services.mihomoRuntime.trafficHistorySnapshot(HomeNetworkSampleLimit),
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = services.homeTrafficPresentationSnapshot())

    val traffic = trafficPresentation.traffic
    val trafficAvailable = proxyRunning && traffic.connected
    val samples = remember(trafficAvailable, trafficPresentation.samples) {
        trafficPresentation.samples.takeLast(HomeNetworkSampleLimit).takeIf { trafficAvailable }.orEmpty()
    }
    val bands = remember(samples) {
        buildNetworkActivityLineBands(samples, NetworkActivitySlotCount, download = { it.down }, upload = { it.up })
    }
    val colors = MaterialTheme.colorScheme

    AsteriskPageCard(
        modifier = modifier.height(172.dp),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.home_network_activity),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = stringResource(R.string.monitor_connections_download),
                        tint = colors.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = formatHomeSpeed(traffic.latest.down.takeIf { trafficAvailable }),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = stringResource(R.string.monitor_connections_upload),
                        tint = colors.secondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = formatHomeSpeed(traffic.latest.up.takeIf { trafficAvailable }),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (bands.sampleCount == 0) {
                    Text(
                        text = stringResource(R.string.home_no_network_activity),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                } else {
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawDualSmoothAreaLines(
                                primaryValues = bands.downloadEdge,
                                primaryColor = colors.primary,
                                secondaryValues = bands.uploadEdge,
                                secondaryColor = colors.secondary,
                                strokeWidth = 1.75.dp,
                            ),
                    )
                }
            }
        }
    }
}

/** Bento right tile spotlighting cross-profile per-app routing with live rule preview. */
@Composable
private fun DvaAppRoutingBentoTile(
    state: HomeAppRoutingEntryState,
    previewLines: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isActive = state.status == HomeAppRoutingStatus.Active && state.activeRuleCount > 0
    val hasIssue = state.badge in setOf(
        HomeAppRoutingBadge.RawConfig,
        HomeAppRoutingBadge.Unavailable,
        HomeAppRoutingBadge.FindProcessModeOff,
        HomeAppRoutingBadge.NonRuleMode,
    )
    AsteriskPageCard(
        modifier = modifier.height(172.dp),
        selected = isActive,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = DvaMicroMissilesRouteIcon,
                        contentDescription = null,
                        tint = if (hasIssue) colors.error else colors.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.mihomo_app_routing_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = state.activeRuleCount.toString(),
                        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isActive) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(R.string.dva_home_routing_tile_unit),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                if (hasIssue) {
                    val issueText = when (state.badge) {
                        HomeAppRoutingBadge.RawConfig -> stringResource(R.string.mihomo_profile_raw_chip)
                        HomeAppRoutingBadge.Unavailable -> stringResource(R.string.mihomo_profile_raw_unavailable)
                        HomeAppRoutingBadge.FindProcessModeOff -> stringResource(R.string.mihomo_app_routing_badge_process_off)
                        HomeAppRoutingBadge.NonRuleMode -> stringResource(R.string.mihomo_app_routing_badge_non_rule)
                        else -> ""
                    }
                    if (issueText.isNotEmpty()) {
                        AsteriskInfoChip(text = issueText, tone = AsteriskChipTone.Error)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (previewLines.isNotEmpty()) {
                    previewLines.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurface,
                            maxLines = if (previewLines.size == 1) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val remaining = (state.activeRuleCount - previewLines.size).coerceAtLeast(0)
                    if (remaining > 0) {
                        Text(
                            text = stringResource(R.string.dva_home_routing_tile_more, remaining),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            maxLines = 1,
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.dva_home_routing_tile_empty),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Isolated 1Hz single-row 4-column HUD telemetry strip replacing the bulky 2x2 monitoring grid.
 */
@Composable
private fun HomeCompactTelemetryStrip(
    navigator: Navigator,
) {
    val services = LocalAppServices.current
    val monitoringOverviewState by remember(services.monitoring) {
        services.monitoring.state
            .map(::buildHomeMonitoringOverviewState)
            .distinctUntilChanged()
            .sample(HomeUiSampleIntervalMillis.milliseconds)
    }.collectAsState(initial = services.homeMonitoringOverviewSnapshot())
    val openResource = remember(navigator) { { navigator.push(AppRoute.ResourceMonitor) } }
    val openConnections = remember(navigator) { { navigator.push(AppRoute.ConnectionsMonitor) } }
    val openTraffic = remember(navigator) { { navigator.push(AppRoute.TrafficMonitor) } }
    val openNetwork = remember(navigator) { { navigator.push(AppRoute.NetworkMonitor) } }
    val activeConnections = if (monitoringOverviewState.serviceRunning) {
        val total = (monitoringOverviewState.directConnectionCount ?: 0) +
            (monitoringOverviewState.proxyConnectionCount ?: 0)
        total.toString()
    } else {
        HomeUnavailableValue
    }
    val (ipv4, _) = homeNetworkValues(monitoringOverviewState)

    AsteriskPageCard(modifier = HomeContentModifier) {
        val colors = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TelemetryHudSlot(
                icon = Icons.Rounded.Memory,
                iconTint = colors.primary,
                label = stringResource(R.string.home_monitor_resource),
                value = homeResourceCpuText(monitoringOverviewState),
                onClick = openResource,
                modifier = Modifier.weight(1f),
            )
            VerticalDivider(modifier = Modifier.height(34.dp), color = colors.outlineVariant.copy(alpha = 0.5f))
            TelemetryHudSlot(
                icon = Icons.Rounded.Lan,
                iconTint = colors.secondary,
                label = stringResource(R.string.home_monitor_connections),
                value = activeConnections,
                onClick = openConnections,
                modifier = Modifier.weight(1f),
            )
            VerticalDivider(modifier = Modifier.height(34.dp), color = colors.outlineVariant.copy(alpha = 0.5f))
            TelemetryHudSlot(
                icon = Icons.Rounded.DataUsage,
                iconTint = DvaPalette.HeadsetLime,
                label = stringResource(R.string.home_monitor_traffic),
                value = monitoringOverviewState.todayTrafficBytes.toReadableBytes(),
                onClick = openTraffic,
                modifier = Modifier.weight(1f),
            )
            VerticalDivider(modifier = Modifier.height(34.dp), color = colors.outlineVariant.copy(alpha = 0.5f))
            TelemetryHudSlot(
                icon = Icons.Rounded.Public,
                iconTint = DvaPalette.PlugsuitSky,
                label = stringResource(R.string.home_monitor_network),
                value = ipv4,
                onClick = openNetwork,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TelemetryHudSlot(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(AsteriskShapeTokens.ExtraSmallContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Isolated 1Hz leaf collecting [HomeMonitoringOverviewState] so monitoring ticks never recompose
 * the controller, app routing, or subscription cards. Uses balanced tile heights without
 * [androidx.compose.foundation.layout.IntrinsicSize.Max] double-measure passes.
 */
@Composable
private fun HomeMonitoringSection(
    proxyRunning: Boolean,
    navigator: Navigator,
) {
    val services = LocalAppServices.current
    val monitoringOverviewState by remember(services.monitoring) {
        services.monitoring.state
            .map(::buildHomeMonitoringOverviewState)
            .distinctUntilChanged()
            .sample(HomeUiSampleIntervalMillis.milliseconds)
    }.collectAsState(initial = services.homeMonitoringOverviewSnapshot())
    val openResource = remember(navigator) { { navigator.push(AppRoute.ResourceMonitor) } }
    val openConnections = remember(navigator) { { navigator.push(AppRoute.ConnectionsMonitor) } }
    val openTraffic = remember(navigator) { { navigator.push(AppRoute.TrafficMonitor) } }
    val openNetwork = remember(navigator) { { navigator.push(AppRoute.NetworkMonitor) } }
    val useFixedHeight = LocalDensity.current.fontScale <= 1.15f

    Column(
        modifier = HomeContentModifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MonitoringEntryCard(
                title = stringResource(R.string.home_monitor_resource),
                icon = Icons.Rounded.Memory,
                onClick = openResource,
                fixedHeight = useFixedHeight,
                modifier = Modifier.weight(1f),
            ) {
                TileInlineMetric(
                    label = stringResource(R.string.monitor_resource_card_cpu),
                    value = homeResourceCpuText(monitoringOverviewState),
                )
                Spacer(Modifier.height(6.dp))
                TileInlineMetric(
                    label = stringResource(R.string.monitor_resource_card_memory),
                    value = homeResourceMemoryText(monitoringOverviewState),
                )
            }
            MonitoringEntryCard(
                title = stringResource(R.string.home_monitor_connections),
                icon = Icons.Rounded.Lan,
                onClick = openConnections,
                fixedHeight = useFixedHeight,
                modifier = Modifier.weight(1f),
            ) {
                TileInlineMetric(
                    label = stringResource(R.string.monitor_filter_direct),
                    value = monitoringOverviewState.directConnectionCount
                        ?.takeIf { monitoringOverviewState.serviceRunning }?.toString() ?: HomeUnavailableValue,
                )
                Spacer(Modifier.height(6.dp))
                TileInlineMetric(
                    label = stringResource(R.string.monitor_filter_proxy),
                    value = monitoringOverviewState.proxyConnectionCount
                        ?.takeIf { monitoringOverviewState.serviceRunning }?.toString() ?: HomeUnavailableValue,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MonitoringEntryCard(
                title = stringResource(R.string.home_monitor_traffic),
                icon = Icons.Rounded.DataUsage,
                onClick = openTraffic,
                fixedHeight = useFixedHeight,
                modifier = Modifier.weight(1f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.home_traffic_today),
                        modifier = Modifier.alignByBaseline(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = monitoringValueText(monitoringOverviewState.todayTrafficBytes.toReadableBytes()),
                        modifier = Modifier.weight(1f).alignByBaseline(),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(8.dp))
                HomeAccumulatedTrafficMetrics(proxyRunning = proxyRunning)
            }
            MonitoringEntryCard(
                title = stringResource(R.string.home_monitor_network),
                icon = Icons.Rounded.Public,
                onClick = openNetwork,
                fixedHeight = useFixedHeight,
                modifier = Modifier.weight(1f),
            ) {
                val (ipv4, ipv6) = homeNetworkValues(monitoringOverviewState)
                TileStackedMetric(label = stringResource(R.string.common_ipv4), value = ipv4)
                Spacer(Modifier.height(2.dp))
                TileStackedMetric(label = stringResource(R.string.common_ipv6), value = ipv6)
            }
        }
    }
}

@Composable
private fun HomeAccumulatedTrafficMetrics(proxyRunning: Boolean) {
    val services = LocalAppServices.current
    val totals by remember(services.mihomoRuntime) {
        services.mihomoRuntime.state
            .map { state -> state.traffic.totalUp to state.traffic.totalDown }
            .distinctUntilChanged()
            .sample(HomeUiSampleIntervalMillis.milliseconds)
    }.collectAsState(initial = services.homeAccumulatedTrafficSnapshot())
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TrafficMetric(
            label = stringResource(R.string.home_accumulated_upload),
            value = formatHomeRuntimeBytes(totals.first.takeIf { proxyRunning }),
        )
        TrafficMetric(
            label = stringResource(R.string.home_accumulated_download),
            value = formatHomeRuntimeBytes(totals.second.takeIf { proxyRunning }),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeAppRoutingCard(
    state: HomeAppRoutingEntryState,
    onClick: () -> Unit,
) {
    val (iconContainerColor, iconContentColor) = when (state.badge) {
        HomeAppRoutingBadge.RawConfig,
        HomeAppRoutingBadge.Unavailable ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer

        HomeAppRoutingBadge.FindProcessModeOff,
        HomeAppRoutingBadge.NonRuleMode ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer

        HomeAppRoutingBadge.ActiveCount ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer

        HomeAppRoutingBadge.None ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    val subtitle = when (state.status) {
        HomeAppRoutingStatus.NoProfile ->
            stringResource(R.string.mihomo_app_routing_home_subtitle_no_profile)

        HomeAppRoutingStatus.RawConfigMode ->
            stringResource(R.string.mihomo_app_routing_home_subtitle_raw)

        HomeAppRoutingStatus.Active -> pluralStringResource(
            R.plurals.mihomo_app_routing_home_subtitle_active,
            state.activeRuleCount,
            state.activeRuleCount,
            state.profileName.ifBlank { stringResource(R.string.home_current_profile) },
        )

        HomeAppRoutingStatus.Empty ->
            stringResource(R.string.mihomo_app_routing_home_subtitle_empty)
    }
    val badgeSpec: Pair<String, AsteriskChipTone>? = when (state.badge) {
        HomeAppRoutingBadge.None -> null
        HomeAppRoutingBadge.ActiveCount -> pluralStringResource(
            R.plurals.mihomo_app_routing_home_count_badge,
            state.activeRuleCount,
            state.activeRuleCount,
        ) to AsteriskChipTone.Primary

        HomeAppRoutingBadge.RawConfig ->
            stringResource(R.string.mihomo_profile_raw_chip) to AsteriskChipTone.Error

        HomeAppRoutingBadge.Unavailable ->
            stringResource(R.string.mihomo_profile_raw_unavailable) to AsteriskChipTone.Error

        HomeAppRoutingBadge.FindProcessModeOff ->
            stringResource(R.string.mihomo_app_routing_badge_process_off) to AsteriskChipTone.Tertiary

        HomeAppRoutingBadge.NonRuleMode ->
            stringResource(R.string.mihomo_app_routing_badge_non_rule) to AsteriskChipTone.Tertiary
    }

    AsteriskPageCard(
        modifier = HomeContentModifier,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = AsteriskShapeTokens.SmallContainer,
                color = iconContainerColor,
                contentColor = iconContentColor,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.AltRoute,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.mihomo_app_routing_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    badgeSpec?.let { (badgeText, badgeTone) ->
                        AsteriskInfoChip(
                            text = badgeText,
                            tone = badgeTone,
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomeControllerCard(
    fillRow: Boolean,
    controllerState: HomeControllerState,
    showServiceSwitch: Boolean,
    operationInProgress: Boolean,
    onModeSelected: (Int) -> Unit,
    onOpenConfiguration: () -> Unit,
    onOpenNode: () -> Unit,
) {
    val serviceEnabled = controllerState.serviceStatus == HomeServiceStatus.Enabled
    val serviceControl = LocalHomeServiceControl.current
    val operationLabelRes = serviceControl.inProgressLabelRes
        .takeUnless { !showServiceSwitch && serviceControl.operation == HomeServiceOperation.Applying }
    val serviceStatus = stringResource(
        operationLabelRes ?: if (serviceEnabled) R.string.home_service_enabled else R.string.home_service_disabled,
    )
    val colors = MaterialTheme.colorScheme
    val colorAnimationSpec = AsteriskMotion.effects<Color>()
    // Stopped uses the error scheme so the hero reads as "needs attention".
    val heroContainer by animateColorAsState(
        targetValue = if (serviceEnabled) colors.primary else colors.error,
        animationSpec = colorAnimationSpec,
        label = "home-service-container-color",
    )
    val heroContent by animateColorAsState(
        targetValue = if (serviceEnabled) colors.onPrimary else colors.onError,
        animationSpec = colorAnimationSpec,
        label = "home-service-content-color",
    )
    val modeChipContainer by animateColorAsState(
        targetValue = if (serviceEnabled) colors.secondaryContainer else colors.onError,
        animationSpec = colorAnimationSpec,
        label = "home-service-mode-chip-container-color",
    )
    val modeChipContent by animateColorAsState(
        targetValue = if (serviceEnabled) colors.onSecondaryContainer else colors.error,
        animationSpec = colorAnimationSpec,
        label = "home-service-mode-chip-content-color",
    )
    // The secondary layer is the base card: the accent card sits inside it and
    // the strip below that inner card is the "chin" holding the rows and the mode switch.
    Surface(
        modifier = HomeContentModifier.then(if (fillRow) Modifier.fillMaxHeight() else Modifier),
        shape = RoundedCornerShape(HomeChinOuterRadius),
        color = homeChinBaseColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(HomeChinInset),
            verticalArrangement = Arrangement.spacedBy(HomeChinStripPadding),
        ) {
            HomeServiceHeroCard(
                serviceEnabled = serviceEnabled,
                runMode = controllerState.runMode,
                serviceStatus = serviceStatus,
                showServiceSwitch = showServiceSwitch,
                heroContainer = heroContainer,
                heroContent = heroContent,
                modeChipContainer = modeChipContainer,
                modeChipContent = modeChipContent,
            )
            controllerState.primaryRows
                .filter { row -> row.kind == HomePrimaryRowKind.Node }
                .forEach { row ->
                    HomeCurrentNodeRow(
                        nodeName = row.value,
                        mihomoMode = controllerState.mihomoMode,
                        serviceEnabled = serviceEnabled,
                        onOpenProxies = onOpenNode,
                    )
                }
            controllerState.primaryRows
                .filter { row -> row.kind == HomePrimaryRowKind.Configuration }
                .forEach { row ->
                    HomeChinRow(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.home_current_profile),
                        value = row.value ?: stringResource(R.string.mihomo_dashboard_no_profile),
                        onClick = onOpenConfiguration,
                    )
                }
            Column(
                modifier = Modifier
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AsteriskSegmentedControl(
                    items = homeModeOptions().map { option ->
                        AsteriskSegmentItem(value = option.mode, label = option.label)
                    },
                    selectedValue = controllerState.mihomoMode,
                    onSelected = onModeSelected,
                    enabled = !controllerState.mihomoModeReadOnly && !operationInProgress,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primary,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                    textStyle = MaterialTheme.typography.labelMedium,
                    // Fill the 48dp touch target so it adds no invisible vertical gap.
                    minHeight = 48.dp,
                )
            }
        }
    }
}

/**
 * Isolated leaf for the hero card so the 1Hz uptime ticker never recomposes the rest of
 * [HomeControllerCard] (current node row, profile row, or mode segmented control).
 */
@Composable
private fun HomeServiceHeroCard(
    serviceEnabled: Boolean,
    runMode: Int,
    serviceStatus: String,
    showServiceSwitch: Boolean,
    heroContainer: Color,
    heroContent: Color,
    modeChipContainer: Color,
    modeChipContent: Color,
) {
    val uptime = rememberServiceUptimeText(
        proxyRunning = serviceEnabled,
        runMode = runMode,
    )
    // The runtime line keeps its slot when the service is down, so the status
    // card never changes height between running and stopped states.
    val runtimeText = uptime ?: HomeServiceUptimePlaceholder
    AsteriskFocusSurface(
        title = serviceStatus,
        modifier = Modifier.fillMaxWidth(),
        density = FocusDensity.Large,
        // The runtime sits right under the service status line.
        summary = runtimeText,
        // Monospace keeps the --:--:-- placeholder exactly as wide as the
        // running clock, so the card never resizes when the service starts.
        summaryStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        summaryContentDescription = uptime
            ?.let { value -> stringResource(R.string.home_service_uptime, value) }
            ?: serviceStatus,
        stateIcon = if (serviceEnabled) Icons.Rounded.VpnLock else Icons.Rounded.PublicOff,
        // The inner card is the accent one, matching the accent colour
        // picked in Settings > Personalization.
        containerColor = heroContainer,
        contentColor = heroContent,
        // Inset by exactly the radius difference, so the gap to the
        // base card stays even along the straight edges and around the
        // corner arcs alike.
        shapeOverride = RoundedCornerShape(HomeChinInnerRadius),
        primaryAction = {
            if (showServiceSwitch) {
                HomeServiceSwitch(
                    checked = serviceEnabled,
                    containerColor = heroContainer,
                    contentColor = heroContent,
                )
            } else {
                ServiceModeChip(
                    modeLabel = runModeLabel(runMode),
                    containerColor = modeChipContainer,
                    contentColor = modeChipContent,
                )
            }
        },
        forcePrimaryActionStacked = shouldStackHomeServiceRuntimeSummary(),
    )
}

/** The slice of the runtime the current-node row reads; it changes only with the proxy snapshot or a test. */
private data class HomeNodeRuntime(
    val running: Boolean = false,
    val proxies: MihomoProxiesState = MihomoProxiesState(),
    val delayTestingTarget: MihomoDelayTarget? = null,
    val delayTestingPending: Set<MihomoProxyNodeId> = emptySet(),
)

private fun MihomoRuntimeRepository.homeNodeRuntimeSnapshot() = state.value.toHomeNodeRuntime()

private fun MihomoRuntimeState.toHomeNodeRuntime() = HomeNodeRuntime(
    running = running,
    proxies = proxies,
    delayTestingTarget = delayTestingTarget,
    delayTestingPending = delayTestingNodeIds,
)

/**
 * Current proxy: caption + name, no surface of its own, opening the proxy tab. Kept apart from the
 * hero so a proxy snapshot or a delay test recomposes only this row. The chip re-tests the node the
 * selection resolves to; Direct mode and the built-in outbounds have nothing to test.
 */
@Composable
private fun HomeCurrentNodeRow(
    nodeName: String?,
    mihomoMode: Int,
    serviceEnabled: Boolean,
    onOpenProxies: () -> Unit,
) {
    val services = LocalAppServices.current
    val mihomoRuntime = services.mihomoRuntime
    // The unsampled flow pushes a traffic sample every second; map it down first.
    val runtime by remember(mihomoRuntime) {
        mihomoRuntime.state
            .map { state -> state.toHomeNodeRuntime() }
            .distinctUntilChanged()
    }.collectAsState(initial = mihomoRuntime.homeNodeRuntimeSnapshot())
    val stateStore = LocalAppStateStore.current
    val activeNode = remember(runtime.proxies) { runtime.proxies.activeNodeId() }
    val testableNode = activeNode?.takeIf { id ->
        serviceEnabled && runtime.running && mihomoMode != MihomoModeDirect &&
            !(id.providerName == null && id.name.uppercase() in HomeBuiltInOutbounds)
    }
    HomeChinRow(
        icon = Icons.Rounded.Dns,
        title = stringResource(R.string.home_current_proxy),
        value = nodeName ?: stringResource(R.string.home_no_proxy),
        onClick = onOpenProxies,
    ) {
        if (testableNode != null) {
            val node = runtime.proxies.node(testableNode)
            val testing = when (val target = runtime.delayTestingTarget) {
                is MihomoDelayTarget.Node -> target.id == testableNode
                is MihomoDelayTarget.Provider -> target.name == testableNode.providerName
                null -> testableNode in runtime.delayTestingPending
            }
            NodeDelayChip(
                testing = testing,
                delay = node.delay,
                delayStatus = node.delayStatus,
                onClick = {
                    if (mihomoRuntime.state.value.canStartProxyDelayTest(testableNode)) {
                        services.appScope.launch {
                            mihomoRuntime.testProxyDelay(stateStore.state.value, testableNode)
                        }
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
        }
    }
}

/** One row of the chin: glyph, caption above a value, an optional trailing slot and a chevron. */
@Composable
private fun HomeChinRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // Both rows reserve the delay chip's 48dp touch target plus symmetric padding.
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Latency readout for the active node: tap re-tests it. */
@Composable
private fun NodeDelayChip(
    testing: Boolean,
    delay: Int?,
    delayStatus: MihomoDelayStatus?,
    onClick: () -> Unit,
) {
    // Same reading as the proxy list, so both show one status for the node.
    val text = when {
        testing -> stringResource(R.string.mihomo_dashboard_network_detection_checking)
        delayStatus == MihomoDelayStatus.Timeout -> stringResource(R.string.mihomo_proxies_delay_timeout)
        delayStatus == MihomoDelayStatus.Failed -> stringResource(R.string.mihomo_proxies_delay_failed)
        delayStatus == null || delay == null -> stringResource(R.string.mihomo_proxies_delay_not_tested)
        else -> stringResource(R.string.monitor_milliseconds, delay)
    }
    val tint = if (testing) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        mihomoDelayTint(delay, delayStatus)
    }
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun homeChinBaseColor(): Color = lerp(
    MaterialTheme.colorScheme.secondaryContainer,
    MaterialTheme.colorScheme.surface,
    0.55f,
)

/**
 * Isolated 1Hz leaf collecting [HomeTrafficPresentation] so live speed/chart ticks never
 * recompose sibling dashboard cards.
 */
@Composable
private fun HomeNetworkActivityCard(
    proxyRunning: Boolean,
    chartStyle: Int,
    fillRow: Boolean,
    stackHeading: Boolean,
    awaitingSamples: Boolean,
) {
    val services = LocalAppServices.current
    val trafficPresentation by remember(services.mihomoRuntime) {
        services.mihomoRuntime.state
            .map { state -> state.traffic }
            .sample(HomeUiSampleIntervalMillis.milliseconds)
            .map { traffic ->
                HomeTrafficPresentation(
                    traffic = traffic,
                    samples = services.mihomoRuntime.trafficHistorySnapshot(HomeNetworkSampleLimit),
                )
            }
            .distinctUntilChanged()
    }.collectAsState(initial = services.homeTrafficPresentationSnapshot())
    val networkActivityState = remember(proxyRunning, trafficPresentation) {
        val traffic = trafficPresentation.traffic
        val trafficAvailable = proxyRunning && traffic.connected
        HomeNetworkActivityState(
            accumulatedUploadBytes = traffic.totalUp.takeIf { proxyRunning },
            accumulatedDownloadBytes = traffic.totalDown.takeIf { proxyRunning },
            uploadBytesPerSecond = traffic.latest.up.takeIf { trafficAvailable },
            downloadBytesPerSecond = traffic.latest.down.takeIf { trafficAvailable },
            networkSamples = trafficPresentation.samples.takeLast(HomeNetworkSampleLimit).takeIf { trafficAvailable }.orEmpty(),
        )
    }
    NetworkActivityCard(
        networkActivityState = networkActivityState,
        chartStyle = chartStyle,
        fillRow = fillRow,
        stackHeading = stackHeading,
        awaitingSamples = awaitingSamples,
    )
}

@Composable
private fun NetworkActivityCard(
    networkActivityState: HomeNetworkActivityState,
    chartStyle: Int,
    fillRow: Boolean,
    stackHeading: Boolean,
    awaitingSamples: Boolean,
) {
    val cardModifier = if (fillRow) {
        val minimumHeight = if (stackHeading) 216.dp else 184.dp
        HomeContentModifier.fillMaxHeight().heightIn(min = minimumHeight)
    } else {
        HomeContentModifier
    }
    AsteriskPageCard(modifier = cardModifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fillRow) Modifier.fillMaxHeight() else Modifier)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            if (stackHeading) {
                NetworkActivityTitle()
                Spacer(Modifier.height(4.dp))
                NetworkActivityRates(state = networkActivityState)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    NetworkActivityTitle(modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    NetworkActivityRates(
                        state = networkActivityState,
                        modifier = Modifier.weight(1.6f),
                        arrangement = Arrangement.End,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val plotModifier = Modifier.fillMaxWidth().then(
                if (fillRow) Modifier.weight(1f)
                else Modifier.height(
                    if (LocalIsWideScreen.current && !networkActivityState.hasNetworkSamples) 80.dp
                    else NetworkActivityChartHeight,
                ),
            )
            when {
                !networkActivityState.hasNetworkSamples -> Box(
                    modifier = plotModifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (fillRow && awaitingSamples) R.string.home_waiting_for_network_samples
                            else R.string.home_no_network_activity,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                chartStyle == NetworkActivityStyleLines -> NetworkActivityLineChart(
                    state = networkActivityState,
                    reserveAxisSpace = fillRow,
                    modifier = plotModifier,
                )

                else -> NetworkActivityChart(
                    state = networkActivityState,
                    reserveAxisSpace = fillRow,
                    modifier = plotModifier,
                )
            }
        }
    }
}

@Composable
private fun NetworkActivityTitle(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.home_network_activity),
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun NetworkActivityRates(
    state: HomeNetworkActivityState,
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Horizontal = Arrangement.Start,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = arrangement,
    ) {
        NetworkSpeedValue(
            icon = Icons.Rounded.ArrowUpward,
            iconDescription = stringResource(R.string.monitor_connections_upload),
            tint = MaterialTheme.colorScheme.tertiary,
            value = formatHomeSpeed(state.uploadBytesPerSecond),
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(NetworkSpeedPairSpacing))
        NetworkSpeedValue(
            icon = Icons.Rounded.ArrowDownward,
            iconDescription = stringResource(R.string.monitor_connections_download),
            tint = MaterialTheme.colorScheme.primary,
            value = formatHomeSpeed(state.downloadBytesPerSecond),
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/**
 * Line variant of the network activity chart: download and upload are drawn as two smooth curves on
 * one shared scale (each taller than the other by exactly their ratio, since both are bytes per
 * second), and each curve carries a decorative gradient down to the baseline.
 */
@Composable
private fun NetworkActivityLineChart(
    state: HomeNetworkActivityState,
    reserveAxisSpace: Boolean,
    modifier: Modifier = Modifier,
) {
    val samples = state.networkSamples
    val bands = remember(samples) { buildNetworkActivityLineBands(samples, NetworkActivitySlotCount, download = { it.down }, upload = { it.up }) }
    val downloadColor = MaterialTheme.colorScheme.primary
    val uploadColor = MaterialTheme.colorScheme.tertiary
    Column(modifier = modifier) {
        // Both curves share one scale, so the axis carries one label: the top of that scale.
        // It gets a thin row of its own so the plot keeps the full card width.
        NetworkActivityAxisLabel(
            scaleBytes = bands.scaleBytes,
            reserveSpace = reserveAxisSpace,
            modifier = Modifier.align(Alignment.End),
        )
        Spacer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(
                    if (bands.sampleCount == 0) {
                        Modifier
                    } else {
                        Modifier.drawDualSmoothAreaLines(
                            primaryValues = bands.downloadEdge,
                            primaryColor = downloadColor,
                            secondaryValues = bands.uploadEdge,
                            secondaryColor = uploadColor,
                            strokeWidth = NetworkActivityAreaStrokeWidth,
                        )
                    },
                ),
        )
    }
}

@Composable
private fun NetworkSpeedValue(
    icon: ImageVector,
    iconDescription: String,
    tint: Color,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = iconDescription,
            tint = tint,
            modifier = Modifier.size(NetworkSpeedIconSize),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = value,
            // Tabular figures keep the two rates from jittering as digits change.
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

@Composable
private fun NetworkActivityChart(
    state: HomeNetworkActivityState,
    reserveAxisSpace: Boolean,
    modifier: Modifier = Modifier,
) {
    val samples = state.networkSamples
    val waveform = remember(samples) {
        buildNetworkActivityWaveform(samples, NetworkActivitySlotCount, download = { it.down }, upload = { it.up })
    }
    val downloadRamp = rememberDottedWaveformRamp(MaterialTheme.colorScheme.primary)
    val uploadRamp = rememberDottedWaveformRamp(MaterialTheme.colorScheme.tertiary)
    Column(modifier = modifier) {
        NetworkActivityAxisLabel(
            scaleBytes = waveform.downloadScaleBytes,
            reserveSpace = reserveAxisSpace,
            modifier = Modifier.align(Alignment.End),
        )
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (waveform.sampleCount == 0) return@Canvas
            val dotRadius = DottedWaveformDotRadius.toPx()
            drawDottedWaveform(
                amplitudes = waveform.download,
                slotCount = NetworkActivitySlotCount,
                dotRadius = dotRadius,
                direction = NetworkActivityDownloadDirection,
                ramp = downloadRamp,
                verticalDotPitch = dotRadius * NetworkActivityVerticalPitchScale,
            )
            drawDottedWaveform(
                amplitudes = waveform.upload,
                slotCount = NetworkActivitySlotCount,
                dotRadius = dotRadius,
                direction = NetworkActivityUploadDirection,
                ramp = uploadRamp,
                verticalDotPitch = dotRadius * NetworkActivityVerticalPitchScale,
            )
        }
        // The far edge of each half owns its own scale, so a slow upload never
        // inherits the download range.
        NetworkActivityAxisLabel(
            scaleBytes = waveform.uploadScaleBytes,
            reserveSpace = reserveAxisSpace,
            modifier = Modifier.align(Alignment.End),
        )
    }
}

@Composable
private fun NetworkActivityAxisLabel(
    scaleBytes: Long,
    reserveSpace: Boolean,
    modifier: Modifier = Modifier,
) {
    if (scaleBytes <= 0L && !reserveSpace) return
    Text(
        text = if (scaleBytes > 0L) formatHomeSpeed(scaleBytes) else "",
        modifier = modifier.heightIn(min = NetworkActivityAxisLabelHeight),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        lineHeight = 14.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

@Composable
private fun SubscriptionSummaryCard(
    summary: HomeSubscriptionSummary?,
    providerUsageState: MihomoProviderUsageLoadState,
    providerUsagePending: Boolean,
    onProviderUsageRetry: () -> Unit,
) {
    val content = buildHomeSubscriptionContent(
        primary = summary,
        providers = providerUsageState,
        providersPending = providerUsagePending,
    )
    AsteriskPageCard(modifier = HomeContentModifier) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.home_subscription_summary),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (content.showEmpty) {
                Text(
                    text = stringResource(R.string.home_no_subscription),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (content.showPrimary) {
                requireNotNull(summary)
                SubscriptionUsage(summary)
            }
            if (content.showProviders) {
                if (content.showProviderDivider) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                HomeProviderUsageSummary(
                    state = providerUsageState,
                    providerItems = content.providerItems,
                    onRetry = onProviderUsageRetry,
                )
            }
        }
    }
}

@Composable
private fun HomeProviderUsageSummary(
    state: MihomoProviderUsageLoadState,
    providerItems: List<MihomoProviderUsageItem>,
    onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.mihomo_profile_provider_usage_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        when (state) {
            MihomoProviderUsageLoadState.Hidden -> Unit
            MihomoProviderUsageLoadState.Loading -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.mihomo_profile_provider_usage_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            MihomoProviderUsageLoadState.RequiresProxyRunning -> Text(
                text = stringResource(R.string.mihomo_profile_provider_usage_requires_proxy),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            MihomoProviderUsageLoadState.Failed -> Surface(
                onClick = onRetry,
                color = Color.Transparent,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.mihomo_profile_provider_usage_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.mihomo_profile_provider_usage_retry),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            is MihomoProviderUsageLoadState.Ready -> HomeProviderUsageReady(providerItems)
        }
    }
}

@Composable
private fun HomeProviderUsageReady(items: List<MihomoProviderUsageItem>) {
    if (items.isEmpty()) {
        Text(
            text = stringResource(R.string.mihomo_proxy_providers_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEachIndexed { index, item ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            HomeProviderUsageItemRow(item)
        }
    }
}

@Composable
private fun HomeProviderUsageItemRow(item: MihomoProviderUsageItem) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = item.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        when (item.kind) {
            MihomoProviderUsageKind.Metered -> {
                SubscriptionUsage(requireNotNull(item.toHomeSubscriptionSummaryOrNull()))
            }

            MihomoProviderUsageKind.Unlimited -> {
                Text(
                    text = stringResource(R.string.mihomo_provider_traffic_unlimited),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                SubscriptionExpiry(item.expireAtSeconds)
            }

            MihomoProviderUsageKind.Missing -> ProviderUsageStatus(
                text = stringResource(R.string.mihomo_profile_provider_usage_missing),
            )

            MihomoProviderUsageKind.Unavailable -> ProviderUsageStatus(
                text = stringResource(R.string.mihomo_profile_provider_usage_unavailable),
                error = true,
            )
        }
    }
}

@Composable
private fun ProviderUsageStatus(
    text: String,
    error: Boolean = false,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SubscriptionUsage(summary: HomeSubscriptionSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SubscriptionMetric(
                stringResource(R.string.home_subscription_used),
                summary.usedBytes.toReadableBytes(),
            )
            SubscriptionMetric(
                stringResource(R.string.home_subscription_total),
                summary.totalBytes.toReadableBytes(),
            )
            SubscriptionMetric(
                stringResource(R.string.home_subscription_remaining),
                summary.remainingBytes.toReadableBytes(),
            )
        }
        SubscriptionExpiry(summary.expireAtSeconds)
    }
}

@Composable
private fun SubscriptionExpiry(expireAtSeconds: Long) {
    Text(
        text = stringResource(
            R.string.home_subscription_expiry,
            formatExpiry(expireAtSeconds),
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SubscriptionMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun MonitoringEntryCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    fixedHeight: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier.then(
            if (fixedHeight) Modifier.height(HomeMonitoringTileHeight)
            else Modifier.heightIn(min = HomeMonitoringTileHeight),
        ),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 12.dp),
        ) {
            // Caption-sized title next to its glyph: the numbers below are what the tile is for.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** Label above its value, e.g. the two addresses on the network tile. */
@Composable
private fun TileStackedMetric(label: String, value: String) {
    Column(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "$label $value"
        },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Full-width rows share a trailing value edge and align text by its baseline. */
@Composable
private fun TileInlineMetric(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(
            text = label,
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = monitoringValueText(value),
            modifier = Modifier.weight(1f).alignByBaseline(),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Keep the existing byte and CPU formatting, with quieter, smaller units. */
@Composable
private fun monitoringValueText(value: String): AnnotatedString {
    val unitStart = value.indexOf(' ').takeIf { it >= 0 } ?: value.indexOf('%')
    return buildAnnotatedString {
        if (unitStart < 0) {
            append(value)
        } else {
            append(value.substring(0, unitStart))
            withStyle(
                SpanStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                append(value.substring(unitStart))
            }
        }
    }
}

@Composable
private fun TrafficMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "$label $value"
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f).alignByBaseline(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = monitoringValueText(value),
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun runModeLabel(runMode: Int): String {
    return stringResource(
        when (runMode) {
            RunModeTproxy -> R.string.home_run_mode_tproxy
            RunModeTun -> R.string.home_run_mode_tun
            RunModeTun2Socks -> R.string.home_run_mode_tun2socks
            RunModeBpf2Socks -> R.string.home_run_mode_bpf2socks
            else -> R.string.settings_run_mode_vpn_service
        },
    )
}

@Composable
private fun homeModeOptions(): List<HomeModeOption> {
    return listOf(
        HomeModeOption(MihomoModeRule, stringResource(R.string.mihomo_mode_rule)),
        HomeModeOption(MihomoModeGlobal, stringResource(R.string.mihomo_mode_global)),
        HomeModeOption(MihomoModeDirect, stringResource(R.string.mihomo_mode_direct)),
    )
}

@Composable
private fun homeResourceCpuText(monitoringState: HomeMonitoringOverviewState): String {
    if (!monitoringState.serviceRunning) return stringResource(R.string.home_value_unavailable)
    return monitoringState.resourceCpuPercent
        ?.let { value -> "%.1f%%".format(value) }
        ?: stringResource(R.string.home_value_unavailable)
}

@Composable
private fun homeResourceMemoryText(monitoringState: HomeMonitoringOverviewState): String {
    if (!monitoringState.serviceRunning) return stringResource(R.string.home_value_unavailable)
    return monitoringState.resourceMemoryBytes
        ?.toReadableBytes()
        ?: stringResource(R.string.home_value_unavailable)
}

@Composable
private fun homeNetworkValues(homeState: HomeMonitoringOverviewState): Pair<String, String> {
    val unavailable = stringResource(R.string.home_value_unavailable)
    val ipv4 = homeState.networkRows
        .firstOrNull { row -> row.kind == HomeNetworkRowKind.Ipv4 }
        ?.value ?: unavailable
    val ipv6 = homeState.networkRows
        .firstOrNull { row -> row.kind == HomeNetworkRowKind.Ipv6 }
        ?.value ?: unavailable
    return ipv4 to ipv6
}

private fun formatHomeSpeed(bytes: Long?): String {
    return if (bytes == null) formatHomeRuntimeBytes(null) else "${formatHomeRuntimeBytes(bytes)}/s"
}

private fun formatExpiry(expireAtSeconds: Long): String {
    if (expireAtSeconds <= 0L) return HomeUnavailableValue
    return (expireAtSeconds * 1_000L).toReadableDateOrDash()
}

private data class HomeModeOption(
    val mode: Int,
    val label: String,
)

private const val HomeUiSampleIntervalMillis = 1_000L

private const val HomeServiceUptimePlaceholder = "--:--:--"

// Mihomo's built-in outbounds; the core has no latency to report for them.
private val HomeBuiltInOutbounds = setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE")

// The x axis keeps this many fixed columns no matter how many samples are buffered; the newest
// sample sits in the rightmost column. It mirrors the sample limit of the home traffic state.
private const val NetworkActivitySlotCount = HomeNetworkSampleLimit

// The lattice pitch doubles as the vertical step, so a wide card would only get a few rows; this
// keeps rows at 2.6 dot diameters instead, which is fine enough to read a burst.
private const val NetworkActivityVerticalPitchScale = 2.6f

private val HomeMonitoringTileHeight = 148.dp

private val NetworkActivityChartHeight = 120.dp
private val NetworkActivityInlineHeadingWidth = 852.dp

/** One thin row per axis label; the plot keeps everything else. */
private val NetworkActivityAxisLabelHeight = 14.dp
private val NetworkSpeedIconSize = 18.dp
private val NetworkActivityAreaStrokeWidth = 2.dp
private val NetworkSpeedPairSpacing = 14.dp

// Download grows upwards from the middle, upload grows downwards; both share the same x positions.
private const val NetworkActivityDownloadDirection = -1f
private const val NetworkActivityUploadDirection = 1f

private val HomeContentModifier = Modifier
    .widthIn(max = 1120.dp)
    .fillMaxWidth()

// The secondary base card, the accent card nested inside it, and the inset
// that leaves the chin strip visible below the inner card.
private val HomeChinOuterRadius = 28.dp
private val HomeChinInnerRadius = 22.dp
// Equal to outer - inner radius, so the ring between the two cards is even
// along the edges and around the rounded corners.
private val HomeChinInset = 6.dp
private val HomeChinStripPadding = 6.dp

@Composable
private fun shouldStackHomeServiceRuntimeSummary(): Boolean =
    LocalWindowInfo.current.containerSize.width / LocalDensity.current.density < 360f

@Composable
private fun rememberServiceUptimeText(
    proxyRunning: Boolean,
    runMode: Int,
): String? {
    val services = LocalAppServices.current
    val uptimeMillis by produceState<Long?>(null, proxyRunning, runMode) {
        value = null
        if (!proxyRunning) return@produceState
        val expectedSource = if (runMode.isRootRunMode()) {
            ProcessStatsSourceKind.CoreProcess
        } else {
            ProcessStatsSourceKind.VpnProcess
        }
        while (true) {
            val resource = services.monitoring.state.value.resource
            value = resource.uptimeMillis
                .takeIf { resource.source == expectedSource }
                ?.let { it + (SystemClock.elapsedRealtime() - resource.uptimeMeasuredAtElapsedMillis).coerceAtLeast(0L) }
            delay(1_000L.milliseconds)
        }
    }
    if (!proxyRunning) return null
    return formatHomeServiceUptime(uptimeMillis)
}

@Composable
private fun HomeServiceSwitch(
    checked: Boolean,
    containerColor: Color,
    contentColor: Color,
) {
    val control = LocalHomeServiceControl.current
    val label = stringResource(
        control.inProgressLabelRes
            ?: if (checked) R.string.home_service_stop else R.string.home_service_start,
    )
    val checkedTrackColor = MaterialTheme.colorScheme.secondaryContainer

    Switch(
        checked = checked,
        onCheckedChange = { control.toggleService() },
        modifier = Modifier.semantics { contentDescription = label },
        enabled = !control.busy,
        thumbContent = {
            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                if (control.serviceOperationInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = LocalContentColor.current,
                        strokeWidth = 2.dp,
                    )
                } else if (checked) {
                    Icon(imageVector = Icons.Rounded.Check, contentDescription = null)
                }
            }
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = containerColor,
            checkedTrackColor = checkedTrackColor,
            checkedIconColor = contentColor,
            uncheckedThumbColor = contentColor,
            uncheckedTrackColor = Color.Transparent,
            uncheckedBorderColor = contentColor,
            disabledCheckedThumbColor = containerColor,
            disabledCheckedTrackColor = checkedTrackColor,
            disabledCheckedIconColor = contentColor,
            disabledUncheckedThumbColor = contentColor,
            disabledUncheckedTrackColor = Color.Transparent,
            disabledUncheckedBorderColor = contentColor,
            disabledUncheckedIconColor = containerColor,
        ),
    )
}

@Composable
private fun ServiceModeChip(
    modeLabel: String,
    containerColor: Color,
    contentColor: Color,
) {
    // Muted chip: secondaryContainer on onSecondaryContainer.
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = modeLabel,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}
