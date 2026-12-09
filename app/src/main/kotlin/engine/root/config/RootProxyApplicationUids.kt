// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.root.config

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import app.modes.ProxyAppListModeBlacklist
import app.modes.ProxyAppListModeGlobal
import app.modes.ProxyAppListModeWhitelist
import features.proxy.app.model.toProxyAppSelectionKeyOrNull
import system.ANDROID_USER_UID_RANGE
import system.getApplicationInfoCompat
import system.toAndroidAppId
import system.toAndroidUserId

internal fun Int.toRootProxyAppListMode(): Int {
    return when (this) {
        ProxyAppListModeBlacklist,
        ProxyAppListModeWhitelist,
        ProxyAppListModeGlobal -> this

        else -> ProxyAppListModeGlobal
    }
}

internal fun Context.resolveRootProxyApplicationUids(
    packageKeys: List<String>,
    extraKnownUserIds: Collection<Int> = emptyList(),
): List<Int> {
    val defaultUserId = Process.myUid().toAndroidUserId()
    val profileHandles = activeAndroidUserHandles()
    val knownUserIds = buildSet {
        add(defaultUserId)
        profileHandles.forEach { handle -> add(handle.hashCode()) }
        addAll(extraKnownUserIds)
    }.sorted()
    val appIds = mutableMapOf<String, Int?>()
    return computeRootApplicationUids(
        packageKeys = packageKeys,
        barePackageUserIds = knownUserIds,
        resolveAppId = { packageName ->
            appIds.getOrPut(packageName) {
                resolvePackageAppIdAcrossUsers(packageName, profileHandles)
            }
        },
    )
}

internal fun Context.resolveRootDirectRouteApplicationUids(
    packageNames: List<String>,
    selectedAppKeys: List<String> = emptyList(),
): List<Int> {
    if (packageNames.isEmpty()) return emptyList()
    val selectedUserIds = selectedAppKeys.mapNotNull { key ->
        key.toProxyAppSelectionKeyOrNull()?.userId
    }
    return resolveRootProxyApplicationUids(
        packageKeys = packageNames,
        extraKnownUserIds = selectedUserIds,
    )
}

/**
 * Pure UID compiler for ROOT app policies:
 * - Explicit `<userId>:<packageName>` keys map strictly to `userId * 100000 + appId`.
 * - Bare `<packageName>` keys (e.g. from per-app routing `DIRECT` entries) expand across all
 *   active user profiles in [barePackageUserIds] (User 0 + Dual-App / Work Profile) so cloned
 *   instances never leak back into the tunnel.
 */
internal fun computeRootApplicationUids(
    packageKeys: List<String>,
    barePackageUserIds: List<Int>,
    resolveAppId: (String) -> Int?,
): List<Int> {
    val fallbackUsers = barePackageUserIds.filter { userId -> userId >= 0 }.distinct().ifEmpty { listOf(0) }
    val appIds = mutableMapOf<String, Int?>()
    return buildList {
        packageKeys.forEach { key ->
            val packageKey = key.toProxyAppSelectionKeyOrNull() ?: return@forEach
            val appId = appIds.getOrPut(packageKey.packageName) {
                resolveAppId(packageKey.packageName)
            } ?: return@forEach
            if (packageKey.userId != null) {
                if (packageKey.userId >= 0) {
                    add(packageKey.userId * ANDROID_USER_UID_RANGE + appId)
                }
            } else {
                fallbackUsers.forEach { userId ->
                    add(userId * ANDROID_USER_UID_RANGE + appId)
                }
            }
        }
    }.distinct().sorted()
}

private fun Context.activeAndroidUserHandles(): List<UserHandle> {
    val userManager = getSystemService(Context.USER_SERVICE) as? UserManager
        ?: return listOf(Process.myUserHandle())
    return runCatching { userManager.userProfiles }
        .getOrDefault(listOf(Process.myUserHandle()))
        .ifEmpty { listOf(Process.myUserHandle()) }
}

private fun Context.resolvePackageAppIdAcrossUsers(
    packageName: String,
    userHandles: List<UserHandle>,
): Int? {
    runCatching {
        packageManager.getApplicationInfoCompat(packageName).uid.toAndroidAppId()
    }.getOrNull()?.let { return it }

    // Fallback for packages installed only in secondary users (Dual-App / Work Profile).
    @Suppress("DEPRECATION")
    runCatching {
        packageManager.getApplicationInfoCompat(
            packageName,
            PackageManager.MATCH_UNINSTALLED_PACKAGES,
        ).uid.toAndroidAppId()
    }.getOrNull()?.let { return it }

    val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        ?: return null
    for (handle in userHandles) {
        runCatching {
            launcherApps.getApplicationInfo(packageName, 0, handle)?.uid?.toAndroidAppId()
        }.getOrNull()?.let { return it }
    }
    return null
}
