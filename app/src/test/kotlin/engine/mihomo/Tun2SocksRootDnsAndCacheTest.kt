// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import app.AppRouteEntry
import app.AppState
import app.MihomoProfileState
import app.MihomoRuleOverrideState
import app.effectiveFakeIpEnabled
import app.modes.MihomoModeGlobal
import app.modes.MihomoModeRule
import app.modes.ProxyAppListModeBlacklist
import app.modes.ProxyAppListModeGlobal
import app.modes.ProxyAppListModeWhitelist
import app.modes.RunModeTproxy
import app.modes.RunModeTun
import app.modes.RunModeTun2Socks
import app.modes.RunModeVpnService
import app.requiresGlobalProxyAppMode
import app.toAppBypassPolicySnapshot
import com.sun.net.httpserver.HttpServer
import engine.mihomo.runtime.MihomoControlClient
import engine.proxy.retryOnConnectRefused
import engine.root.buildNetdDnsFlushCommand
import engine.root.config.computeRootApplicationUids
import engine.root.config.resolveEffectiveRootAppBypassPolicy
import engine.root.config.toRootStartConfig
import engine.root.parseConnectivityNetIds
import engine.root.parseDiscoveredPhysicalNetIds
import engine.root.parseIpRuleNetIds
import engine.vpn.AndroidMihomoRuntime
import features.resources.runtime.MihomoResourceFilePaths
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Tun2SocksRootDnsAndCacheTest {
    private val baseSource = requireNotNull(
        """
        proxies:
          - name: us-node
            type: socks5
            server: us.example.com
            port: 1080
        proxy-groups:
          - name: Proxy
            type: select
            proxies:
              - us-node
        rules:
          - MATCH,Proxy
        """.trimIndent().loadMihomoProfileObject(),
    )

    private val fakeIpSubscription = requireNotNull(
        """
        dns:
          enable: true
          enhanced-mode: fake-ip
          fake-ip-range: 198.18.0.1/16
          nameserver:
            - https://dns.google/dns-query
          nameserver-policy:
            '+.douyinvod.com': '114.114.114.114'
        proxies:
          - name: us-node
            type: socks5
            server: us.example.com
            port: 1080
        proxy-groups:
          - name: Proxy
            type: select
            proxies:
              - us-node
        rules:
          - MATCH,Proxy
        """.trimIndent().loadMihomoProfileObject(),
    )

    private val testResourcePaths = MihomoResourceFilePaths(
        dataDir = "/data/user/0/app.test/files/clash",
        asteriskdPath = "/data/app/lib/libasteriskd.so",
        bpfMatcherPath = "/data/app/lib/libbpf-matcher.so",
        bpf2socksPath = "/data/app/lib/libbpf2socks.so",
        mihomoCorePath = "/data/app/lib/libmihomo.so",
        directCidrIpv4Path = "/data/user/0/app.test/files/clash/direct-ipv4.txt",
        directCidrIpv6Path = "/data/user/0/app.test/files/clash/direct-ipv6.txt",
        hevSocks5TunnelPath = "/data/app/lib/libhev-socks5-tunnel-cli.so",
    )

    @Test
    fun profileCacheFlags_standbyDisablesCacheLock_andActiveStoresFakeIpOnlyInFakeIpMode() {
        val profile = MihomoProfileState(id = 1, name = "Test")

        // 1. Standby core (exposePorts = false): must NEVER open/lock cache.db.
        val standby = baseSource.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTun2Socks,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = true,
                dnsEnhancedMode = MihomoDnsModeFakeIp,
                enableAppListEnhancement = true,
            ),
            profile = profile,
            runMode = RunModeTun2Socks,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        )
        val standbyProfile = requireNotNull(standby.finalYaml.loadMihomoProfileObject()?.get("profile") as? Map<*, *>)
        assertEquals(false, standbyProfile["store-selected"])
        assertEquals(false, standbyProfile["store-fake-ip"])

        // 2. Active redir-host core (exposePorts = true): keeps store-selected, disables store-fake-ip.
        val activeRedirHost = baseSource.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTun2Socks,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = true,
                dnsEnhancedMode = MihomoDnsModeRedirHost,
            ),
            profile = profile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        )
        val redirProfile = requireNotNull(activeRedirHost.finalYaml.loadMihomoProfileObject()?.get("profile") as? Map<*, *>)
        assertEquals(true, redirProfile["store-selected"])
        assertEquals(false, redirProfile["store-fake-ip"])

        // 3. Active fake-ip core (exposePorts = true): enables both store-selected and store-fake-ip.
        val activeFakeIp = baseSource.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTun2Socks,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = true,
                dnsEnhancedMode = MihomoDnsModeFakeIp,
                proxyAppListMode = ProxyAppListModeGlobal,
            ),
            profile = profile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        )
        val fakeIpProfile = requireNotNull(activeFakeIp.finalYaml.loadMihomoProfileObject()?.get("profile") as? Map<*, *>)
        assertEquals(true, fakeIpProfile["store-selected"])
        assertEquals(true, fakeIpProfile["store-fake-ip"])
    }

    @Test
    fun rootTransitionFence_tracksNestedTokens_rootActiveOwnership_andStandbyReleaseHook() {
        val hookCalls = AtomicInteger(0)
        AndroidMihomoRuntime.setStandbyReleaseHook { hookCalls.incrementAndGet() }
        try {
            AndroidMihomoRuntime.setRootRuntimeActive(false)
            assertFalse(AndroidMihomoRuntime.isRootTransitionInProgress)
            assertFalse(AndroidMihomoRuntime.isRootRuntimeActive)
            assertFalse(AndroidMihomoRuntime.isRootOwned)

            val first = AndroidMihomoRuntime.beginRootTransition()
            val second = AndroidMihomoRuntime.beginRootTransition()
            assertTrue(AndroidMihomoRuntime.isRootTransitionInProgress)
            assertTrue(AndroidMihomoRuntime.isRootOwned)
            assertEquals(2, hookCalls.get())

            // Marking ROOT active before ending transition leaves zero ownership gap.
            AndroidMihomoRuntime.setRootRuntimeActive(true)
            AndroidMihomoRuntime.endRootTransition(first)
            AndroidMihomoRuntime.endRootTransition(second)
            assertFalse(AndroidMihomoRuntime.isRootTransitionInProgress)
            assertTrue(AndroidMihomoRuntime.isRootRuntimeActive)
            assertTrue(AndroidMihomoRuntime.isRootOwned)

            AndroidMihomoRuntime.setRootRuntimeActive(false)
            assertFalse(AndroidMihomoRuntime.isRootRuntimeActive)
            assertFalse(AndroidMihomoRuntime.isRootOwned)
        } finally {
            AndroidMihomoRuntime.setRootRuntimeActive(false)
            AndroidMihomoRuntime.setStandbyReleaseHook(null)
        }
    }

    @Test
    fun retryOnConnectRefused_retriesTransientConnectException_andFailsFastOnOtherErrors() = runBlocking {
        // Succeeds on 3rd attempt after two ConnectExceptions (including wrapped cause).
        val attempts = AtomicInteger(0)
        retryOnConnectRefused(maxAttempts = 3, delayMillis = 1L) {
            val n = attempts.incrementAndGet()
            if (n == 1) throw ConnectException("Connection refused")
            if (n == 2) throw IOException("wrapped", ConnectException("Connection refused"))
        }
        assertEquals(3, attempts.get())

        // Non-ConnectException fails immediately without retrying.
        val otherAttempts = AtomicInteger(0)
        val caught = runCatching {
            retryOnConnectRefused(maxAttempts = 3, delayMillis = 1L) {
                otherAttempts.incrementAndGet()
                throw IllegalStateException("HTTP 500")
            }
        }.exceptionOrNull()
        assertTrue(caught is IllegalStateException)
        assertEquals(1, otherAttempts.get())
    }

    @Test
    fun domesticMediaCdnNameserverPolicy_injectedForBothOverrideDnsModes_preservingExplicitUserEntries() {
        val profile = MihomoProfileState(id = 1, name = "Test")
        val expectedDirect = listOf("10.0.0.1", "223.5.5.5", "119.29.29.29")

        // 1. overrideDns = true: injects all domestic Douyin/WeChat CDN suffixes & merges fake-ip-filter.
        val overrideOn = baseSource.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTun2Socks,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = true,
                dnsEnhancedMode = MihomoDnsModeFakeIp,
                dnsFakeIpFilter = listOf("*.lan"), // simulates upgraded pre-fix user preference
                proxyAppListMode = ProxyAppListModeGlobal,
            ),
            profile = profile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        )
        val onDns = requireNotNull(overrideOn.finalYaml.loadMihomoProfileObject()?.get("dns") as? Map<*, *>)
        val onPolicy = requireNotNull(onDns["nameserver-policy"] as? Map<*, *>)
        assertEquals(expectedDirect, onPolicy["geosite:cn"])
        assertEquals(expectedDirect, onPolicy["+.douyinvod.com"])
        assertEquals(expectedDirect, onPolicy["+.douyinpic.com"])
        assertEquals(expectedDirect, onPolicy["+.byteimg.com"])
        assertEquals(expectedDirect, onPolicy["+.zjcdn.com"])
        assertEquals(expectedDirect, onPolicy["+.qpic.cn"])
        val mergedFilter = (onDns["fake-ip-filter"] as? List<*>).orEmpty()
        assertTrue("*.lan" in mergedFilter)
        assertTrue("+.douyinvod.com" in mergedFilter)
        assertTrue("+.zjcdn.com" in mergedFilter)

        // 2. overrideDns = false: preserves explicit user/subscription policy for '+.douyinvod.com'
        //    while injecting all other missing domestic CDN suffixes + direct-nameserver.
        val overrideOff = fakeIpSubscription.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTun2Socks,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = false,
                proxyAppListMode = ProxyAppListModeGlobal,
            ),
            profile = profile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        )
        val offDns = requireNotNull(overrideOff.finalYaml.loadMihomoProfileObject()?.get("dns") as? Map<*, *>)
        val offPolicy = requireNotNull(offDns["nameserver-policy"] as? Map<*, *>)
        assertEquals("114.114.114.114", offPolicy["+.douyinvod.com"])
        assertEquals(expectedDirect, offPolicy["+.douyinpic.com"])
        assertEquals(expectedDirect, offPolicy["+.byteimg.com"])
        assertEquals(expectedDirect, offPolicy["+.zjcdn.com"])
        assertEquals(expectedDirect, offPolicy["+.qpic.cn"])
        assertEquals(expectedDirect, offDns["direct-nameserver"])
        assertEquals(false, offDns["direct-nameserver-follow-policy"])
    }

    @Test
    fun rootDirectAppRoutingPromotion_andSnapshotTracking_coverGlobalBlacklistWhitelistAndRaw() {
        val profile = MihomoProfileState(
            id = 1,
            name = "Test",
            ruleOverride = MihomoRuleOverrideState(
                enabled = true,
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.ss.android.ugc.aweme", targetPolicy = "DIRECT", enabled = true),
                    AppRouteEntry(id = 2, packageName = "com.tencent.mm", targetPolicy = "direct", enabled = true),
                    AppRouteEntry(id = 3, packageName = "org.telegram.messenger", targetPolicy = "Proxy", enabled = true),
                    AppRouteEntry(id = 4, packageName = "com.disabled.app", targetPolicy = "DIRECT", enabled = false),
                ),
            ),
        )

        // Global -> promoted to Blacklist with DIRECT packages.
        val globalState = AppState(
            runMode = RunModeTun2Socks,
            mihomoMode = MihomoModeRule,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(profile),
            proxyAppListMode = ProxyAppListModeGlobal,
        )
        val globalPolicy = globalState.resolveEffectiveRootAppBypassPolicy()
        assertEquals(ProxyAppListModeBlacklist, globalPolicy.mode)
        assertTrue(globalPolicy.selectedAppKeys.isEmpty())
        assertEquals(listOf("com.ss.android.ugc.aweme", "com.tencent.mm"), globalPolicy.directRoutePackages)

        // Blacklist -> keeps selected apps + promotes DIRECT packages.
        val blacklistState = globalState.copy(
            proxyAppListMode = ProxyAppListModeBlacklist,
            proxyAppListSelectedApps = listOf("0:com.bank.app"),
        )
        val blacklistPolicy = blacklistState.resolveEffectiveRootAppBypassPolicy()
        assertEquals(ProxyAppListModeBlacklist, blacklistPolicy.mode)
        assertEquals(listOf("0:com.bank.app"), blacklistPolicy.selectedAppKeys)
        assertEquals(listOf("com.ss.android.ugc.aweme", "com.tencent.mm"), blacklistPolicy.directRoutePackages)

        // Whitelist -> untouched (does not convert to Blacklist or mix DIRECT into Whitelist).
        val whitelistState = globalState.copy(
            proxyAppListMode = ProxyAppListModeWhitelist,
            proxyAppListSelectedApps = listOf("0:org.telegram.messenger"),
        )
        val whitelistPolicy = whitelistState.resolveEffectiveRootAppBypassPolicy()
        assertEquals(ProxyAppListModeWhitelist, whitelistPolicy.mode)
        assertEquals(listOf("0:org.telegram.messenger"), whitelistPolicy.selectedAppKeys)
        assertTrue(whitelistPolicy.directRoutePackages.isEmpty())

        // Non-rule mode or raw config -> no promotion.
        assertEquals(
            ProxyAppListModeGlobal,
            globalState.copy(mihomoMode = MihomoModeGlobal).resolveEffectiveRootAppBypassPolicy().mode,
        )
        assertEquals(
            ProxyAppListModeGlobal,
            globalState.copy(mihomoProfiles = listOf(profile.copy(disableOverrides = true)))
                .resolveEffectiveRootAppBypassPolicy().mode,
        )

        // Snapshot tracks ROOT DIRECT app-route changes and DNS/Enhancement toggles for live restart.
        val beforeSnap = globalState.toAppBypassPolicySnapshot()
        assertEquals(listOf("com.ss.android.ugc.aweme", "com.tencent.mm"), beforeSnap.directBypassPackages)
        val afterToggleOverrideDns = globalState.copy(overrideDns = !globalState.overrideDns).toAppBypassPolicySnapshot()
        assertNotEquals(beforeSnap, afterToggleOverrideDns)
        val afterToggleEnhance = globalState.copy(enableAppListEnhancement = true).toAppBypassPolicySnapshot()
        assertNotEquals(beforeSnap, afterToggleEnhance)
    }

    @Test
    fun computeRootApplicationUids_expandsBarePackagesAcrossDualAppProfiles_andKeepsExplicitUsers() {
        val appIds = mapOf(
            "com.ss.android.ugc.aweme" to 10234,
            "com.tencent.mm" to 10111,
            "com.work.only" to 10300,
        )
        val uids = computeRootApplicationUids(
            packageKeys = listOf(
                "0:com.tencent.mm",
                "999:com.work.only",
                "com.ss.android.ugc.aweme",
            ),
            barePackageUserIds = listOf(0, 10, 999),
            resolveAppId = { pkg -> appIds[pkg] },
        )
        assertEquals(
            listOf(
                10111,        // 0:com.tencent.mm
                10234,        // 0:com.ss.android.ugc.aweme
                1_010_234,    // 10:com.ss.android.ugc.aweme
                99_910_234,   // 999:com.ss.android.ugc.aweme
                99_910_300,   // 999:com.work.only (secondary-user only)
            ),
            uids,
        )
    }

    @Test
    fun fakeIpGuard_coversBlacklistWhitelistPromotedDirect_andAlignsRootStartConfigWithCompiledYaml() {
        val directProfile = MihomoProfileState(
            id = 1,
            name = "Test",
            ruleOverride = MihomoRuleOverrideState(
                enabled = true,
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.ss.android.ugc.aweme", targetPolicy = "DIRECT", enabled = true),
                ),
            ),
        )
        val plainProfile = MihomoProfileState(id = 1, name = "Test")

        // 1. overrideDns = false must NOT falsely trigger effectiveFakeIpEnabled / requiresGlobalProxyAppMode.
        val overrideOffWithUiFakeIp = AppState(
            runMode = RunModeTun2Socks,
            overrideDns = false,
            dnsEnhancedMode = MihomoDnsModeFakeIp,
            proxyAppListMode = ProxyAppListModeBlacklist,
            enableAppListEnhancement = false,
        )
        assertFalse(overrideOffWithUiFakeIp.effectiveFakeIpEnabled)
        assertFalse(overrideOffWithUiFakeIp.requiresGlobalProxyAppMode)

        // 2. ROOT Whitelist without Enhancement downgrades subscription fake-ip -> redir-host AND sets enableFakeIp=false.
        val whitelistState = AppState(
            runMode = RunModeTun2Socks,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(plainProfile),
            overrideDns = false,
            proxyAppListMode = ProxyAppListModeWhitelist,
            proxyAppListSelectedApps = listOf("0:org.telegram.messenger"),
            enableAppListEnhancement = false,
        )
        val whitelistYaml = fakeIpSubscription.compileMihomoProfile(
            appState = whitelistState,
            profile = plainProfile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        ).finalYaml.toByteArray(Charsets.UTF_8)
        assertFalse(isMihomoProfileFakeIpEnabled(whitelistYaml))
        assertFalse(
            whitelistState.toRootStartConfig(
                runtimeEventReceiver = "app.test/.Receiver",
                mihomoProfileBytes = whitelistYaml,
                resourceFilePaths = testResourcePaths,
                rawConfig = null,
            ).enableFakeIp,
        )

        // 3. ROOT Global promoted to Blacklist by DIRECT app-route without Enhancement also downgrades fake-ip.
        val promotedDirectState = AppState(
            runMode = RunModeTun2Socks,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(directProfile),
            overrideDns = false,
            proxyAppListMode = ProxyAppListModeGlobal,
            enableAppListEnhancement = false,
        )
        val promotedYaml = fakeIpSubscription.compileMihomoProfile(
            appState = promotedDirectState,
            profile = directProfile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        ).finalYaml.toByteArray(Charsets.UTF_8)
        assertFalse(isMihomoProfileFakeIpEnabled(promotedYaml))

        // 4. ROOT Global (no bypass) + overrideDns = false + subscription fake-ip => RootStartConfig.enableFakeIp = TRUE!
        val globalSubFakeIpState = AppState(
            runMode = RunModeTun2Socks,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(plainProfile),
            overrideDns = false,
            dnsEnhancedMode = MihomoDnsModeRedirHost, // UI default is redir-host, subscription is fake-ip
            proxyAppListMode = ProxyAppListModeGlobal,
            enableAppListEnhancement = false,
        )
        val globalSubYaml = fakeIpSubscription.compileMihomoProfile(
            appState = globalSubFakeIpState,
            profile = plainProfile,
            runMode = RunModeTun2Socks,
            exposePorts = true,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("10.0.0.1"),
        ).finalYaml.toByteArray(Charsets.UTF_8)
        assertTrue(isMihomoProfileFakeIpEnabled(globalSubYaml))
        val rootStart = globalSubFakeIpState.toRootStartConfig(
            runtimeEventReceiver = "app.test/.Receiver",
            mihomoProfileBytes = globalSubYaml,
            resourceFilePaths = testResourcePaths,
            rawConfig = null,
        )
        assertTrue(rootStart.enableFakeIp)
        assertEquals("198.18.0.0/16", rootStart.fakeIpIpv4Pool)

        // 5. ROOT TUN listener promotes Global -> Blacklist when DIRECT app-routes exist.
        val tunListener = promotedDirectState.toMihomoTunListenerYamlMap(
            applicationUids = listOf(10234),
            ruleProviders = null,
            selfUid = 10000,
        )
        val excluded = (tunListener["exclude-uid"] as? List<*>).orEmpty()
        assertTrue(10234 in excluded)
        assertTrue(10000 in excluded)
    }

    @Test
    fun rootDnsCacheFlusher_parsesPhysicalNetIdsExcludingVpn_andBuildsSafeNdcCommand() {
        val dumpsysSample = """
            Active default network: 105
            NetworkAgentInfo{network{105}  handle{451092422669}  ni{[type: WIFI[], state: CONNECTED/CONNECTED]}  lp{{InterfaceName: wlan0}}}
            NetworkAgentInfo{network{104}  handle{446797455373}  ni{[type: MOBILE[LTE], state: CONNECTED/CONNECTED]}}
            NetworkAgentInfo{network{108}  handle{463977324557}  ni{[type: VPN[], state: CONNECTED/CONNECTED]}  nc{[ Transports: VPN Capabilities: ... TRANSPORT_VPN ]}}
            NetworkAgentInfo [WIFI () - 112]
            NetworkAgentInfo [VPN () - 119]
        """.trimIndent()
        assertEquals(listOf(104, 105, 112), parseConnectivityNetIds(dumpsysSample))

        val ipRuleSample = """
            0:	from all lookup local
            10000:	from all fwmark 0xc0000/0xd0000 lookup 99
            13000:	from all fwmark 0x10069/0x1ffff iif lo lookup wlan0
            13000:	from all fwmark 0x10068/0x1ffff iif lo lookup rmnet_data1
            13000:	from all fwmark 0x1006c/0x1ffff iif lo lookup tun0
            13000:	from all fwmark 0x1006d/0x1ffff iif lo lookup asterisk0
            13000:	from all fwmark 0x10063/0x1ffff iif lo lookup local_network
            13000:	from all fwmark 0x006a/0xffff lookup dummy0
        """.trimIndent()
        // 0x69 = 105, 0x68 = 104; tun0 (108), asterisk0 (109), local_network (99), dummy0 (106) excluded.
        assertEquals(listOf(104, 105), parseIpRuleNetIds(ipRuleSample))

        val combined = "$ipRuleSample\n---CONNECTIVITY---\n$dumpsysSample"
        assertEquals(listOf(104, 105, 112), parseDiscoveredPhysicalNetIds(combined))

        assertNull(buildNetdDnsFlushCommand(emptyList()))
        assertNull(buildNetdDnsFlushCommand(listOf(0, 51, 99)))
        val cmd = buildNetdDnsFlushCommand(listOf(112, 105, 105, 99, 104))
        assertEquals(
            "for net_id in 104 105 112; do ndc resolver clearnetdns \"\$net_id\" >/dev/null 2>&1 || ndc resolver flushnet \"\$net_id\" >/dev/null 2>&1 || :; done",
            cmd,
        )
    }

    @Test
    fun mihomoControlClient_cacheFlushEndpoints_postCorrectPathsAndAuthHeader() {
        val requests = CopyOnWriteArrayList<Triple<String, String, String?>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/") { exchange ->
                requests += Triple(
                    exchange.requestMethod,
                    exchange.requestURI.path,
                    exchange.requestHeaders.getFirst("Authorization"),
                )
                exchange.sendResponseHeaders(204, -1)
                exchange.close()
            }
            server.start()
            val config = MihomoControlConfig(
                host = "127.0.0.1",
                port = server.address.port,
                secret = "test-secret",
            )
            val client = MihomoControlClient()
            // Bridge mode is a safe no-op (no HTTP request issued).
            client.flushDnsCache(config, useBridge = true)
            client.flushFakeIpCache(config, useBridge = true)
            assertTrue(requests.isEmpty())

            // API mode issues POST /cache/dns/flush and POST /cache/fakeip/flush.
            client.flushDnsCache(config, useBridge = false)
            client.flushFakeIpCache(config, useBridge = false)
            assertEquals(
                listOf(
                    Triple("POST", "/cache/dns/flush", "Bearer test-secret"),
                    Triple("POST", "/cache/fakeip/flush", "Bearer test-secret"),
                ),
                requests.toList(),
            )
        } finally {
            server.stop(0)
        }
    }
}
