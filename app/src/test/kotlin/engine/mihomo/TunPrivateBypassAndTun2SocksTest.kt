// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import app.AppRouteEntry
import app.AppState
import app.MihomoProfileState
import app.MihomoRuleOverrideState
import app.modes.MihomoModeRule
import app.modes.ProxyAppListModeBlacklist
import app.modes.RunModeTun
import engine.vpn.VpnDefaults
import java.math.BigInteger
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunPrivateBypassAndTun2SocksTest {
    private val baseSource = requireNotNull(
        """
        proxies:
          - name: us-node
            type: socks5
            server: us.example.com
            port: 1080
          - name: jp-node
            type: socks5
            server: jp.example.com
            port: 1080
        proxy-groups:
          - name: Proxy
            type: select
            proxies:
              - us-node
              - jp-node
        rule-providers:
          user-bypass:
            type: inline
            behavior: ipcidr
            payload:
              - 198.19.0.0/16
        rules:
          - MATCH,Proxy
        """.trimIndent().loadMihomoProfileObject(),
    )

    @Test
    fun resolveTunPrivateBypassCidrs_coversLan_excludesTunSubnetsFakeIpAndUserProxyPrivateCidrs() {
        val cidrsV4Only = resolveTunPrivateBypassCidrs(
            enableIpv6 = false,
            tunIpv4Cidr = VpnDefaults.IPV4_CIDR, // 172.19.0.1/30 -> 172.19.0.0/30
            tunIpv6Cidr = null,
            fakeIpRange = "198.18.0.1/16",
            proxyPrivateCidrs = listOf("10.88.0.0/16"),
        )

        assertTrue(cidrsV4Only.none { ":" in it })
        // LAN hosts MUST be covered: LAN server 10.0.0.198, Router SMB 10.0.0.1, 192.168.1.10, mDNS 224.0.0.251
        assertTrue(cidrsContainIp(cidrsV4Only, "10.0.0.198"))
        assertTrue(cidrsContainIp(cidrsV4Only, "10.0.0.1"))
        assertTrue(cidrsContainIp(cidrsV4Only, "192.168.1.10"))
        assertTrue(cidrsContainIp(cidrsV4Only, "172.16.0.1"))
        assertTrue(cidrsContainIp(cidrsV4Only, "172.19.0.4"))
        assertTrue(cidrsContainIp(cidrsV4Only, "169.254.1.2"))
        assertTrue(cidrsContainIp(cidrsV4Only, "224.0.0.251"))
        assertTrue(cidrsContainIp(cidrsV4Only, "255.255.255.255"))

        // TUN IPv4 subnet (172.19.0.0..172.19.0.3, including DNAT DNS 172.19.0.2) MUST NOT be excluded!
        assertFalse(cidrsContainIp(cidrsV4Only, "172.19.0.0"))
        assertFalse(cidrsContainIp(cidrsV4Only, "172.19.0.1"))
        assertFalse(cidrsContainIp(cidrsV4Only, "172.19.0.2"))
        assertFalse(cidrsContainIp(cidrsV4Only, "172.19.0.3"))

        // Fake-IP pool & user proxyPrivateCidrs MUST NOT be excluded!
        assertFalse(cidrsContainIp(cidrsV4Only, "198.18.0.5"))
        assertFalse(cidrsContainIp(cidrsV4Only, "198.19.255.1"))
        assertFalse(cidrsContainIp(cidrsV4Only, "10.88.1.2"))
        // Public IPs MUST NOT be excluded!
        assertFalse(cidrsContainIp(cidrsV4Only, "1.1.1.1"))
        assertFalse(cidrsContainIp(cidrsV4Only, "8.8.8.8"))

        // With extraExcludeCidrs (e.g. physical router DNS 10.0.0.1): 10.0.0.1 is excluded from
        // route-exclude-address so :53 enters TUN, while LAN hosts such as 10.0.0.198 remain excluded.
        val cidrsMinusRouterDns = resolveTunPrivateBypassCidrs(
            enableIpv6 = false,
            tunIpv4Cidr = VpnDefaults.IPV4_CIDR,
            tunIpv6Cidr = null,
            fakeIpRange = "198.18.0.1/16",
            proxyPrivateCidrs = listOf("10.88.0.0/16"),
            extraExcludeCidrs = listOf("10.0.0.1"),
        )
        assertFalse(cidrsContainIp(cidrsMinusRouterDns, "10.0.0.1"))
        assertTrue(cidrsContainIp(cidrsMinusRouterDns, "10.0.0.198"))
        assertTrue(cidrsContainIp(cidrsMinusRouterDns, "10.0.0.2"))
        assertTrue(cidrsContainIp(cidrsMinusRouterDns, "192.168.1.10"))

        // With IPv6 enabled: fc00::/7 and fe80::/10 covered EXCEPT TUN IPv6 subnet fdfe:dcba:9876::/126.
        val cidrsDualStack = resolveTunPrivateBypassCidrs(
            enableIpv6 = true,
            tunIpv4Cidr = VpnDefaults.IPV4_CIDR,
            tunIpv6Cidr = VpnDefaults.IPV6_CIDR, // fdfe:dcba:9876::1/126
            fakeIpRange = "198.18.0.1/16",
            proxyPrivateCidrs = emptyList(),
        )
        assertTrue(cidrsDualStack.any { ":" in it })
        assertTrue(cidrsContainIp(cidrsDualStack, "fe80::1"))
        assertTrue(cidrsContainIp(cidrsDualStack, "fd00::1"))
        assertTrue(cidrsContainIp(cidrsDualStack, "fdfe:dcba:9876::4"))
        assertFalse(cidrsContainIp(cidrsDualStack, "fdfe:dcba:9876::1"))
        assertFalse(cidrsContainIp(cidrsDualStack, "fdfe:dcba:9876::2"))
        assertFalse(cidrsContainIp(cidrsDualStack, "2606:4700:4700::1111"))
    }

    @Test
    fun tunProfileCompilation_usesRouteExcludeAddressWithoutManagedRuleSet_andPlacesPrivateDirectRulesAfterDnsOut() {
        val profile = MihomoProfileState(
            id = 1,
            name = "US",
            ruleOverride = MihomoRuleOverrideState(
                enabled = true,
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "jp-node", enabled = true),
                ),
            ),
        )
        val state = AppState(
            runMode = RunModeTun,
            mihomoMode = MihomoModeRule,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(profile),
            enableIpv6 = false,
            enableLocalDns = true,
            overrideDns = false,
            tunBypassRuleSetTags = emptyList(),
            proxyAppListMode = ProxyAppListModeBlacklist,
        )

        val compiled = baseSource.compileMihomoProfile(
            appState = state,
            profile = profile,
            runMode = RunModeTun,
            exposePorts = true,
            tunApplicationUids = listOf(10200),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
            tunSelfUid = 10000,
        )
        val root = requireNotNull(compiled.finalYaml.loadMihomoProfileObject())

        // 1. User rule-providers preserved without injecting any managed private-bypass provider.
        val providers = requireNotNull(root["rule-providers"] as? Map<*, *>)
        assertEquals(setOf("user-bypass"), providers.keys)

        // 2. TUN listener uses route-exclude-address (NOT route-exclude-address-set, which would
        //    force AutoRedirectMarkMode=true on Android where sing-tun disables nftables!).
        val listeners = (root["listeners"] as? List<*>).orEmpty()
        assertEquals(1, listeners.size)
        val tun = requireNotNull(listeners.first() as? Map<*, *>)
        assertFalse("route-exclude-address-set" in tun)
        val routeExcludes = (tun["route-exclude-address"] as? List<*>).orEmpty().filterIsInstance<String>()
        assertTrue(routeExcludes.isNotEmpty())
        assertTrue(cidrsContainIp(routeExcludes, "10.0.0.198"))
        assertTrue(cidrsContainIp(routeExcludes, "192.168.1.10"))
        assertTrue(cidrsContainIp(routeExcludes, "224.0.0.251"))
        // Router physical DNS 10.0.0.1, TUN subnet 172.19.0.2, Fake-IP 198.18.0.5 stay routed to TUN.
        assertFalse(cidrsContainIp(routeExcludes, "10.0.0.1"))
        assertFalse(cidrsContainIp(routeExcludes, "172.19.0.2"))
        assertFalse(cidrsContainIp(routeExcludes, "198.18.0.5"))
        // Public IPs (e.g. Google / Cloudflare) MUST NOT be excluded!
        assertFalse(cidrsContainIp(routeExcludes, "142.250.190.78"))
        assertFalse(cidrsContainIp(routeExcludes, "1.1.1.1"))

        // 3. Rule order: dns-out rules FIRST, then private IP-CIDR DIRECT rules (covering router
        //    SMB 10.0.0.1:445!), then app-routing & MATCH.
        val rules = (root["rules"] as? List<*>).orEmpty().filterIsInstance<String>()
        val tcpDnsIdx = rules.indexOf("AND,((IN-NAME,asterisk-tun),(NETWORK,TCP),(DST-PORT,53)),dns-out")
        val udpDnsIdx = rules.indexOf("AND,((IN-NAME,asterisk-tun),(NETWORK,UDP),(DST-PORT,53)),dns-out")
        val lan10Idx = rules.indexOf("IP-CIDR,10.0.0.0/8,DIRECT,no-resolve")
        val lan192Idx = rules.indexOf("IP-CIDR,192.168.0.0/16,DIRECT,no-resolve")
        val bybitIdx = rules.indexOfFirst { it.contains("com.bybit.app") && it.endsWith(",jp-node") }
        val matchIdx = rules.indexOf("MATCH,Proxy")

        assertTrue(tcpDnsIdx in 0..1)
        assertTrue(udpDnsIdx in 0..1)
        assertTrue(lan10Idx > maxOf(tcpDnsIdx, udpDnsIdx))
        assertTrue(lan192Idx > maxOf(tcpDnsIdx, udpDnsIdx))
        assertTrue(bybitIdx > lan10Idx)
        assertTrue(matchIdx > bybitIdx)
    }

    @Test
    fun standbyTunProfile_doesNotInjectPrivateBypassRulesOrListeners() {
        val profile = MihomoProfileState(id = 1, name = "US")
        val state = AppState(
            runMode = RunModeTun,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(profile),
        )
        val standby = baseSource.compileMihomoProfile(
            appState = state,
            profile = profile,
            runMode = RunModeTun,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
        )
        val root = requireNotNull(standby.finalYaml.loadMihomoProfileObject())
        val listeners = (root["listeners"] as? List<*>).orEmpty()
        assertTrue(listeners.isEmpty())
        val rules = (root["rules"] as? List<*>).orEmpty().filterIsInstance<String>()
        assertFalse("IP-CIDR,10.0.0.0/8,DIRECT,no-resolve" in rules)
    }

    private fun cidrsContainIp(cidrs: List<String>, ipText: String): Boolean {
        val targetAddr = InetAddress.getByName(ipText)
        val targetIsV6 = targetAddr is Inet6Address
        val bitWidth = if (targetIsV6) 128 else 32
        val targetVal = BigInteger(1, targetAddr.address)
        return cidrs.any { cidr ->
            if ((":" in cidr) != targetIsV6) return@any false
            val parts = cidr.split('/')
            val netAddr = InetAddress.getByName(parts[0])
            val prefix = parts[1].toInt()
            if (targetIsV6 && netAddr !is Inet6Address) return@any false
            if (!targetIsV6 && netAddr !is Inet4Address) return@any false
            val hostBits = bitWidth - prefix
            val mask = BigInteger.ONE.shiftLeft(bitWidth).subtract(BigInteger.ONE)
                .xor(if (hostBits == 0) BigInteger.ZERO else BigInteger.ONE.shiftLeft(hostBits).subtract(BigInteger.ONE))
            targetVal.and(mask) == BigInteger(1, netAddr.address).and(mask)
        }
    }
}
