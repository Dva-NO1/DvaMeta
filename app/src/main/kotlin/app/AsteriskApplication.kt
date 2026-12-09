// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package app

import features.resources.runtime.ResourceAutoUpdateScheduler
import features.resources.resourceAutoUpdateIntervalMillis
import features.resources.ResourceFileUseCase
import features.resources.ResourceFileUpdateCoordinator
import features.resources.ResourceFileUpdateRequest
import features.resources.runtime.AndroidResourceFileDownloadCancellation
import android.app.Application
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import app.modes.RunModeVpnService
import app.modes.isRootRunMode
import features.boot.BootAutoConnect
import features.home.HomeServiceOperationState
import engine.mihomo.binding.MihomoBridge
import engine.mihomo.raw.usesRawMihomoConfig
import engine.mihomo.resolvePhysicalNetworkDnsServers
import engine.proxy.LocalProxyRuntime
import engine.vpn.AsteriskVpnService
import engine.vpn.VpnSession
import engine.vpn.enabledDirectAppRoutePackages
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlin.time.Duration.Companion.milliseconds
import app.effects.synchronizeProxyStatus
import app.effects.RunningConfigurationApplier
import androidx.compose.runtime.snapshotFlow
import engine.proxy.ProxyServiceResult
import engine.proxy.ProxyServiceUseCase
import features.home.HomeServiceOperation
import features.logs.AndroidAppLogger
import features.monitoring.MonitoringRepository
import features.monitoring.overlay.ConnectionMonitorOverlay
import features.resources.ResourceFileUpdateResult
import features.resources.isBusy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import ui.feedback.AndroidToastTipNotifier
import features.logs.AndroidCoreLogRepository
import features.logs.AndroidAsteriskdLogRepository
import features.logs.AndroidLogcatRepository
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import system.AndroidAppIconFetcher
import app.effects.AppActivityForegroundTracker
import app.effects.observeRootProxyStatus
import app.effects.MihomoRuntimeLifecycleCoordinator
import engine.mihomo.MihomoProfileContentStore
import engine.mihomo.CoreCapabilitiesStore
import engine.mihomo.runtime.MihomoRuntimeRepository
import data.AndroidAppStateStore
import engine.proxy.AndroidProxyEngine
import engine.proxy.ProfileApplyException
import engine.proxy.ProfileApplyFailure
import engine.proxy.ProfileApplyFeedbackState
import engine.proxy.ProxyEngineStartRequest
import engine.proxy.sanitizeProfileApplyFailureDetail
import system.AndroidRootShellGateway
import features.mihomo.provider.MihomoProviderUsageStateHolder
import features.mihomo.provider.loadSelectedMihomoProviderUsageState
import features.subscription.runtime.AndroidMihomoProfilePreparer
import features.subscription.runtime.AndroidSubscriptionScheduleGateway
import features.subscription.runtime.SubscriptionScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class AsteriskApplication : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal val homeServiceOperationState = HomeServiceOperationState()
    internal val profileApplyFeedback = ProfileApplyFeedbackState()
    internal val stateStore: AndroidAppStateStore by lazy {
        AndroidAppStateStore.get(applicationContext)
    }

    /** Shared by every entry point so proxy and traffic stats operations are serialized. */
    internal val proxyEngine: AndroidProxyEngine by lazy {
        AndroidProxyEngine(
            context = applicationContext,
            rootAccess = AndroidRootShellGateway(),
            appScope = appScope,
        )
    }
    internal val mihomoProfilePreparer: AndroidMihomoProfilePreparer by lazy {
        AndroidMihomoProfilePreparer(applicationContext)
    }
    internal val mihomoRuntime: MihomoRuntimeRepository by lazy { MihomoRuntimeRepository(appScope, this) }
    internal val monitoring: MonitoringRepository by lazy {
        MonitoringRepository(appScope, this, AndroidRootShellGateway(), stateStore, mihomoRuntime)
    }
    internal val connectionMonitorOverlay: ConnectionMonitorOverlay by lazy {
        ConnectionMonitorOverlay(this, appScope, monitoring, stateStore.state) { active, connectionsVisible ->
            foregroundTracker.setOverlayObservation(active, connectionsVisible)
        }
    }
    internal val mihomoProfileContentStore: MihomoProfileContentStore by lazy {
        MihomoProfileContentStore(this)
    }
    internal val mihomoProviderUsage: MihomoProviderUsageStateHolder by lazy {
        MihomoProviderUsageStateHolder(appScope) { appState ->
            loadSelectedMihomoProviderUsageState(
                context = this,
                contentStore = mihomoProfileContentStore,
                runtime = mihomoRuntime,
                appState = appState,
            )
        }
    }
    internal val mihomoRuntimeLifecycle: MihomoRuntimeLifecycleCoordinator by lazy {
        MihomoRuntimeLifecycleCoordinator(appScope, mihomoRuntime)
    }
    private val subscriptionScheduler: SubscriptionScheduler by lazy {
        SubscriptionScheduler(AndroidSubscriptionScheduleGateway(applicationContext))
    }

    private lateinit var foregroundTracker: AppActivityForegroundTracker

    private val resourceFileUseCase by lazy {
        ResourceFileUseCase(
            context = this,
            resourceFilePicker = { null },
            currentRunMode = { stateStore.state.value.runMode },
        )
    }
    internal val resourceFileUpdateCoordinator by lazy {
        ResourceFileUpdateCoordinator(
            scope = appScope,
            execute = { request ->
                when (request) {
                    is ResourceFileUpdateRequest.BuiltIn -> resourceFileUseCase.update(
                        kind = request.kind,
                        source = request.source,
                        options = request.options,
                    )
                    is ResourceFileUpdateRequest.All -> resourceFileUseCase.update(
                        source = request.source,
                        options = request.options,
                    )
                }
            },
            cancelRunning = AndroidResourceFileDownloadCancellation::cancel,
        )
    }

    /** Applies successful resource updates and selected-profile changes to a running core. */
    private val runningConfigurationApplier by lazy {
        RunningConfigurationApplier(
            scope = appScope,
            updatesBusy = resourceFileUpdateCoordinator.state.map { state -> state.isBusy },
            apply = { applyConfigurationToRunningCore() },
            reportFailure = { error ->
                AndroidAppLogger.error(RunningConfigurationLogTag, "Automatic configuration apply failed", error)
            },
        )
    }

    /**
     * Requests an apply whenever the selected profile (or any external profile referenced by
     * its active cross-profile app routes) changes in a way the core would see: a subscription
     * update or a save from any entry point. Selecting another profile is not an edit, and
     * stops the service on its own.
     */
    private fun applySelectedProfileChanges() {
        appScope.launch {
            var previous: SelectedMihomoProfileRuntimeSnapshot? = null
            var previousDirectBypass: List<String>? = null
            stateStore.state
                .map { state ->
                    val directBypass = if (state.runMode == RunModeVpnService || state.runMode.isRootRunMode()) {
                        state.enabledDirectAppRoutePackages()
                    } else {
                        emptyList()
                    }
                    state.selectedMihomoProfileRuntimeSnapshot() to directBypass
                }
                .distinctUntilChanged()
                .collect { (current, currentDirectBypass) ->
                    val prior = previous
                    val priorDirectBypass = previousDirectBypass
                    previous = current
                    previousDirectBypass = currentDirectBypass
                    if (prior == null) return@collect
                    if (prior.selectedProfileId != current.selectedProfileId) {
                        profileApplyFeedback.clear()
                        return@collect
                    }
                    // When VPN or ROOT direct-app bypass membership itself changed, applyProxyAppPolicyChanges()
                    // performs one clean service restart (which compiles the updated profile, updates OS/kernel
                    // bypass UIDs, and flushes stale DNS caches together), avoiding a redundant hot reload.
                    if (priorDirectBypass != currentDirectBypass) return@collect
                    if (prior.hasRuntimeRelevantChanges(current)) runningConfigurationApplier.request()
                }
        }
    }

    /**
     * Watches physical non-VPN network/DNS changes while a ROOT mode is running (strictly no-op in
     * VPN Service mode, which tracks live DNS via AndroidMihomoPlatformContext). When physical DNS
     * changes across WiFi <-> Cellular switches (e.g. LAN `10.0.0.1` <-> carrier DNS), recompiles
     * and hot-reloads `config.yaml`, flushes Mihomo DNS/Fake-IP caches & stale connections, and
     * clears Android `netd`'s per-network DNS cache.
     */
    @OptIn(FlowPreview::class)
    private fun observeRootPhysicalNetworkDnsChanges() {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return
        val networkChanges = MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkChanges.tryEmit(Unit)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                networkChanges.tryEmit(Unit)
            }

            override fun onLost(network: Network) {
                networkChanges.tryEmit(Unit)
            }
        }
        val registered = runCatching {
            connectivity.registerDefaultNetworkCallback(callback)
            true
        }.onFailure { error ->
            AndroidAppLogger.warn(RunningConfigurationLogTag, "Failed to register ROOT physical DNS callback", error)
        }.getOrDefault(false)
        if (!registered) return

        var lastObserved: RootNetworkDnsObservation? = null
        appScope.launch {
            stateStore.state
                .map { state -> Triple(state.proxyRunning, state.runMode, state.enableIpv6) }
                .distinctUntilChanged()
                .collect { (running, runMode, enableIpv6) ->
                    lastObserved = if (running && runMode.isRootRunMode()) {
                        RootNetworkDnsObservation(
                            runMode = runMode,
                            networkId = connectivity.activeNetwork?.toString(),
                            dnsServers = resolvePhysicalNetworkDnsServers(applicationContext, includeIpv6 = enableIpv6),
                        )
                    } else {
                        null
                    }
                }
        }
        appScope.launch {
            networkChanges
                .debounce(RootPhysicalDnsRefreshDebounceMillis.milliseconds)
                .collect {
                    val state = stateStore.state.value
                    if (!state.runMode.isRootRunMode() || !state.proxyRunning) {
                        lastObserved = null
                        return@collect
                    }
                    val current = RootNetworkDnsObservation(
                        runMode = state.runMode,
                        networkId = connectivity.activeNetwork?.toString(),
                        dnsServers = resolvePhysicalNetworkDnsServers(
                            applicationContext,
                            includeIpv6 = state.enableIpv6,
                        ),
                    )
                    val prior = lastObserved
                    lastObserved = current
                    if (prior == null || prior.runMode != current.runMode || prior == current) return@collect
                    if (current.networkId == null && current.dnsServers.isEmpty()) return@collect

                    if (!state.usesRawMihomoConfig() && prior.dnsServers != current.dnsServers) {
                        AndroidAppLogger.info(
                            RunningConfigurationLogTag,
                            "ROOT physical DNS changed ${prior.dnsServers} -> ${current.dnsServers}; reloading config and flushing caches",
                        )
                        applyConfigurationToRunningCore(closeConnections = true)
                    } else {
                        AndroidAppLogger.info(
                            RunningConfigurationLogTag,
                            "ROOT active network changed ${prior.networkId} -> ${current.networkId}; flushing DNS caches",
                        )
                        proxyEngine.flushRootCachesForNetworkSwitch(state)
                    }
                }
        }
    }

    /**
     * Automatically re-applies per-app proxy list (blacklist/whitelist) and VPN `DIRECT`
     * app-routing bypass changes to a running service after a short debounce so users do not
     * have to manually stop and restart DvaMeta after blacklisting apps like WeChat or Douyin.
     */
    @OptIn(FlowPreview::class)
    private fun applyProxyAppPolicyChanges() {
        appScope.launch {
            var previous: AppBypassPolicySnapshot? = null
            stateStore.state
                .map(AppState::toAppBypassPolicySnapshot)
                .distinctUntilChanged()
                .debounce(650.milliseconds)
                .collect { current ->
                    val prior = previous
                    previous = current
                    if (prior == null) return@collect
                    if (prior.runMode != current.runMode) return@collect
                    restartRunningServiceForPolicyChange()
                }
        }
    }

    private suspend fun restartRunningServiceForPolicyChange() {
        while (true) {
            snapshotFlow { homeServiceOperationState.isIdle() }.first { idle -> idle }
            val claimed = withContext(Dispatchers.Main.immediate) {
                homeServiceOperationState.isIdle().also { idle ->
                    if (idle) homeServiceOperationState.operation = HomeServiceOperation.Applying
                }
            }
            if (claimed) break
        }
        try {
            val useCase = ProxyServiceUseCase(proxyEngine)
            val current = stateStore.state.value
            if (useCase.isRunning(current) != true) return
            val snapshot = current.copy(proxyRunning = true)
            when (val result = useCase.restart(snapshot)) {
                is ProxyServiceResult.Success -> {
                    profileApplyFeedback.clear()
                    AndroidAppLogger.info(RunningConfigurationLogTag, "Applied updated app bypass policy")
                    if (result.proxyRunning && mihomoRuntime.state.value.running) {
                        mihomoRuntime.refreshProxies(stateStore.state.value)
                        mihomoProviderUsage.refresh(stateStore.state.value)
                    }
                    stateStore.update { state ->
                        state.copy(
                            proxyRunning = result.proxyRunning,
                            localProxyPort = result.appState?.localProxyPort ?: state.localProxyPort,
                            mihomoControlPort = result.appState?.mihomoControlPort ?: state.mihomoControlPort,
                        )
                    }
                }
                is ProxyServiceResult.Failed -> {
                    val stillRunning = useCase.isRunning(snapshot)
                    stillRunning?.let { running ->
                        stateStore.update { state -> state.copy(proxyRunning = running) }
                    }
                    AndroidAppLogger.error(RunningConfigurationLogTag, "Failed to apply app bypass policy", result.error)
                }
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                homeServiceOperationState.operation = HomeServiceOperation.Idle
            }
        }
    }

    /**
     * An in-place reload through the core's control API in VPN and ROOT modes. It claims the
     * home screen's service operation state, so the power button and this apply exclude each
     * other, and a stopped core is left alone. What was saved stays saved when the apply fails.
     */
    private suspend fun applyConfigurationToRunningCore(closeConnections: Boolean = false) {
        while (true) {
            snapshotFlow { homeServiceOperationState.isIdle() }.first { idle -> idle }
            val claimed = withContext(Dispatchers.Main.immediate) {
                homeServiceOperationState.isIdle().also { idle ->
                    if (idle) homeServiceOperationState.operation = HomeServiceOperation.Applying
                }
            }
            if (claimed) break
        }
        try {
            val useCase = ProxyServiceUseCase(proxyEngine)
            val current = stateStore.state.value
            if (useCase.isRunning(current) != true) {
                profileApplyFeedback.clear()
                return
            }
            // `proxyRunning` may lag behind in a process the UI never opened; the probe is live.
            val snapshot = current.copy(proxyRunning = true)
            when (val result = useCase.applyConfiguration(snapshot, closeConnections = closeConnections)) {
                is ProxyServiceResult.Success -> {
                    profileApplyFeedback.clear()
                    AndroidAppLogger.info(RunningConfigurationLogTag, "Applied updated configuration")
                    // The proxy pages keep a snapshot per configuration; the core changed under it.
                    if (result.proxyRunning && mihomoRuntime.state.value.running) {
                        mihomoRuntime.refreshProxies(stateStore.state.value)
                        mihomoProviderUsage.refresh(stateStore.state.value)
                    }
                    stateStore.update { state ->
                        state.copy(
                            proxyRunning = result.proxyRunning,
                            localProxyPort = result.appState?.localProxyPort ?: state.localProxyPort,
                            mihomoControlPort = result.appState?.mihomoControlPort ?: state.mihomoControlPort,
                        )
                    }
                }
                is ProxyServiceResult.Failed -> {
                    // A failed restart may already have stopped the core, so read back what runs.
                    val stillRunning = useCase.isRunning(snapshot)
                    stillRunning?.let { running ->
                        stateStore.update { state -> state.copy(proxyRunning = running) }
                    }
                    val notifier = AndroidToastTipNotifier(applicationContext)
                    val applyFailure = result.error as? ProfileApplyException
                    if (applyFailure == null) {
                        if (stillRunning == false) profileApplyFeedback.clear()
                        notifier.showError(result.error, getString(R.string.proxy_service_auto_apply_failed))
                    } else {
                        if (stillRunning == false) {
                            profileApplyFeedback.clear()
                        } else {
                            profileApplyFeedback.recordFailure(
                                profileId = snapshot.selectedMihomoProfileId,
                                failure = applyFailure.failure,
                                cause = applyFailure.cause,
                            )
                        }
                        notifier.show(applyFailure.tipMessage())
                    }
                }
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                homeServiceOperationState.operation = HomeServiceOperation.Idle
            }
        }
    }

    private fun clearApplyFeedbackWhenStopped() {
        appScope.launch {
            observeProxyRunningForFeedbackReset(
                states = stateStore.state,
                feedback = profileApplyFeedback,
            )
        }
    }

    /**
     * Brings the app state in line when a tunnel ends in the service process, whether it was
     * stopped, revoked or its process died. The session watch reports the end, so this costs
     * nothing while the tunnel runs; a tunnel that is up when this process starts is watched
     * from here as well.
     */
    private fun synchronizeOnVpnSessionEnd() {
        appScope.launch {
            VpnSession.ended.collect {
                profileApplyFeedback.clear()
                // Only the VPN mode is resynchronized: other modes are probed through ROOT.
                if (stateStore.state.value.runMode != RunModeVpnService) return@collect
                synchronizeProxyStatus(
                    currentState = { stateStore.state.value },
                    readStatus = { snapshot ->
                        runCatching {
                            proxyEngine.status(snapshot.runMode, snapshot)
                        }.getOrNull()
                    },
                    updateAppState = stateStore::update,
                )
            }
        }
        appScope.launch(Dispatchers.IO) { VpnSession.watch(applicationContext) }
    }

    private fun ProfileApplyException.tipMessage(): String {
        val detail = sanitizeProfileApplyFailureDetail(cause)
        return when (failure) {
            ProfileApplyFailure.NotPrepared -> getString(R.string.proxy_service_apply_not_prepared, detail)
            ProfileApplyFailure.Rejected -> getString(R.string.proxy_service_apply_rejected, detail)
            ProfileApplyFailure.Unconfirmed -> getString(R.string.proxy_service_apply_unconfirmed)
            ProfileApplyFailure.RuntimeFileNotSaved -> getString(R.string.proxy_service_apply_file_not_saved)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // The `:service` process only executes: the VPN Service with its core and the traffic
        // statistics service. State, schedulers, WorkManager, runtime monitoring and the core log
        // repositories belong to the app process; `:service` only appends its own app log.
        if (AsteriskVpnService.isServiceProcess(this)) {
            MihomoBridge.initialize(this)
            AndroidLogcatRepository.initializeServiceProcess(this)
            return
        }
        // HTTP fetches here go through the tunnel's local proxy, which the service publishes.
        LocalProxyRuntime.attachExternalSource { VpnSession.runningLocalProxyOptions(applicationContext) }
        synchronizeOnVpnSessionEnd()
        clearApplyFeedbackWhenStopped()
        applySelectedProfileChanges()
        applyProxyAppPolicyChanges()
        observeRootPhysicalNetworkDnsChanges()
        appScope.launch {
            resourceFileUpdateCoordinator.results.collect { result ->
                if (result is ResourceFileUpdateResult.Success) runningConfigurationApplier.request()
            }
        }
        appScope.launch {
            val scheduler = ResourceAutoUpdateScheduler(applicationContext)
            stateStore.state
                .map { state -> resourceAutoUpdateIntervalMillis(state.enableResourceAutoUpdate, state.resourceAutoUpdateInterval) }
                .distinctUntilChanged()
                .collect(scheduler::reconcile)
        }
        MihomoBridge.initialize(this)
        CoreCapabilitiesStore.attach(appScope)
        mihomoRuntime.bindSupervisedRestart { state ->
            val status = proxyEngine.restart(ProxyEngineStartRequest(state))
            check(status.running) { "ROOT restart did not start the core" }
            profileApplyFeedback.clear()
        }
        appScope.launch(Dispatchers.IO) {
            AndroidLogcatRepository.initialize(applicationContext)
            AndroidCoreLogRepository.initialize(applicationContext)
            AndroidAsteriskdLogRepository.initialize(applicationContext)
        }
        appScope.launch {
            stateStore.state
                .map { state ->
                    state.enableAutoConnect && state.runMode == RunModeVpnService
                }
                .distinctUntilChanged()
                .collect { enabled ->
                    BootAutoConnect.setComponentEnabled(applicationContext, enabled)
                }
        }
        appScope.launch(Dispatchers.IO) {
            mihomoProfileContentStore.pruneUnreferenced(
                stateStore.state.value.mihomoProfiles
                    .mapNotNullTo(mutableSetOf()) { profile -> profile.contentPath.takeIf(String::isNotBlank) },
            )
        }
        foregroundTracker = AppActivityForegroundTracker(mihomoRuntimeLifecycle)
        registerActivityLifecycleCallbacks(foregroundTracker)
        appScope.launch {
            foregroundTracker.statusWatchRequired.collectLatest { required ->
                if (required) observeRootProxyStatus(stateStore, proxyEngine, stateStore::update)
            }
        }
        appScope.launch {
            stateStore.state
                .map { state ->
                    state.mihomoProfiles.map { profile ->
                        SubscriptionScheduleKey(
                            id = profile.id,
                            type = profile.type,
                            url = profile.url,
                            interval = profile.updateInterval,
                            enabled = profile.enabled,
                        )
                    }
                }
                .distinctUntilChanged()
                .collect {
                    subscriptionScheduler.reconcile(stateStore.state.value.mihomoProfiles)
                }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(AndroidAppIconFetcher.Factory(this@AsteriskApplication))
                add(AndroidAppIconFetcher.CacheKeyer())
            }
            .build()
    }

    private data class SubscriptionScheduleKey(
        val id: Int,
        val type: MihomoProfileType,
        val url: String,
        val interval: String,
        val enabled: Boolean,
    )
}

internal suspend fun observeProxyRunningForFeedbackReset(
    states: Flow<AppState>,
    feedback: ProfileApplyFeedbackState,
) {
    states
        .map { state -> state.proxyRunning }
        .distinctUntilChanged()
        .collect { running ->
            if (!running) feedback.clear()
        }
}

private fun HomeServiceOperationState.isIdle(): Boolean =
    operation == HomeServiceOperation.Idle && !modeOperationInProgress

internal data class AppBypassPolicySnapshot(
    val runMode: Int,
    val proxyAppListMode: Int,
    val proxyAppListSelectedApps: List<String>,
    val directBypassPackages: List<String>,
    val enableAppListEnhancement: Boolean = false,
    val enableLocalDns: Boolean = true,
    val overrideDns: Boolean = true,
    val dnsEnhancedMode: Int = 0,
)

internal fun AppState.toAppBypassPolicySnapshot(): AppBypassPolicySnapshot = AppBypassPolicySnapshot(
    runMode = runMode,
    proxyAppListMode = proxyAppListMode,
    proxyAppListSelectedApps = proxyAppListSelectedApps,
    directBypassPackages = if (runMode == RunModeVpnService || runMode.isRootRunMode()) {
        enabledDirectAppRoutePackages()
    } else {
        emptyList()
    },
    enableAppListEnhancement = if (runMode.isRootRunMode()) enableAppListEnhancement else false,
    enableLocalDns = enableLocalDns,
    overrideDns = overrideDns,
    dnsEnhancedMode = if (overrideDns) dnsEnhancedMode else -1,
)

private data class RootNetworkDnsObservation(
    val runMode: Int,
    val networkId: String?,
    val dnsServers: List<String>,
)

private const val RootPhysicalDnsRefreshDebounceMillis = 800L
private const val RunningConfigurationLogTag = "RunningConfiguration"
