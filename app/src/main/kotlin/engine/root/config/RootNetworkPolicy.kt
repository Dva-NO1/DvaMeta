// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.root.config

import android.content.Context
import android.os.Process
import app.AppState
import app.modes.ProxyAppListModeBlacklist
import app.modes.ProxyAppListModeGlobal
import app.modes.ProxyAppListModeWhitelist
import app.requiresGlobalProxyAppMode
import app.withCompatibleProxyAppListMode
import engine.vpn.enabledDirectAppRoutePackages
import utils.toTrimmedNonEmptyDistinctList

internal val RootDefaultBypassPrivateCidrs = listOf(
    "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12",
    "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16",
    "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
    "255.255.255.255/32", "::/128", "::1/128", "::ffff:0:0/96", "100::/64",
    "64:ff9b::/96", "2001::/32", "2001:10::/28", "2001:20::/28", "2001:db8::/32",
    "2002::/16", "fc00::/7", "fe80::/10", "ff00::/8",
)

internal data class EffectiveRootAppPolicy(
    val mode: Int = ProxyAppListModeGlobal,
    val selectedAppKeys: List<String> = emptyList(),
    val directRoutePackages: List<String> = emptyList(),
) {
    val hasUidBypass: Boolean
        get() = mode == ProxyAppListModeBlacklist || mode == ProxyAppListModeWhitelist
}

/**
 * Computes the effective ROOT app policy, promoting enabled per-app routing `DIRECT` packages
 * into kernel-level Blacklist UIDs (never `bypassUids`, preserving AsteriskEnhance and asteriskd
 * semantics) whenever managed rule mode is active and Whitelist / forced-Global Fake-IP guard
 * do not forbid promotion.
 */
internal fun AppState.resolveEffectiveRootAppBypassPolicy(): EffectiveRootAppPolicy {
    val baseMode = withCompatibleProxyAppListMode().proxyAppListMode.toRootProxyAppListMode()
    val selectedAppKeys = proxyAppListSelectedApps.toTrimmedNonEmptyDistinctList()
    val directRoutePackages = enabledDirectAppRoutePackages()
    val canPromoteDirect = directRoutePackages.isNotEmpty() &&
        baseMode != ProxyAppListModeWhitelist &&
        !requiresGlobalProxyAppMode

    return when (baseMode) {
        ProxyAppListModeGlobal -> {
            if (canPromoteDirect) {
                EffectiveRootAppPolicy(
                    mode = ProxyAppListModeBlacklist,
                    selectedAppKeys = emptyList(),
                    directRoutePackages = directRoutePackages,
                )
            } else {
                EffectiveRootAppPolicy(mode = ProxyAppListModeGlobal)
            }
        }

        ProxyAppListModeBlacklist -> {
            EffectiveRootAppPolicy(
                mode = ProxyAppListModeBlacklist,
                selectedAppKeys = selectedAppKeys,
                directRoutePackages = if (canPromoteDirect) directRoutePackages else emptyList(),
            )
        }

        ProxyAppListModeWhitelist -> {
            EffectiveRootAppPolicy(
                mode = ProxyAppListModeWhitelist,
                selectedAppKeys = selectedAppKeys,
                directRoutePackages = emptyList(),
            )
        }

        else -> EffectiveRootAppPolicy(mode = ProxyAppListModeGlobal)
    }
}

internal fun Context.resolveEffectiveRootApplicationUids(
    policy: EffectiveRootAppPolicy,
): List<Int> {
    if (policy.mode == ProxyAppListModeGlobal) return emptyList()
    val selectedUids = resolveRootProxyApplicationUids(policy.selectedAppKeys)
    val directUids = resolveRootDirectRouteApplicationUids(
        packageNames = policy.directRoutePackages,
        selectedAppKeys = policy.selectedAppKeys,
    )
    return (selectedUids + directUids).distinct().sorted()
}

internal data class RootIptablesConfig(
    val enableEbpfRules: Boolean = false,
    val enableEbpfDirectCidrBypass: Boolean = false,
    val externalInterfacePrefixes: List<String> = emptyList(),
    val ignoredInterfaces: List<String> = emptyList(),
    val proxyPrivateIpv4Cidrs: List<String> = emptyList(),
    val proxyPrivateIpv6Cidrs: List<String> = emptyList(),
    val bypassPrivateIpv4Cidrs: List<String> = emptyList(),
    val bypassPrivateIpv6Cidrs: List<String> = emptyList(),
    val forcedBypassUids: List<Int> = emptyList(),
    val proxyAppListMode: Int = ProxyAppListModeGlobal,
    val proxyApplicationUids: List<Int> = emptyList(),
)

internal fun RootIptablesConfig.withAppSettings(
    context: Context,
    appState: AppState,
): RootIptablesConfig {
    val proxyPrivateCidrs = appState.privateAddressCidrs.toTrimmedNonEmptyDistinctList()
    val bypassPrivateCidrs = RootDefaultBypassPrivateCidrs.toTrimmedNonEmptyDistinctList()
    val appPolicy = appState.resolveEffectiveRootAppBypassPolicy()

    return copy(
        externalInterfacePrefixes = appState.externalInterfaces.toTrimmedNonEmptyDistinctList(),
        ignoredInterfaces = appState.ignoredInterfaces.toTrimmedNonEmptyDistinctList(),
        proxyPrivateIpv4Cidrs = proxyPrivateCidrs.ipv4Cidrs(),
        proxyPrivateIpv6Cidrs = proxyPrivateCidrs.ipv6Cidrs(),
        bypassPrivateIpv4Cidrs = bypassPrivateCidrs.ipv4Cidrs(),
        bypassPrivateIpv6Cidrs = bypassPrivateCidrs.ipv6Cidrs(),
        forcedBypassUids = listOf(Process.myUid()),
        enableEbpfRules = appState.enableRootEbpfRules,
        enableEbpfDirectCidrBypass = appState.enableRootEbpfDirectCidrBypass,
        proxyAppListMode = appPolicy.mode,
        proxyApplicationUids = context.resolveEffectiveRootApplicationUids(appPolicy),
    )
}

private fun List<String>.ipv4Cidrs(): List<String> {
    return filterNot { cidr -> ":" in cidr }
}

private fun List<String>.ipv6Cidrs(): List<String> {
    return filter { cidr -> ":" in cidr }
}
