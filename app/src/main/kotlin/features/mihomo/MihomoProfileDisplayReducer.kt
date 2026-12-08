// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.mihomo

import app.DefaultMihomoOverrideScriptId
import app.MihomoProfileState
import app.MihomoProfileType
import app.effectiveEntryCount
import app.runtimeProjection
import engine.mihomo.AppRouteRuntimeWarning
import engine.mihomo.CoreCapabilities
import engine.mihomo.compileAppRoutes
import engine.mihomo.evaluateAppRouteAvailability

internal enum class MihomoProfileDisplayKind {
    RemoteSubscription,
    LocalFile,
}

internal data class MihomoProfileDisplayState(
    val kind: MihomoProfileDisplayKind,
    val showSync: Boolean,
    val hasOverrideScript: Boolean,
    /** Effective App Routing rules; zero in raw configuration mode. */
    val appRouteEntryCount: Int,
    /** Manual rule override entries that change the compiled rules; zero in raw configuration mode. */
    val ruleOverrideEntryCount: Int,
    val rawConfiguration: Boolean,
    val syncFailed: Boolean,
)

internal fun reduceMihomoProfileDisplay(profile: MihomoProfileState): MihomoProfileDisplayState {
    val isRemote = profile.type == MihomoProfileType.Url
    val appRouteCount = if (profile.disableOverrides) {
        0
    } else {
        compileAppRoutes(profile.ruleOverride.appRoutes).rules.size
    }
    val manualRuleOverrideCount = if (profile.disableOverrides) {
        0
    } else {
        profile.ruleOverride.copy(appRoutes = emptyList()).runtimeProjection().effectiveEntryCount
    }
    return MihomoProfileDisplayState(
        kind = if (isRemote) {
            MihomoProfileDisplayKind.RemoteSubscription
        } else {
            MihomoProfileDisplayKind.LocalFile
        },
        showSync = isRemote && profile.url.isNotBlank(),
        hasOverrideScript = profile.overrideScriptId != DefaultMihomoOverrideScriptId,
        appRouteEntryCount = appRouteCount,
        ruleOverrideEntryCount = manualRuleOverrideCount,
        rawConfiguration = profile.disableOverrides,
        syncFailed = profile.syncFailed,
    )
}

internal fun MihomoProfileState.withProviderSyncResult(failedCount: Int): MihomoProfileState {
    return if (failedCount == 0) copy(syncFailed = false) else this
}

internal enum class HomeAppRoutingStatus {
    NoProfile,
    RawConfigMode,
    Active,
    Empty,
}

internal enum class HomeAppRoutingBadge {
    None,
    ActiveCount,
    RawConfig,
    Unavailable,
    FindProcessModeOff,
    NonRuleMode,
}

internal data class HomeAppRoutingEntryState(
    val profileId: Int?,
    val profileName: String,
    val status: HomeAppRoutingStatus,
    val activeRuleCount: Int,
    val badge: HomeAppRoutingBadge,
)

internal fun reduceHomeAppRoutingEntryState(
    selectedProfile: MihomoProfileState?,
    runMode: Int,
    coreCapabilities: CoreCapabilities,
    findProcessMode: Int,
    routingMode: Int,
    profileFindProcessModeOff: Boolean = false,
): HomeAppRoutingEntryState {
    if (selectedProfile == null) {
        return HomeAppRoutingEntryState(
            profileId = null,
            profileName = "",
            status = HomeAppRoutingStatus.NoProfile,
            activeRuleCount = 0,
            badge = HomeAppRoutingBadge.None,
        )
    }
    if (selectedProfile.disableOverrides) {
        return HomeAppRoutingEntryState(
            profileId = selectedProfile.id,
            profileName = selectedProfile.name,
            status = HomeAppRoutingStatus.RawConfigMode,
            activeRuleCount = 0,
            badge = HomeAppRoutingBadge.RawConfig,
        )
    }
    val activeRuleCount = compileAppRoutes(selectedProfile.ruleOverride.appRoutes).rules.size
    val availability = evaluateAppRouteAvailability(
        rawMode = false,
        runMode = runMode,
        coreCapabilities = coreCapabilities,
        findProcessMode = findProcessMode,
        routingMode = routingMode,
        profileFindProcessModeOff = profileFindProcessModeOff,
    )
    val badge = when {
        !availability.enabled -> HomeAppRoutingBadge.Unavailable
        AppRouteRuntimeWarning.FindProcessModeOff in availability.warnings -> HomeAppRoutingBadge.FindProcessModeOff
        activeRuleCount > 0 && AppRouteRuntimeWarning.NonRuleRoutingMode in availability.warnings ->
            HomeAppRoutingBadge.NonRuleMode
        activeRuleCount > 0 -> HomeAppRoutingBadge.ActiveCount
        else -> HomeAppRoutingBadge.None
    }
    return HomeAppRoutingEntryState(
        profileId = selectedProfile.id,
        profileName = selectedProfile.name,
        status = if (activeRuleCount > 0) HomeAppRoutingStatus.Active else HomeAppRoutingStatus.Empty,
        activeRuleCount = activeRuleCount,
        badge = badge,
    )
}

/**
 * Decides when the Proxies top bar should collapse the labeled App Routing pill into a compact
 * icon button so the top bar title never truncates on compact screens or large font scales.
 */
internal fun shouldUseCompactProxyAppRoutingAction(
    containerWidthDp: Float,
    fontScale: Float,
    hasProviders: Boolean,
    labelLength: Int,
): Boolean {
    if (fontScale > 1.15f) return true
    val shortLabel = labelLength <= 9
    val minWidthDp = when {
        hasProviders && shortLabel -> 350f
        hasProviders -> 392f
        shortLabel -> 320f
        else -> 345f
    }
    return containerWidthDp > 0f && containerWidthDp < minWidthDp
}
