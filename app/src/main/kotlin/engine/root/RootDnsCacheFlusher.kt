// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.root

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.modes.isRootRunMode
import features.logs.AndroidAppLogger
import kotlinx.coroutines.CancellationException
import system.RootShellGateway
import system.ShellExecOptions

/**
 * Best-effort ROOT-only Android `netd` per-network DNS cache flusher.
 *
 * Strictly forbidden in VPN Service mode (guarded by [isRootRunMode]). Clears stale per-netId
 * DNS records (such as outdated overseas CDN answers or prior Fake-IPs) that otherwise survive
 * ROOT `asteriskd` / `mihomo` restarts because physical interfaces like `wlan0` never drop.
 */
internal object RootDnsCacheFlusher {
    suspend fun flush(
        context: Context,
        shell: RootShellGateway,
        runMode: Int,
        reason: String,
    ) {
        if (!runMode.isRootRunMode()) return
        try {
            val netIds = LinkedHashSet<Int>()
            netIds += resolvePhysicalNetworkIds(context)
            if (netIds.isEmpty()) {
                val probe = shell.exec(
                    NetIdDiscoveryShellCommand,
                    ShellExecOptions(logFailure = false),
                )
                if (probe.stdout.isNotBlank()) {
                    netIds += parseDiscoveredPhysicalNetIds(probe.stdout)
                }
            }
            val command = buildNetdDnsFlushCommand(netIds) ?: return
            shell.exec(command, ShellExecOptions(logFailure = false))
            AndroidAppLogger.info(LogTag, "Flushed netd DNS cache for netIds=${netIds.sorted()} ($reason)")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            AndroidAppLogger.warn(LogTag, "Best-effort netd DNS cache flush skipped ($reason)", error)
        }
    }

    private fun resolvePhysicalNetworkIds(context: Context): List<Int> = runCatching {
        val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            ?: return@runCatching emptyList()
        val candidates = buildList {
            connectivity.activeNetwork?.let(::add)
            @Suppress("DEPRECATION")
            connectivity.allNetworks.forEach { network ->
                if (network !in this) add(network)
            }
        }
        buildList {
            for (network in candidates) {
                val caps = connectivity.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                val netId = network.toString().trim().toIntOrNull() ?: continue
                if (netId >= MinPhysicalNetId && netId !in this) {
                    add(netId)
                }
            }
        }
    }.getOrDefault(emptyList())

    private const val LogTag = "RootDnsCacheFlusher"
    private const val NetIdDiscoveryShellCommand =
        "(ip rule show 2>/dev/null || true; echo '---CONNECTIVITY---'; dumpsys connectivity 2>/dev/null || true)"
}

internal const val MinPhysicalNetId = 100

/**
 * Parses physical (non-VPN) Android `netId`s from combined `ip rule` + `dumpsys connectivity`
 * output. Pure function for deterministic unit testing.
 */
internal fun parseDiscoveredPhysicalNetIds(combinedOutput: String): List<Int> {
    val parts = combinedOutput.split("---CONNECTIVITY---", limit = 2)
    val ipRulePart = parts.firstOrNull().orEmpty()
    val connectivityPart = parts.getOrNull(1).orEmpty()
    return (parseConnectivityNetIds(connectivityPart) + parseIpRuleNetIds(ipRulePart))
        .filter { netId -> netId >= MinPhysicalNetId }
        .distinct()
        .sorted()
}

/**
 * Parses non-VPN `netId`s from `dumpsys connectivity` output (supports Android 9-15 formats such
 * as `NetworkAgentInfo{network{105} ...}` and `NetworkAgentInfo [WIFI () - 105]`).
 */
internal fun parseConnectivityNetIds(dumpsysOutput: String): List<Int> {
    if (dumpsysOutput.isBlank()) return emptyList()
    val netIds = linkedSetOf<Int>()
    dumpsysOutput.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        if (!line.contains("NetworkAgentInfo")) return@forEach
        if (VpnLineRegex.containsMatchIn(line)) return@forEach
        NetworkBraceRegex.findAll(line).forEach { match ->
            match.groupValues.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it >= MinPhysicalNetId }
                ?.let(netIds::add)
        }
        NetworkBracketRegex.findAll(line).forEach { match ->
            match.groupValues.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it >= MinPhysicalNetId }
                ?.let(netIds::add)
        }
    }
    return netIds.sorted()
}

/**
 * Parses Android `netd` per-network `netId`s from `ip rule show` output (e.g.
 * `13000: from all fwmark 0x10069/0x1ffff iif lo lookup wlan0` -> `0x69 = 105`), skipping
 * VPN/TUN/local/dummy interfaces.
 */
internal fun parseIpRuleNetIds(ipRuleOutput: String): List<Int> {
    if (ipRuleOutput.isBlank()) return emptyList()
    val netIds = linkedSetOf<Int>()
    ipRuleOutput.lineSequence().forEach { rawLine ->
        val line = rawLine.trim()
        val match = IpRuleFwmarkTableRegex.find(line) ?: return@forEach
        val fwmarkHex = match.groupValues.getOrNull(1) ?: return@forEach
        val tableName = match.groupValues.getOrNull(2).orEmpty().lowercase()
        if (tableName.isExcludedNetdTable()) return@forEach
        val fwmark = fwmarkHex.toLongOrNull(16) ?: return@forEach
        val netId = (fwmark and 0xFFFFL).toInt()
        if (netId >= MinPhysicalNetId) {
            netIds += netId
        }
    }
    return netIds.sorted()
}

/**
 * Builds an injection-safe, best-effort shell command flushing `netd`'s DNS cache for each
 * validated physical `netId` (`ndc resolver clearnetdns` on API 29+, `ndc resolver flushnet`
 * fallback on older Android). Returns `null` when no valid `netId`s are supplied.
 */
internal fun buildNetdDnsFlushCommand(netIds: Collection<Int>): String? {
    val sanitized = netIds.filter { it >= MinPhysicalNetId }.distinct().sorted()
    if (sanitized.isEmpty()) return null
    val idList = sanitized.joinToString(" ")
    return "for net_id in $idList; do " +
        "ndc resolver clearnetdns \"\$net_id\" >/dev/null 2>&1 || " +
        "ndc resolver flushnet \"\$net_id\" >/dev/null 2>&1 || :; " +
        "done"
}

private fun String.isExcludedNetdTable(): Boolean {
    return this == "local_network" ||
        this == "dummy0" ||
        this == "lo" ||
        this == "main" ||
        this == "default" ||
        this == "local" ||
        startsWith("tun") ||
        startsWith("asterisk") ||
        startsWith("wg") ||
        this.toIntOrNull() != null
}

private val VpnLineRegex = Regex("""\b(TRANSPORT_VPN|type:\s*VPN|VPN\s*\()""", RegexOption.IGNORE_CASE)
private val NetworkBraceRegex = Regex("""network\{(\d+)\}""")
private val NetworkBracketRegex = Regex("""-\s*(\d+)\s*]""")
private val IpRuleFwmarkTableRegex = Regex(
    """fwmark\s+0x([0-9a-fA-F]+)/0x(?:1?ffff)\b.*\blookup\s+([A-Za-z0-9_.-]+)""",
    RegexOption.IGNORE_CASE,
)
