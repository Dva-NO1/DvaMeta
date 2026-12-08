// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.vpn

import app.AppState
import app.modes.MihomoModeRule
import app.modes.ProxyAppListModeBlacklist
import app.modes.ProxyAppListModeGlobal
import app.modes.ProxyAppListModeWhitelist
import engine.mihomo.selectedMihomoProfileOrNull
import features.proxy.app.model.toProxyAppSelectionKeyOrNull

internal data class VpnApplicationPolicy(
    val mode: Int = ProxyAppListModeGlobal,
    val packageNames: List<String> = emptyList(),
)

/**
 * Returns normalized package names for enabled per-app routing entries explicitly targeting
 * `DIRECT` on the active profile while managed rule mode is active. In VPN Service mode these
 * apps are bypassed at the Android VpnService layer (`addDisallowedApplication`) so their media,
 * QUIC/UDP, and DNS traffic stay 100% on the physical ISP network without TUN or Sniffer overhead.
 */
internal fun AppState.enabledDirectAppRoutePackages(): List<String> {
    if (mihomoMode != MihomoModeRule) return emptyList()
    val profile = selectedMihomoProfileOrNull() ?: return emptyList()
    if (profile.disableOverrides) return emptyList()
    return profile.ruleOverride.appRoutes
        .asSequence()
        .filter { entry ->
            entry.enabled &&
                entry.targetPolicy.trim().equals("DIRECT", ignoreCase = true) &&
                entry.packageName.isNotBlank()
        }
        .map { entry -> entry.packageName.trim() }
        .distinct()
        .toList()
}

internal fun AppState.toVpnApplicationPolicy(currentUserId: Int): VpnApplicationPolicy {
    val mode = when (proxyAppListMode) {
        ProxyAppListModeBlacklist,
        ProxyAppListModeWhitelist,
        ProxyAppListModeGlobal -> proxyAppListMode

        else -> ProxyAppListModeGlobal
    }
    val directRoutePackages = enabledDirectAppRoutePackages()
    return when (mode) {
        ProxyAppListModeGlobal -> {
            if (directRoutePackages.isEmpty()) {
                VpnApplicationPolicy(mode = ProxyAppListModeGlobal)
            } else {
                VpnApplicationPolicy(
                    mode = ProxyAppListModeBlacklist,
                    packageNames = directRoutePackages,
                )
            }
        }

        ProxyAppListModeBlacklist -> {
            val selected = proxyAppListSelectedApps.toVpnServicePackageNames(currentUserId)
            VpnApplicationPolicy(
                mode = ProxyAppListModeBlacklist,
                packageNames = (selected + directRoutePackages).distinct(),
            )
        }

        ProxyAppListModeWhitelist -> {
            val selected = proxyAppListSelectedApps.toVpnServicePackageNames(currentUserId)
            if (directRoutePackages.isEmpty()) {
                VpnApplicationPolicy(mode = ProxyAppListModeWhitelist, packageNames = selected)
            } else {
                val directSet = directRoutePackages.mapTo(mutableSetOf()) { it.lowercase() }
                val filtered = selected.filterNot { it.lowercase() in directSet }
                VpnApplicationPolicy(
                    mode = ProxyAppListModeWhitelist,
                    packageNames = filtered.ifEmpty { selected },
                )
            }
        }

        else -> VpnApplicationPolicy(mode = ProxyAppListModeGlobal)
    }
}

private fun List<String>.toVpnServicePackageNames(currentUserId: Int): List<String> {
    return mapNotNull { key ->
        key.toProxyAppSelectionKeyOrNull()
            ?.takeIf { parsed -> parsed.userIdOr(currentUserId) == currentUserId }
            ?.packageName
    }.distinct()
}
