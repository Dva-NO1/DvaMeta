// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import engine.root.config.RootDefaultBypassPrivateCidrs
import java.math.BigInteger
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

private const val DefaultFakeIpIpv4Range = "198.18.0.0/15"

private data class IpRange(
    val start: BigInteger,
    val end: BigInteger,
)

/**
 * Computes the effective private/LAN bypass CIDRs for ROOT TUN mode, subtracting:
 * - the active TUN IPv4/IPv6 subnets (so DNAT'd DNS to e.g. 172.19.0.2:53 stays routed to TUN),
 * - the Fake-IP pool (198.18.0.0/15 and any configured fake-ip-range),
 * - any user-configured [proxyPrivateCidrs] that must explicitly go through the proxy,
 * - any [extraExcludeCidrs] (e.g. physical router DNS servers for `route-exclude-address` so `:53`
 *   still enters TUN and gets hijacked without DNS leaks).
 */
internal fun resolveTunPrivateBypassCidrs(
    enableIpv6: Boolean,
    tunIpv4Cidr: String,
    tunIpv6Cidr: String?,
    fakeIpRange: String?,
    proxyPrivateCidrs: List<String>,
    extraExcludeCidrs: List<String> = emptyList(),
): List<String> {
    val baseV4 = mutableListOf<IpRange>()
    val baseV6 = mutableListOf<IpRange>()
    RootDefaultBypassPrivateCidrs.forEach { cidr ->
        if (":" in cidr) {
            if (enableIpv6) parseCidrRange(cidr, ipv6 = true)?.let(baseV6::add)
        } else {
            parseCidrRange(cidr, ipv6 = false)?.let(baseV4::add)
        }
    }

    val excludeV4 = mutableListOf<IpRange>()
    val excludeV6 = mutableListOf<IpRange>()
    parseCidrRange(tunIpv4Cidr, ipv6 = false)?.let(excludeV4::add)
    if (enableIpv6 && !tunIpv6Cidr.isNullOrBlank()) {
        parseCidrRange(tunIpv6Cidr, ipv6 = true)?.let(excludeV6::add)
    }
    parseCidrRange(DefaultFakeIpIpv4Range, ipv6 = false)?.let(excludeV4::add)
    if (!fakeIpRange.isNullOrBlank()) {
        parseCidrRange(fakeIpRange, ipv6 = ":" in fakeIpRange)?.let { range ->
            if (":" in fakeIpRange) {
                if (enableIpv6) excludeV6 += range
            } else {
                excludeV4 += range
            }
        }
    }
    (proxyPrivateCidrs + extraExcludeCidrs).forEach { raw ->
        val cidr = raw.trim()
        if (cidr.isEmpty()) return@forEach
        if (":" in cidr) {
            if (enableIpv6) parseCidrRange(cidr, ipv6 = true)?.let(excludeV6::add)
        } else {
            parseCidrRange(cidr, ipv6 = false)?.let(excludeV4::add)
        }
    }

    val remainingV4 = subtractRanges(mergeRanges(baseV4), mergeRanges(excludeV4))
        .flatMap { range -> rangeToCidrs(range, bitWidth = 32) }
    val remainingV6 = if (enableIpv6) {
        subtractRanges(mergeRanges(baseV6), mergeRanges(excludeV6))
            .flatMap { range -> rangeToCidrs(range, bitWidth = 128) }
    } else {
        emptyList()
    }
    return remainingV4 + remainingV6
}

internal fun managedTunPrivateBypassRules(cidrs: List<String>): List<String> =
    cidrs.map { cidr ->
        if (":" in cidr) "IP-CIDR6,$cidr,DIRECT,no-resolve"
        else "IP-CIDR,$cidr,DIRECT,no-resolve"
    }

internal fun prependedTunPrivateBypassRules(
    existingRules: Any?,
    cidrs: List<String>,
): List<Any?> {
    val privateRules = managedTunPrivateBypassRules(cidrs)
    if (privateRules.isEmpty()) {
        return (existingRules as? List<*>).orEmpty()
    }
    val original = (existingRules as? List<*>).orEmpty().ifEmpty { listOf("MATCH,DIRECT") }
    val existingSet = original.mapNotNull { entry -> (entry as? String)?.trim() }.toSet()
    val toPrepend = privateRules.filterNot { rule -> rule in existingSet }
    return if (toPrepend.isEmpty()) original else toPrepend + original
}

private fun parseCidrRange(raw: String, ipv6: Boolean): IpRange? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val slash = trimmed.indexOf('/')
    val hostText = if (slash >= 0) trimmed.substring(0, slash).trim() else trimmed
    val bitWidth = if (ipv6) 128 else 32
    val prefixLength = if (slash >= 0) {
        trimmed.substring(slash + 1).trim().toIntOrNull() ?: return null
    } else {
        bitWidth
    }
    if (prefixLength !in 0..bitWidth) return null
    if (ipv6 != (":" in hostText)) return null
    val parsed = runCatching { InetAddress.getByName(hostText) }.getOrNull() ?: return null
    val bytes = when {
        ipv6 && parsed is Inet6Address -> parsed.address
        !ipv6 && parsed is Inet4Address -> parsed.address
        else -> return null
    }
    val value = BigInteger(1, bytes)
    val hostBits = bitWidth - prefixLength
    val hostMask = if (hostBits == 0) BigInteger.ZERO else BigInteger.ONE.shiftLeft(hostBits).subtract(BigInteger.ONE)
    val maxAddr = BigInteger.ONE.shiftLeft(bitWidth).subtract(BigInteger.ONE)
    val networkMask = maxAddr.xor(hostMask)
    val start = value.and(networkMask)
    val end = start.or(hostMask)
    return IpRange(start, end)
}

private fun mergeRanges(ranges: List<IpRange>): List<IpRange> {
    if (ranges.size <= 1) return ranges
    val sorted = ranges.sortedWith(compareBy<IpRange> { it.start }.thenBy { it.end })
    val merged = ArrayList<IpRange>(sorted.size)
    var current = sorted[0]
    for (index in 1 until sorted.size) {
        val next = sorted[index]
        if (next.start <= current.end.add(BigInteger.ONE)) {
            if (next.end > current.end) {
                current = IpRange(current.start, next.end)
            }
        } else {
            merged += current
            current = next
        }
    }
    merged += current
    return merged
}

private fun subtractRanges(
    base: List<IpRange>,
    exclusions: List<IpRange>,
): List<IpRange> {
    if (base.isEmpty() || exclusions.isEmpty()) return base
    val result = ArrayList<IpRange>(base.size)
    var excIndex = 0
    for (segment in base) {
        var curStart = segment.start
        val segEnd = segment.end
        while (excIndex < exclusions.size && exclusions[excIndex].end < curStart) {
            excIndex++
        }
        var scan = excIndex
        while (scan < exclusions.size && exclusions[scan].start <= segEnd) {
            val exc = exclusions[scan]
            if (exc.start > curStart) {
                result += IpRange(curStart, exc.start.subtract(BigInteger.ONE))
            }
            val nextStart = exc.end.add(BigInteger.ONE)
            if (nextStart > curStart) {
                curStart = nextStart
            }
            if (curStart > segEnd) break
            scan++
        }
        if (curStart <= segEnd) {
            result += IpRange(curStart, segEnd)
        }
    }
    return result
}

private fun rangeToCidrs(range: IpRange, bitWidth: Int): List<String> {
    val cidrs = mutableListOf<String>()
    var cur = range.start
    val end = range.end
    while (cur <= end) {
        val remaining = end.subtract(cur).add(BigInteger.ONE)
        var maxStepBits = if (cur.signum() == 0) bitWidth else cur.lowestSetBit
        if (maxStepBits > bitWidth) maxStepBits = bitWidth
        while (maxStepBits > 0 && BigInteger.ONE.shiftLeft(maxStepBits) > remaining) {
            maxStepBits--
        }
        val prefixLength = bitWidth - maxStepBits
        cidrs += "${formatIp(cur, bitWidth)}/$prefixLength"
        cur = cur.add(BigInteger.ONE.shiftLeft(maxStepBits))
    }
    return cidrs
}

private fun formatIp(value: BigInteger, bitWidth: Int): String {
    val byteCount = bitWidth / 8
    val raw = value.toByteArray()
    val fixed = ByteArray(byteCount)
    val copyLen = minOf(raw.size, byteCount)
    val srcOffset = raw.size - copyLen
    val dstOffset = byteCount - copyLen
    System.arraycopy(raw, srcOffset, fixed, dstOffset, copyLen)
    return if (bitWidth == 32) {
        InetAddress.getByAddress(fixed).hostAddress ?: error("Failed to format IPv4 address")
    } else {
        formatCanonicalIpv6(fixed)
    }
}

private fun formatCanonicalIpv6(bytes: ByteArray): String {
    val groups = IntArray(8) { index ->
        ((bytes[index * 2].toInt() and 0xff) shl 8) or (bytes[index * 2 + 1].toInt() and 0xff)
    }
    var bestStart = -1
    var bestLen = 0
    var curStart = -1
    var curLen = 0
    for (index in groups.indices) {
        if (groups[index] == 0) {
            if (curStart < 0) {
                curStart = index
                curLen = 1
            } else {
                curLen++
            }
            if (curLen > bestLen) {
                bestStart = curStart
                bestLen = curLen
            }
        } else {
            curStart = -1
            curLen = 0
        }
    }
    if (bestLen < 2) {
        return groups.joinToString(":") { group -> group.toString(16) }
    }
    val sb = StringBuilder(39)
    var index = 0
    while (index < groups.size) {
        if (index == bestStart) {
            sb.append("::")
            index += bestLen
            continue
        }
        if (index > 0 && index != bestStart + bestLen) {
            sb.append(':')
        }
        sb.append(groups[index].toString(16))
        index++
    }
    return sb.toString()
}
