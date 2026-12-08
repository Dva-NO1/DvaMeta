// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import app.AppRouteEntry
import app.AppState
import app.MihomoOverrideRuleState
import app.MihomoOverrideScriptState
import app.MihomoProfileState
import app.MihomoProfileType
import app.MihomoRuleOverrideProjection
import app.MihomoRuleOverrideState
import app.MihomoSourceRuleEditAction
import app.MihomoSourceRuleEditState
import app.MihomoSubscriptionInfo
import app.effects.RunningConfigurationApplier
import app.effectiveEntryCount
import app.entryIds
import app.hasRuntimeRelevantChanges
import app.modes.MihomoModeDirect
import app.modes.MihomoModeGlobal
import app.modes.MihomoModeRule
import app.modes.ProxyAppListModeBlacklist
import app.modes.ProxyAppListModeGlobal
import app.modes.ProxyAppListModeWhitelist
import app.modes.RunModeTproxy
import app.modes.RunModeTun
import app.modes.RunModeVpnService
import app.toAppBypassPolicySnapshot
import engine.vpn.toVpnApplicationPolicy
import app.nextEntryId
import app.normalized
import app.observeProxyRunningForFeedbackReset
import app.referencedCrossProfileIds
import app.ruleOverrideRuntimeProjection
import app.runtimeProjection
import app.selectedMihomoProfileRuntimeSnapshot
import app.structuralError
import data.MihomoRuleOverrideJson
import engine.mihomo.runtime.MihomoConfigRejectedException
import engine.proxy.ProfileApplyFailure
import engine.proxy.ProfileApplyFeedbackState
import engine.proxy.sanitizeProfileApplyFailureDetail
import features.mihomo.HomeAppRoutingBadge
import features.mihomo.HomeAppRoutingStatus
import features.mihomo.formatAppRouteTargetLabel
import features.mihomo.reduceHomeAppRoutingEntryState
import features.mihomo.reduceMihomoProfileDisplay
import features.mihomo.saveMihomoProfileRuleOverride
import features.mihomo.shouldUseCompactProxyAppRoutingAction
import features.subscription.usecase.MihomoProfileSubscriptionUpdate
import features.subscription.usecase.subscriptionFetchIdentity
import features.subscription.usecase.withUpdatedMihomoProfiles
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MihomoAppRoutingTest {
    @Test
    fun compileAppRoutes_normalGenerationPreservesOrderAndFormat() {
        val entries = listOf(
            AppRouteEntry(id = 1, packageName = " com.tencent.mm ", appLabel = "WeChat", targetPolicy = " DIRECT "),
            AppRouteEntry(id = 2, packageName = "org.telegram.messenger", appLabel = "Telegram", targetPolicy = "🇭🇰 Hong Kong"),
            AppRouteEntry(id = 3, packageName = "com.example.ads", targetPolicy = "REJECT"),
        )
        val result = compileAppRoutes(
            entries = entries,
            availablePolicyGroups = setOf("DIRECT", "REJECT", "🇭🇰 Hong Kong"),
        )

        assertEquals(
            listOf(
                "PROCESS-NAME,com.tencent.mm,DIRECT",
                "PROCESS-NAME,org.telegram.messenger,🇭🇰 Hong Kong",
                "PROCESS-NAME,com.example.ads,REJECT",
            ),
            result.rules,
        )
        assertTrue(result.diagnostics.isEmpty())
        assertFalse(result.hasInvalidEntries)
        assertEquals(setOf(1, 2, 3), result.activeEntryIds)
        assertTrue(result.invalidEntryIds.isEmpty())
    }

    @Test
    fun compileAppRoutes_disabledEntriesAreSkippedAndDoNotShadowLaterEnabledEntry() {
        val entries = listOf(
            AppRouteEntry(id = 1, packageName = "com.example.app", targetPolicy = "DIRECT", enabled = false),
            AppRouteEntry(id = 2, packageName = "", targetPolicy = "", enabled = false),
            AppRouteEntry(id = 3, packageName = "com.example.app", targetPolicy = "Proxy", enabled = true),
        )
        val result = compileAppRoutes(
            entries = entries,
            availablePolicyGroups = setOf("DIRECT", "REJECT", "Proxy"),
        )

        assertEquals(listOf("PROCESS-NAME,com.example.app,Proxy"), result.rules)
        assertTrue(result.diagnostics.isEmpty())
        assertEquals(setOf(3), result.activeEntryIds)
    }

    @Test
    fun compileAppRoutes_duplicatePackagesTakeFirstEnabledAndReportCaseInsensitiveDuplicates() {
        val entries = listOf(
            AppRouteEntry(id = 10, packageName = "com.Example.App", targetPolicy = "Proxy"),
            AppRouteEntry(id = 11, packageName = "com.Example.App", targetPolicy = "DIRECT"),
            AppRouteEntry(id = 12, packageName = "COM.example.app", targetPolicy = "REJECT"),
            AppRouteEntry(id = 13, packageName = "com.other.app", targetPolicy = "DIRECT"),
        )
        val result = compileAppRoutes(
            entries = entries,
            availablePolicyGroups = setOf("DIRECT", "REJECT", "Proxy"),
        )

        assertEquals(
            listOf(
                "PROCESS-NAME,com.Example.App,Proxy",
                "PROCESS-NAME,com.other.app,DIRECT",
            ),
            result.rules,
        )
        assertEquals(setOf(10, 13), result.activeEntryIds)
        assertEquals(setOf(11, 12), result.invalidEntryIds)
        assertEquals(AppRouteInvalidReason.DuplicatePackage, result.diagnosticsByEntryId[11]?.reason)
        assertEquals(AppRouteInvalidReason.DuplicatePackage, result.diagnosticsByEntryId[12]?.reason)
    }

    @Test
    fun compileAppRoutes_missingPolicyGroupSkipsInvalidEntryAndPreservesValidSiblings() {
        val entries = listOf(
            AppRouteEntry(id = 1, packageName = "com.example.valid", targetPolicy = "DIRECT"),
            AppRouteEntry(id = 2, packageName = "com.example.stale", targetPolicy = "DeletedGroup"),
            AppRouteEntry(id = 3, packageName = "com.example.proxy", targetPolicy = "Proxy"),
        )
        val result = compileAppRoutes(
            entries = entries,
            availablePolicyGroups = setOf("DIRECT", "REJECT", "Proxy"),
        )

        assertEquals(
            listOf(
                "PROCESS-NAME,com.example.valid,DIRECT",
                "PROCESS-NAME,com.example.proxy,Proxy",
            ),
            result.rules,
        )
        assertEquals(setOf(1, 3), result.activeEntryIds)
        assertEquals(setOf(2), result.missingPolicyEntryIds)
        assertEquals(
            listOf(
                AppRouteCompileDiagnostic(
                    entryId = 2,
                    packageName = "com.example.stale",
                    targetPolicy = "DeletedGroup",
                    reason = AppRouteInvalidReason.MissingPolicyGroup,
                ),
            ),
            result.diagnostics,
        )

        val emptyGroupResult = compileAppRoutes(entries = entries, availablePolicyGroups = emptySet())
        assertTrue(emptyGroupResult.rules.isEmpty())
        assertEquals(setOf(1, 2, 3), emptyGroupResult.missingPolicyEntryIds)
    }

    @Test
    fun compileAppRoutes_invalidFieldsEmitSpecificDiagnostics() {
        val entries = listOf(
            AppRouteEntry(id = 1, packageName = "   ", targetPolicy = "DIRECT"),
            AppRouteEntry(id = 2, packageName = "com.bad,pkg", targetPolicy = "DIRECT"),
            AppRouteEntry(id = 3, packageName = "com.bad\npkg", targetPolicy = "DIRECT"),
            AppRouteEntry(id = 4, packageName = "com.ok.pkg", targetPolicy = "  "),
            AppRouteEntry(id = 5, packageName = "com.ok.pkg2", targetPolicy = "Proxy,Extra"),
        )
        val result = compileAppRoutes(entries, availablePolicyGroups = setOf("DIRECT", "Proxy"))

        assertTrue(result.rules.isEmpty())
        assertEquals(AppRouteInvalidReason.InvalidPackageName, result.diagnosticsByEntryId[1]?.reason)
        assertEquals(AppRouteInvalidReason.InvalidPackageName, result.diagnosticsByEntryId[2]?.reason)
        assertEquals(AppRouteInvalidReason.InvalidPackageName, result.diagnosticsByEntryId[3]?.reason)
        assertEquals(AppRouteInvalidReason.BlankTargetPolicy, result.diagnosticsByEntryId[4]?.reason)
        assertEquals(AppRouteInvalidReason.BlankTargetPolicy, result.diagnosticsByEntryId[5]?.reason)
    }

    @Test
    fun compileAppRoutes_emptyListProducesEmptyResultAndEmptyProjection() {
        val result = compileAppRoutes(emptyList(), setOf("DIRECT", "REJECT"))
        assertSame(AppRouteCompileResult.Empty, result)
        assertTrue(result.rules.isEmpty())
        assertTrue(result.diagnostics.isEmpty())
        assertFalse(result.hasInvalidEntries)

        val state = MihomoRuleOverrideState(enabled = false, appRoutes = emptyList())
        assertEquals(MihomoRuleOverrideProjection.Empty, state.runtimeProjection())
    }

    @Test
    fun mergeOrder_appRoutesAppearStrictlyBeforeManualPrependAndOtherOverrides() {
        val override = MihomoRuleOverrideState(
            enabled = true,
            prependRules = listOf(
                MihomoOverrideRuleState(id = 1, rawRule = "DOMAIN-SUFFIX,manual.example,Proxy"),
            ),
            beforeMatchRules = listOf(
                MihomoOverrideRuleState(id = 2, rawRule = "GEOIP,CN,DIRECT"),
            ),
            sourceEdits = listOf(
                MihomoSourceRuleEditState(
                    id = 3,
                    sourceRule = "DOMAIN,remove.me,Proxy",
                    action = MihomoSourceRuleEditAction.Remove,
                ),
                MihomoSourceRuleEditState(
                    id = 4,
                    sourceRule = "DOMAIN,replace.me,Proxy",
                    action = MihomoSourceRuleEditAction.Replace,
                    replacementRule = "DOMAIN,replace.me,DIRECT",
                ),
            ),
            matchTarget = "Proxy",
            appRoutes = listOf(
                AppRouteEntry(id = 5, packageName = "com.first.app", targetPolicy = "DIRECT"),
                AppRouteEntry(id = 6, packageName = "com.second.app", targetPolicy = "Proxy"),
            ),
        )
        val source = linkedMapOf<String, Any?>(
            "proxy-groups" to listOf(mapOf("name" to "Proxy", "type" to "select")),
            "rules" to listOf(
                "DOMAIN,remove.me,Proxy",
                "DOMAIN,replace.me,Proxy",
                "DOMAIN,keep.me,DIRECT",
                "MATCH,DIRECT",
            ),
        )

        val projection = override.runtimeProjection(setOf("DIRECT", "REJECT", "Proxy"))
        assertEquals(
            listOf(
                "PROCESS-NAME,com.first.app,DIRECT",
                "PROCESS-NAME,com.second.app,Proxy",
                "DOMAIN-SUFFIX,manual.example,Proxy",
            ),
            projection.prependRules,
        )
        assertEquals(7, projection.effectiveEntryCount)

        val result = source.applyMihomoRuleOverride(override)
        assertEquals(
            listOf(
                "PROCESS-NAME,com.first.app,DIRECT",
                "PROCESS-NAME,com.second.app,Proxy",
                "DOMAIN-SUFFIX,manual.example,Proxy",
                "DOMAIN,replace.me,DIRECT",
                "DOMAIN,keep.me,DIRECT",
                "GEOIP,CN,DIRECT",
                "MATCH,Proxy",
            ),
            result.config["rules"],
        )
        assertEquals(mapOf(3 to 1, 4 to 1), result.diagnostics.sourceEditMatches)
        assertEquals(setOf(5, 6), result.diagnostics.appRouteResult.activeEntryIds)
    }

    @Test
    fun manualOverrideDisabled_onlyAppRoutesApplyAndSourceEditsNeverExecute() {
        val override = MihomoRuleOverrideState(
            enabled = false,
            prependRules = listOf(
                MihomoOverrideRuleState(id = 1, rawRule = "DOMAIN,paused.example,REJECT"),
            ),
            beforeMatchRules = listOf(
                MihomoOverrideRuleState(id = 2, rawRule = "GEOIP,CN,DIRECT"),
            ),
            sourceEdits = listOf(
                MihomoSourceRuleEditState(
                    id = 3,
                    sourceRule = "DOMAIN,must.stay,Proxy",
                    action = MihomoSourceRuleEditAction.Remove,
                ),
            ),
            matchTarget = "REJECT",
            appRoutes = listOf(
                AppRouteEntry(id = 4, packageName = "com.only.app", targetPolicy = "DIRECT"),
            ),
        )
        val source = linkedMapOf<String, Any?>(
            "proxy-groups" to listOf(mapOf("name" to "Proxy", "type" to "select")),
            "rules" to listOf(
                "DOMAIN,must.stay,Proxy",
                "MATCH,Proxy",
            ),
        )

        val projection = override.runtimeProjection()
        assertEquals(listOf("PROCESS-NAME,com.only.app,DIRECT"), projection.prependRules)
        assertTrue(projection.beforeMatchRules.isEmpty())
        assertTrue(projection.removedSourceRules.isEmpty())
        assertTrue(projection.replacedSourceRules.isEmpty())
        assertNull(projection.matchTarget)
        assertEquals(1, projection.effectiveEntryCount)

        val applied = source.applyMihomoRuleOverride(override)
        assertEquals(
            listOf(
                "PROCESS-NAME,com.only.app,DIRECT",
                "DOMAIN,must.stay,Proxy",
                "MATCH,Proxy",
            ),
            applied.config["rules"],
        )
        assertTrue(applied.diagnostics.sourceEditMatches.isEmpty())

        // Raw mode disables both manual overrides and app routes.
        val rawProfile = MihomoProfileState(
            id = 1,
            name = "Raw",
            disableOverrides = true,
            ruleOverride = override,
        )
        assertEquals(MihomoRuleOverrideProjection.Empty, rawProfile.ruleOverrideRuntimeProjection())
    }

    @Test
    fun idAllocation_structuralValidation_normalization_andJsonRoundTrip() {
        val state = MihomoRuleOverrideState(
            enabled = false,
            prependRules = listOf(MihomoOverrideRuleState(id = 1, rawRule = " DOMAIN,a.com,DIRECT ", remark = " r1 ")),
            beforeMatchRules = listOf(MihomoOverrideRuleState(id = 3, rawRule = "GEOIP,CN,DIRECT")),
            sourceEdits = listOf(
                MihomoSourceRuleEditState(
                    id = 2,
                    sourceRule = " DOMAIN,b.com,Proxy ",
                    action = MihomoSourceRuleEditAction.Remove,
                ),
            ),
            appRoutes = listOf(
                AppRouteEntry(
                    id = 4,
                    packageName = " com.example.chat ",
                    appLabel = " Chat ",
                    targetPolicy = " Proxy ",
                    remark = " note ",
                ),
            ),
        )

        assertEquals(listOf(1, 3, 2, 4), state.entryIds())
        assertEquals(5, state.nextEntryId())
        assertNull(state.structuralError())

        // Gap reuse when Int.MAX_VALUE - 1 is taken in appRoutes.
        val nearMax = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(id = 1, packageName = "com.a", targetPolicy = "DIRECT"),
                AppRouteEntry(id = Int.MAX_VALUE - 1, packageName = "com.b", targetPolicy = "DIRECT"),
            ),
        )
        assertEquals(2, nearMax.nextEntryId())

        // Normalization trims all AppRouteEntry text fields.
        val normalized = state.normalized()
        assertEquals(
            AppRouteEntry(
                id = 4,
                packageName = "com.example.chat",
                appLabel = "Chat",
                targetPolicy = "Proxy",
                enabled = true,
                remark = "note",
            ),
            normalized.appRoutes.single(),
        )

        // Structural validation catches duplicate ID across lists, out-of-range ID, and invalid enabled fields.
        val dupIdAcrossLists = state.copy(
            appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.dup", targetPolicy = "DIRECT")),
        )
        assertNotNull(dupIdAcrossLists.structuralError())

        val invalidId = MihomoRuleOverrideState(
            appRoutes = listOf(AppRouteEntry(id = 0, packageName = "com.zero", targetPolicy = "DIRECT")),
        )
        assertNotNull(invalidId.structuralError())

        val maxIntId = MihomoRuleOverrideState(
            appRoutes = listOf(AppRouteEntry(id = Int.MAX_VALUE, packageName = "com.max", targetPolicy = "DIRECT")),
        )
        assertNotNull(maxIntId.structuralError())

        val commaInPackage = MihomoRuleOverrideState(
            appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.a,b", targetPolicy = "DIRECT")),
        )
        assertNotNull(commaInPackage.structuralError())

        val newlineInTarget = MihomoRuleOverrideState(
            appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.a", targetPolicy = "DIRECT\nEXTRA")),
        )
        assertNotNull(newlineInTarget.structuralError())

        val blankDisabledAllowed = MihomoRuleOverrideState(
            appRoutes = listOf(AppRouteEntry(id = 1, packageName = "", targetPolicy = "", enabled = false)),
        )
        assertNull(blankDisabledAllowed.structuralError())

        // JSON encode/decode round-trip.
        val encoded = MihomoRuleOverrideJson.encode(normalized)
        assertEquals(normalized, MihomoRuleOverrideJson.decode(profileId = 1, payload = encoded))

        // Legacy JSON without appRoutes decodes with emptyList().
        val legacyJson = """{"enabled":true,"prependRules":[{"id":1,"enabled":true,"rawRule":"DOMAIN,a.com,DIRECT","remark":""}],"beforeMatchRules":[],"sourceEdits":[],"matchTarget":null}"""
        val decodedLegacy = MihomoRuleOverrideJson.decode(profileId = 1, payload = legacyJson)
        assertTrue(decodedLegacy.appRoutes.isEmpty())
        assertEquals(1, decodedLegacy.prependRules.size)

        // Runtime-relevant change detection ignores appLabel/remark/disabled edits, triggers on enabled change.
        val profileBefore = MihomoProfileState(id = 1, name = "P", ruleOverride = normalized)
        val profileLabelOnlyChange = profileBefore.copy(
            ruleOverride = normalized.copy(
                appRoutes = listOf(normalized.appRoutes.single().copy(appLabel = "Renamed", remark = "new")),
            ),
        )
        val profilePolicyChange = profileBefore.copy(
            ruleOverride = normalized.copy(
                appRoutes = listOf(normalized.appRoutes.single().copy(targetPolicy = "DIRECT")),
            ),
        )
        assertFalse(profileBefore.hasRuntimeRelevantChanges(profileLabelOnlyChange))
        assertTrue(profileBefore.hasRuntimeRelevantChanges(profilePolicyChange))
    }

    @Test
    fun policyExtraction_preservesOrderAndApplySkipsMissingGroupWhileKeepingConfigValid() {
        val source = linkedMapOf<String, Any?>(
            "proxy-groups" to listOf(
                mapOf("name" to "🚀 Proxy", "type" to "select"),
                mapOf("name" to "  ", "type" to "select"),
                mapOf("name" to "♻️ Auto", "type" to "url-test"),
                mapOf("name" to "🚀 Proxy", "type" to "select"),
                mapOf("name" to "DIRECT", "type" to "select"),
            ),
        )

        val options = source.extractMihomoAppRoutePolicyOptions()
        assertEquals(listOf("🚀 Proxy", "♻️ Auto", "DIRECT"), options.policyGroups)
        assertEquals(listOf("DIRECT", "REJECT"), options.builtInTargets)
        assertEquals(listOf("DIRECT", "REJECT", "🚀 Proxy", "♻️ Auto"), options.allTargets)
        assertEquals(setOf("DIRECT", "REJECT", "🚀 Proxy", "♻️ Auto"), options.allTargetSet)

        // When only app routes are invalid and no rules existed, original config stays untouched (no rules key added),
        // while diagnostics still surfaces the missing policy group.
        val allMissing = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(id = 1, packageName = "com.stale.app", targetPolicy = "RemovedGroup"),
            ),
        )
        val untouched = source.applyMihomoRuleOverride(allMissing)
        assertSame(source, untouched.config)
        assertFalse("rules" in untouched.config)
        assertEquals(setOf(1), untouched.diagnostics.appRouteResult.missingPolicyEntryIds)

        // Mix of valid and missing-group app routes emits only valid rule and reports missing diagnostic.
        val mixed = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(id = 1, packageName = "com.stale.app", targetPolicy = "RemovedGroup"),
                AppRouteEntry(id = 2, packageName = "com.good.app", targetPolicy = "🚀 Proxy"),
            ),
        )
        val applied = source.applyMihomoRuleOverride(mixed)
        assertEquals(listOf("PROCESS-NAME,com.good.app,🚀 Proxy"), applied.config["rules"])
        assertEquals(setOf(2), applied.diagnostics.appRouteResult.activeEntryIds)
        assertEquals(setOf(1), applied.diagnostics.appRouteResult.missingPolicyEntryIds)
    }

    @Test
    fun compileMihomoProfile_resolvesScriptAddedPolicyGroupsBeforeRuleOverride() {
        val sourceYaml = """
            proxy-groups:
              - name: BaseGroup
                type: select
                proxies:
                  - DIRECT
            rules:
              - MATCH,BaseGroup
        """.trimIndent()
        val source = requireNotNull(sourceYaml.loadMihomoProfileObject())
        val script = MihomoOverrideScriptState(
            id = 7,
            name = "AddScriptGroup",
            content = "const main = (config) => config",
        )
        val profile = MihomoProfileState(
            id = 1,
            name = "Test",
            overrideScriptId = 7,
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.script.app", targetPolicy = "ScriptGroup"),
                    AppRouteEntry(id = 2, packageName = "com.missing.app", targetPolicy = "NoSuchGroup"),
                ),
            ),
        )
        val fakeEngine = MihomoProfileScriptEngine { evaluatedJs ->
            // Simulate a script that adds ScriptGroup and keeps incoming rules intact.
            val hasAppRule = evaluatedJs.contains("PROCESS-NAME,com.script.app,ScriptGroup")
            val rulesJson = if (hasAppRule) {
                """["PROCESS-NAME,com.script.app,ScriptGroup","MATCH,BaseGroup"]"""
            } else {
                """["MATCH,BaseGroup"]"""
            }
            """{"proxy-groups":[{"name":"BaseGroup","type":"select"},{"name":"ScriptGroup","type":"select"}],"rules":$rulesJson}"""
        }

        val compilation = source.compileMihomoProfile(
            appState = AppState(
                mihomoProfiles = listOf(profile),
                mihomoOverrideScripts = listOf(script),
                enableLocalDns = false,
            ),
            profile = profile,
            runMode = RunModeVpnService,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = false,
            controllerSocketPath = null,
            scriptEngine = fakeEngine,
        )

        assertEquals(
            listOf("PROCESS-NAME,com.script.app,ScriptGroup", "MATCH,BaseGroup"),
            compilation.scriptInput["rules"],
        )
        assertEquals(setOf(1), compilation.ruleDiagnostics.appRouteResult.activeEntryIds)
        assertEquals(setOf(2), compilation.ruleDiagnostics.appRouteResult.missingPolicyEntryIds)
        val finalObj = requireNotNull(compilation.finalYaml.loadMihomoProfileObject())
        assertEquals(
            listOf("PROCESS-NAME,com.script.app,ScriptGroup", "MATCH,BaseGroup"),
            finalObj["rules"],
        )

        // Script failure during policy resolution falls back to source groups without crashing.
        val failingEngine = MihomoProfileScriptEngine { error("boom") }
        val fallbackOptions = resolveMihomoAppRoutePolicyOptionsBlocking(
            source = source,
            profile = profile,
            scripts = listOf(script),
            scriptEngine = failingEngine,
        )
        assertEquals(listOf("BaseGroup"), fallbackOptions.policyGroups)
    }

    @Test
    fun debugMihomoProfileScriptOverride_resolvesScriptAddedPolicyGroupsForAppRoutes() {
        val rawYaml = """
            proxy-groups:
              - name: BaseGroup
                type: select
                proxies:
                  - DIRECT
            rules:
              - MATCH,BaseGroup
        """.trimIndent()
        val ruleOverride = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(id = 1, packageName = "com.debug.app", targetPolicy = "DebugGroup"),
            ),
        )
        val fakeDebugEngine = MihomoProfileScriptDebugEngine { _, configJson ->
            val hasAppRule = configJson.contains("PROCESS-NAME,com.debug.app,DebugGroup")
            val rulesJson = if (hasAppRule) {
                """["PROCESS-NAME,com.debug.app,DebugGroup","MATCH,BaseGroup"]"""
            } else {
                """["MATCH,BaseGroup"]"""
            }
            """{"logs":[],"config":{"proxy-groups":[{"name":"BaseGroup","type":"select"},{"name":"DebugGroup","type":"select"}],"rules":$rulesJson}}"""
        }

        val debugResult = debugMihomoProfileScriptOverride(
            rawProfileContent = rawYaml,
            scriptContent = "const main = (config) => config",
            ruleOverride = ruleOverride,
            managedStage = { it },
            engine = fakeDebugEngine,
        )

        assertTrue(debugResult.success)
        val outputObj = requireNotNull(debugResult.outputYaml?.loadMihomoProfileObject())
        assertEquals(
            listOf("PROCESS-NAME,com.debug.app,DebugGroup", "MATCH,BaseGroup"),
            outputObj["rules"],
        )
    }

    @Test
    fun evaluateAppRouteAvailability_handlesRawModeUnsupportedRunModeAndWarnings() {
        val noRootTun = CoreCapabilities(rootTun = false)
        val withRootTun = CoreCapabilities(rootTun = true)

        // Healthy default VPN + Rule mode + strict find-process-mode.
        val healthy = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertTrue(healthy.enabled)
        assertNull(healthy.unavailableReason)
        assertTrue(healthy.warnings.isEmpty())

        // Raw config mode disables App Routing even if core supports runMode.
        val rawUnavailable = evaluateAppRouteAvailability(
            rawMode = true,
            runMode = RunModeVpnService,
            coreCapabilities = withRootTun,
            findProcessMode = MihomoFindProcessModeOff,
            routingMode = MihomoModeGlobal,
        )
        assertFalse(rawUnavailable.enabled)
        assertEquals(AppRouteUnavailableReason.RawConfigMode, rawUnavailable.unavailableReason)
        assertTrue(rawUnavailable.warnings.isEmpty())

        // Unsupported runMode (e.g., Root TUN on core without rootTun capability).
        val unsupportedMode = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeTun,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertFalse(unsupportedMode.enabled)
        assertEquals(AppRouteUnavailableReason.CoreRunModeUnsupported, unsupportedMode.unavailableReason)

        // Supported Root TUN when core capability is present.
        val supportedTun = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeTun,
            coreCapabilities = withRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertTrue(supportedTun.enabled)
        assertTrue(supportedTun.warnings.isEmpty())

        // Global find-process-mode = off emits FindProcessModeOff warning.
        val globalFindProcessOff = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeOff,
            routingMode = MihomoModeRule,
        )
        assertTrue(globalFindProcessOff.enabled)
        assertEquals(listOf(AppRouteRuntimeWarning.FindProcessModeOff), globalFindProcessOff.warnings)

        // Follow-profile find-process-mode checks profile YAML value.
        val followProfileOff = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeTproxy,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeFollowProfile,
            routingMode = MihomoModeRule,
            profileFindProcessModeOff = true,
        )
        assertTrue(followProfileOff.enabled)
        assertEquals(listOf(AppRouteRuntimeWarning.FindProcessModeOff), followProfileOff.warnings)

        val followProfileDefault = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeTproxy,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeFollowProfile,
            routingMode = MihomoModeRule,
            profileFindProcessModeOff = false,
        )
        assertTrue(followProfileDefault.enabled)
        assertTrue(followProfileDefault.warnings.isEmpty())

        // Non-rule routing modes (Global & Direct) emit NonRuleRoutingMode warning (and combine with FindProcessModeOff).
        val globalAndOff = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeOff,
            routingMode = MihomoModeGlobal,
        )
        assertTrue(globalAndOff.enabled)
        assertEquals(
            listOf(AppRouteRuntimeWarning.FindProcessModeOff, AppRouteRuntimeWarning.NonRuleRoutingMode),
            globalAndOff.warnings,
        )

        val directMode = evaluateAppRouteAvailability(
            rawMode = false,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeDirect,
        )
        assertTrue(directMode.enabled)
        assertEquals(listOf(AppRouteRuntimeWarning.NonRuleRoutingMode), directMode.warnings)

        // YAML find-process-mode detection.
        assertTrue(mapOf<String, Any?>("find-process-mode" to " OFF ").isProfileFindProcessModeOff())
        assertFalse(mapOf<String, Any?>("find-process-mode" to "strict").isProfileFindProcessModeOff())
        assertFalse(emptyMap<String, Any?>().isProfileFindProcessModeOff())
    }

    @Test
    fun appRouteListHelpers_findEnabledDuplicateAndMutateOrderCleanly() {
        var state = MihomoRuleOverrideState()
        state = state.addAppRoute(
            packageName = " com.example.one ",
            appLabel = " One ",
            targetPolicy = " DIRECT ",
            remark = " first ",
        )
        state = state.addAppRoute(
            packageName = "com.example.two",
            appLabel = "Two",
            targetPolicy = "REJECT",
            enabled = false,
        )
        state = state.addAppRoute(
            packageName = "com.example.three",
            appLabel = "Three",
            targetPolicy = "Proxy",
        )

        assertEquals(listOf(1, 2, 3), state.appRoutes.map(AppRouteEntry::id))
        assertEquals("com.example.one", state.appRoutes[0].packageName)

        // Case-insensitive enabled duplicate lookup ignores disabled entries and excludeEntryId.
        assertEquals(1, state.appRoutes.findEnabledAppRouteByPackage("COM.EXAMPLE.ONE")?.id)
        assertNull(state.appRoutes.findEnabledAppRouteByPackage("COM.EXAMPLE.ONE", excludeEntryId = 1))
        assertNull(state.appRoutes.findEnabledAppRouteByPackage("com.example.two"))

        // Reorder and shift.
        state = state.moveAppRoute(id = 3, targetId = 1)
        assertEquals(listOf(3, 1, 2), state.appRoutes.map(AppRouteEntry::id))

        state = state.shiftAppRoute(id = 3, delta = 1)
        assertEquals(listOf(1, 3, 2), state.appRoutes.map(AppRouteEntry::id))

        // Update and delete.
        state = state.updateAppRoute(state.appRoutes.first { it.id == 3 }.copy(targetPolicy = "DIRECT"))
        assertEquals("DIRECT", state.appRoutes.first { it.id == 3 }.targetPolicy)

        state = state.deleteAppRoute(id = 2)
        assertEquals(listOf(1, 3), state.appRoutes.map(AppRouteEntry::id))
    }

    @Test
    fun profileDisplayReducer_separatesAppRoutesAndManualRuleOverridesAndZeroesInRawMode() {
        val override = MihomoRuleOverrideState(
            enabled = false,
            prependRules = listOf(MihomoOverrideRuleState(id = 1, rawRule = "DOMAIN,a.com,DIRECT")),
            appRoutes = listOf(
                AppRouteEntry(id = 2, packageName = "com.example.one", targetPolicy = "DIRECT"),
                AppRouteEntry(id = 3, packageName = "com.example.two", targetPolicy = "REJECT", enabled = false),
            ),
        )
        val profileOnlyAppRoutes = MihomoProfileState(
            id = 1,
            name = "Normal",
            ruleOverride = override,
        )
        val displayOnlyAppRoutes = reduceMihomoProfileDisplay(profileOnlyAppRoutes)
        assertEquals(1, displayOnlyAppRoutes.appRouteEntryCount)
        assertEquals(0, displayOnlyAppRoutes.ruleOverrideEntryCount)

        val profileBothEnabled = profileOnlyAppRoutes.copy(
            ruleOverride = override.copy(enabled = true),
        )
        val displayBoth = reduceMihomoProfileDisplay(profileBothEnabled)
        assertEquals(1, displayBoth.appRouteEntryCount)
        assertEquals(1, displayBoth.ruleOverrideEntryCount)

        val rawProfile = profileBothEnabled.copy(disableOverrides = true)
        val displayRaw = reduceMihomoProfileDisplay(rawProfile)
        assertEquals(0, displayRaw.appRouteEntryCount)
        assertEquals(0, displayRaw.ruleOverrideEntryCount)
    }

    @Test
    fun subscriptionUpdate_preservesAppRoutesAndSkipsRemovedPolicyGroupSafely() {
        val appRoutes = listOf(
            AppRouteEntry(
                id = 1,
                packageName = "com.example.jp",
                appLabel = "JP App",
                targetPolicy = "JP",
                enabled = true,
                remark = "route via JP",
            ),
            AppRouteEntry(
                id = 2,
                packageName = "com.example.us",
                appLabel = "US App",
                targetPolicy = "US",
                enabled = true,
                remark = "route via US",
            ),
            AppRouteEntry(
                id = 3,
                packageName = "com.example.paused",
                appLabel = "Paused App",
                targetPolicy = "DIRECT",
                enabled = false,
            ),
        )
        val profileBefore = MihomoProfileState(
            id = 1,
            name = "Sub",
            type = MihomoProfileType.Url,
            url = "https://example.com/sub.yaml",
            contentPath = "profiles/1/old.yaml",
            contentSha256 = "sha-old",
            contentSizeBytes = 128L,
            ruleOverride = MihomoRuleOverrideState(enabled = false, appRoutes = appRoutes),
            lastUpdatedAtMillis = 1_000L,
            syncFailed = true,
        )
        val stateBefore = AppState(
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(profileBefore),
        )
        val newSubInfo = MihomoSubscriptionInfo(
            uploadBytes = 1024L,
            downloadBytes = 2048L,
            totalBytes = 10_000L,
            expireAtSeconds = 1_800_000_000L,
        )
        val update = MihomoProfileSubscriptionUpdate(
            profileId = 1,
            sourceIdentity = profileBefore.subscriptionFetchIdentity(),
            contentRef = MihomoProfileContentRef(
                path = "profiles/1/new.yaml",
                sha256 = "sha-new",
                sizeBytes = 256L,
            ),
            subscriptionInfo = newSubInfo,
        )

        val stateAfter = stateBefore.withUpdatedMihomoProfiles(
            updates = listOf(update),
            updatedAtMillis = 2_000L,
            requireScheduled = false,
        )
        val profileAfter = requireNotNull(stateAfter.selectedMihomoProfileOrNull())

        // Metadata and content ref update cleanly while ruleOverride.appRoutes stays untouched.
        assertEquals("profiles/1/new.yaml", profileAfter.contentPath)
        assertEquals("sha-new", profileAfter.contentSha256)
        assertEquals(256L, profileAfter.contentSizeBytes)
        assertEquals(newSubInfo, profileAfter.subscriptionInfo)
        assertEquals(2_000L, profileAfter.lastUpdatedAtMillis)
        assertFalse(profileAfter.syncFailed)
        assertEquals(appRoutes, profileAfter.ruleOverride.appRoutes)
        assertTrue(profileBefore.hasRuntimeRelevantChanges(profileAfter))

        // Updated subscription YAML removes policy group "JP" while keeping "US".
        val updatedYaml = """
            proxy-groups:
              - name: US
                type: select
                proxies:
                  - DIRECT
            rules:
              - DOMAIN-SUFFIX,example.com,US
              - MATCH,DIRECT
        """.trimIndent()
        val updatedSource = requireNotNull(updatedYaml.loadMihomoProfileObject())
        val compilation = updatedSource.compileMihomoProfile(
            appState = stateAfter.copy(enableLocalDns = false),
            profile = profileAfter,
            runMode = RunModeVpnService,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = false,
            controllerSocketPath = null,
        )

        assertEquals(setOf(2), compilation.ruleDiagnostics.appRouteResult.activeEntryIds)
        assertEquals(setOf(1), compilation.ruleDiagnostics.appRouteResult.missingPolicyEntryIds)
        assertEquals(
            AppRouteInvalidReason.MissingPolicyGroup,
            compilation.ruleDiagnostics.appRouteResult.diagnosticsByEntryId[1]?.reason,
        )
        val finalObj = requireNotNull(compilation.finalYaml.loadMihomoProfileObject())
        assertEquals(
            listOf(
                "PROCESS-NAME,com.example.us,US",
                "DOMAIN-SUFFIX,example.com,US",
                "MATCH,DIRECT",
            ),
            finalObj["rules"],
        )
    }

    @Test
    fun profileSwitch_andNonSelectedEdit_isolateStateAndDetectAllRuntimeMutations() {
        val routesA = listOf(
            AppRouteEntry(id = 1, packageName = "com.alpha.one", appLabel = "Alpha 1", targetPolicy = "DIRECT", enabled = true),
            AppRouteEntry(id = 2, packageName = "com.alpha.two", appLabel = "Alpha 2", targetPolicy = "Proxy", enabled = false),
        )
        val routesB = listOf(
            AppRouteEntry(id = 1, packageName = "com.beta.one", appLabel = "Beta 1", targetPolicy = "REJECT", enabled = true),
        )
        val profileA = MihomoProfileState(
            id = 1,
            name = "Profile A",
            ruleOverride = MihomoRuleOverrideState(enabled = false, appRoutes = routesA),
        )
        val profileB = MihomoProfileState(
            id = 2,
            name = "Profile B",
            ruleOverride = MihomoRuleOverrideState(enabled = false, appRoutes = routesB),
        )
        var state = AppState(
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(profileA, profileB),
        )
        val updateAppState: ((AppState) -> AppState) -> Unit = { transform -> state = transform(state) }

        // Editing non-selected Profile B must not alter Profile A or trigger selected-profile hot reload.
        val selectedPairBefore = state.selectedMihomoProfileId to state.selectedMihomoProfileOrNull()
        saveMihomoProfileRuleOverride(
            updateAppState = updateAppState,
            profileId = 2,
            ruleOverride = profileB.ruleOverride.addAppRoute(
                packageName = "com.beta.two",
                appLabel = "Beta 2",
                targetPolicy = "DIRECT",
            ),
        )
        val selectedPairAfterNonSelectedEdit = state.selectedMihomoProfileId to state.selectedMihomoProfileOrNull()
        assertEquals(selectedPairBefore, selectedPairAfterNonSelectedEdit)
        assertEquals(routesA, state.mihomoProfiles.first { it.id == 1 }.ruleOverride.appRoutes)
        assertEquals(2, state.mihomoProfiles.first { it.id == 2 }.ruleOverride.appRoutes.size)

        // Switch Profile A -> Profile B -> Profile A: zero cross-contamination.
        state = state.copy(selectedMihomoProfileId = 2)
        assertEquals(listOf("com.beta.one", "com.beta.two"), state.selectedMihomoProfileOrNull()?.ruleOverride?.appRoutes?.map(AppRouteEntry::packageName))
        state = state.copy(selectedMihomoProfileId = 1)
        assertEquals(routesA, state.selectedMihomoProfileOrNull()?.ruleOverride?.appRoutes)
        assertEquals(listOf(true, false), state.selectedMihomoProfileOrNull()?.ruleOverride?.appRoutes?.map(AppRouteEntry::enabled))

        // Verify hasRuntimeRelevantChanges for add, delete, edit, toggle, reorder, and ignored edits.
        val base = MihomoProfileState(
            id = 1,
            name = "Base",
            ruleOverride = MihomoRuleOverrideState(
                enabled = false,
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.first.app", appLabel = "First", targetPolicy = "DIRECT", enabled = true),
                    AppRouteEntry(id = 2, packageName = "com.second.app", appLabel = "Second", targetPolicy = "Proxy", enabled = true),
                    AppRouteEntry(id = 3, packageName = "com.disabled.app", appLabel = "Disabled", targetPolicy = "REJECT", enabled = false),
                ),
            ),
        )
        val addedEnabled = base.copy(
            ruleOverride = base.ruleOverride.addAppRoute("com.third.app", "Third", "REJECT", enabled = true),
        )
        val deletedEnabled = base.copy(
            ruleOverride = base.ruleOverride.deleteAppRoute(1),
        )
        val editedPolicy = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[0].copy(targetPolicy = "Proxy")),
        )
        val editedPackage = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[0].copy(packageName = "com.renamed.app")),
        )
        val toggledOff = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[0].copy(enabled = false)),
        )
        val toggledOn = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[2].copy(enabled = true)),
        )
        val reorderedDrag = base.copy(
            ruleOverride = base.ruleOverride.moveAppRoute(id = 2, targetId = 1),
        )
        val reorderedShift = base.copy(
            ruleOverride = base.ruleOverride.shiftAppRoute(id = 1, delta = 1),
        )

        assertTrue("Add enabled must trigger reload", base.hasRuntimeRelevantChanges(addedEnabled))
        assertTrue("Delete enabled must trigger reload", base.hasRuntimeRelevantChanges(deletedEnabled))
        assertTrue("Edit targetPolicy must trigger reload", base.hasRuntimeRelevantChanges(editedPolicy))
        assertTrue("Edit packageName must trigger reload", base.hasRuntimeRelevantChanges(editedPackage))
        assertTrue("Toggle off must trigger reload", base.hasRuntimeRelevantChanges(toggledOff))
        assertTrue("Toggle on must trigger reload", base.hasRuntimeRelevantChanges(toggledOn))
        assertTrue("Drag reorder of enabled entries must trigger reload", base.hasRuntimeRelevantChanges(reorderedDrag))
        assertTrue("Shift reorder of enabled entries must trigger reload", base.hasRuntimeRelevantChanges(reorderedShift))

        // Ignored edits: remark-only, label-only, disabled-only add/edit/delete/reorder.
        val remarkOnly = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[0].copy(remark = "updated note")),
        )
        val labelOnly = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[0].copy(appLabel = "Renamed Label")),
        )
        val addedDisabled = base.copy(
            ruleOverride = base.ruleOverride.addAppRoute("com.fourth.app", "Fourth", "DIRECT", enabled = false),
        )
        val editedDisabled = base.copy(
            ruleOverride = base.ruleOverride.updateAppRoute(base.ruleOverride.appRoutes[2].copy(targetPolicy = "DIRECT")),
        )
        val deletedDisabled = base.copy(
            ruleOverride = base.ruleOverride.deleteAppRoute(3),
        )
        val reorderedDisabledOnly = base.copy(
            ruleOverride = base.ruleOverride.moveAppRoute(id = 3, targetId = 1),
        )

        assertFalse("Remark edit must not trigger reload", base.hasRuntimeRelevantChanges(remarkOnly))
        assertFalse("Label edit must not trigger reload", base.hasRuntimeRelevantChanges(labelOnly))
        assertFalse("Adding disabled entry must not trigger reload", base.hasRuntimeRelevantChanges(addedDisabled))
        assertFalse("Editing disabled entry must not trigger reload", base.hasRuntimeRelevantChanges(editedDisabled))
        assertFalse("Deleting disabled entry must not trigger reload", base.hasRuntimeRelevantChanges(deletedDisabled))
        assertFalse("Moving disabled entry past enabled entries must not trigger reload", base.hasRuntimeRelevantChanges(reorderedDisabledOnly))
    }

    @Test
    fun overrideScript_manualPrependRules_andAppRoutes_coexistInExactOrder() {
        val sourceYaml = """
            proxy-groups:
              - name: Proxy
                type: select
                proxies:
                  - DIRECT
            rules:
              - DOMAIN,source.example,Proxy
              - MATCH,Proxy
        """.trimIndent()
        val source = requireNotNull(sourceYaml.loadMihomoProfileObject())
        val script = MihomoOverrideScriptState(
            id = 9,
            name = "CoexistenceScript",
            content = "const main = (config) => config",
        )
        val profile = MihomoProfileState(
            id = 1,
            name = "Coexist",
            overrideScriptId = 9,
            ruleOverride = MihomoRuleOverrideState(
                enabled = true,
                prependRules = listOf(
                    MihomoOverrideRuleState(id = 1, rawRule = "DOMAIN-SUFFIX,manual1.example,Proxy"),
                    MihomoOverrideRuleState(id = 2, rawRule = "DOMAIN-SUFFIX,manual2.example,DIRECT"),
                ),
                beforeMatchRules = listOf(
                    MihomoOverrideRuleState(id = 3, rawRule = "GEOIP,CN,DIRECT"),
                ),
                appRoutes = listOf(
                    AppRouteEntry(id = 4, packageName = "com.app.one", targetPolicy = "ScriptGroup", enabled = true),
                    AppRouteEntry(id = 5, packageName = "com.app.two", targetPolicy = "DIRECT", enabled = true),
                    AppRouteEntry(id = 6, packageName = "com.app.disabled", targetPolicy = "REJECT", enabled = false),
                ),
            ),
        )

        val expectedScriptInputRules = listOf(
            "PROCESS-NAME,com.app.one,ScriptGroup",
            "PROCESS-NAME,com.app.two,DIRECT",
            "DOMAIN-SUFFIX,manual1.example,Proxy",
            "DOMAIN-SUFFIX,manual2.example,DIRECT",
            "DOMAIN,source.example,Proxy",
            "GEOIP,CN,DIRECT",
            "MATCH,Proxy",
        )
        var compileInvocationSawOrderedRules = false
        val fakeEngine = MihomoProfileScriptEngine { evaluatedJs ->
            val isRealCompilePass = evaluatedJs.contains("PROCESS-NAME,com.app.one,ScriptGroup")
            if (!isRealCompilePass) {
                // Policy-resolution probe pass: expose ScriptGroup without touching rules.
                """{"proxy-groups":[{"name":"Proxy","type":"select"},{"name":"ScriptGroup","type":"select"}],"rules":["DOMAIN,source.example,Proxy","MATCH,Proxy"]}"""
            } else {
                // Verify appRoutes appear strictly before manual prependRules in script input.
                val idxAppOne = evaluatedJs.indexOf("PROCESS-NAME,com.app.one,ScriptGroup")
                val idxAppTwo = evaluatedJs.indexOf("PROCESS-NAME,com.app.two,DIRECT")
                val idxManual1 = evaluatedJs.indexOf("DOMAIN-SUFFIX,manual1.example,Proxy")
                val idxManual2 = evaluatedJs.indexOf("DOMAIN-SUFFIX,manual2.example,DIRECT")
                val idxSource = evaluatedJs.indexOf("DOMAIN,source.example,Proxy")
                val idxBeforeMatch = evaluatedJs.indexOf("GEOIP,CN,DIRECT")
                val idxMatch = evaluatedJs.indexOf("MATCH,Proxy")
                compileInvocationSawOrderedRules =
                    idxAppOne in 0 until idxAppTwo &&
                    idxAppTwo < idxManual1 &&
                    idxManual1 < idxManual2 &&
                    idxManual2 < idxSource &&
                    idxSource < idxBeforeMatch &&
                    idxBeforeMatch < idxMatch &&
                    !evaluatedJs.contains("com.app.disabled")

                // Script prepends one rule and inserts one rule before MATCH while preserving all incoming rules.
                val outputRules = listOf("DOMAIN,script-top.example,DIRECT") +
                    expectedScriptInputRules.dropLast(1) +
                    listOf("DOMAIN,script-tail.example,ScriptGroup", "MATCH,Proxy")
                val rulesJson = outputRules.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
                """{"proxy-groups":[{"name":"Proxy","type":"select"},{"name":"ScriptGroup","type":"select"}],"rules":$rulesJson}"""
            }
        }

        val compilation = source.compileMihomoProfile(
            appState = AppState(
                mihomoProfiles = listOf(profile),
                mihomoOverrideScripts = listOf(script),
                enableLocalDns = false,
            ),
            profile = profile,
            runMode = RunModeVpnService,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = false,
            controllerSocketPath = null,
            scriptEngine = fakeEngine,
        )

        assertTrue("Override script should receive appRoutes strictly before manual prependRules", compileInvocationSawOrderedRules)
        assertEquals(expectedScriptInputRules, compilation.scriptInput["rules"])
        assertEquals(setOf(4, 5), compilation.ruleDiagnostics.appRouteResult.activeEntryIds)
        assertTrue(compilation.ruleDiagnostics.appRouteResult.diagnostics.isEmpty())

        val finalObj = requireNotNull(compilation.finalYaml.loadMihomoProfileObject())
        assertEquals(
            listOf(
                "DOMAIN,script-top.example,DIRECT",
                "PROCESS-NAME,com.app.one,ScriptGroup",
                "PROCESS-NAME,com.app.two,DIRECT",
                "DOMAIN-SUFFIX,manual1.example,Proxy",
                "DOMAIN-SUFFIX,manual2.example,DIRECT",
                "DOMAIN,source.example,Proxy",
                "GEOIP,CN,DIRECT",
                "DOMAIN,script-tail.example,ScriptGroup",
                "MATCH,Proxy",
            ),
            finalObj["rules"],
        )
    }

    @Test
    fun vpnZeroRootGuard_appRoutingSourcesContainNoRootReferences() {
        val candidateRoots = listOf(
            File("src/main/kotlin"),
            File("app/src/main/kotlin"),
        )
        val kotlinRoot = candidateRoots.firstOrNull(File::isDirectory)
            ?: error("Could not locate app/src/main/kotlin from ${File(".").absolutePath}")

        val appRoutingFiles = kotlinRoot.walkTopDown()
            .filter { file -> file.isFile && file.name.startsWith("MihomoAppRouting") && file.extension == "kt" }
            .sortedBy(File::getName)
            .toList()

        assertTrue(
            "Expected MihomoAppRouting* source files, found ${appRoutingFiles.map(File::getName)}",
            appRoutingFiles.size >= 4,
        )

        val forbiddenTokens = listOf(
            "engine.root",
            "AndroidRootShell",
            "listPackages",
            "getPackagesInfo",
            "listAndroidUsers",
            "asteriskd",
        )
        val violations = mutableListOf<String>()
        appRoutingFiles.forEach { file ->
            val content = file.readText()
            forbiddenTokens.forEach { token ->
                if (content.contains(token)) {
                    violations += "${file.name} references forbidden ROOT token '$token'"
                }
            }
        }
        assertTrue("VPN zero-ROOT guard violations: $violations", violations.isEmpty())

        val pageFile = appRoutingFiles.first { it.name == "MihomoAppRoutingPage.kt" }
        assertTrue(
            "MihomoAppRoutingPage must load installed apps through non-ROOT getCurrentUserPackagesInfo",
            pageFile.readText().contains("getCurrentUserPackagesInfo"),
        )
    }

    @Test
    fun hotReloadFailureSanitization_andFeedbackState_neverLeakSecretsOrYamlSnippets() {
        // Real SnakeYAML MarkedYamlEngineException must strip YAML config snippet containing secrets.
        val invalidSecretYaml = """
            proxies:
              - name: SecretNode
                password: super-secret-password-999
                bad: [unclosed
        """.trimIndent()
        val yamlError = runCatching { invalidSecretYaml.loadMihomoProfileObject() }.exceptionOrNull()
        assertNotNull(yamlError)
        val sanitizedYamlDetail = sanitizeProfileApplyFailureDetail(yamlError)
        assertTrue(sanitizedYamlDetail.isNotBlank())
        assertFalse(sanitizedYamlDetail.contains('\n'))
        assertFalse("Must not leak YAML password snippet: $sanitizedYamlDetail", sanitizedYamlDetail.contains("super-secret-password-999"))
        assertFalse("Must not leak YAML key snippet: $sanitizedYamlDetail", sanitizedYamlDetail.contains("SecretNode"))

        // Safe core rejection reason stays clear and diagnosable.
        val coreRejected = MihomoConfigRejectedException(
            message = "rule [PROCESS-NAME,com.example.app,MissingGroup] error: Proxy [MissingGroup] not found",
            cause = IllegalStateException("HTTP 400"),
        )
        assertEquals(
            "rule [PROCESS-NAME,com.example.app,MissingGroup] error: Proxy [MissingGroup] not found",
            sanitizeProfileApplyFailureDetail(coreRejected),
        )

        // Secrets, tokens, AGE keys, and multi-line tails are redacted/stripped.
        val leakyError = IllegalStateException(
            "failed key AGE-SECRET-KEY-1QQQQQQQQQQQQQQQQQQQQQQ Bearer topsecret123 password=hunter2 uuid: 1234-5678\n" +
                "rules:\n  - PROCESS-NAME,com.private.app,SecretGroup",
        )
        val sanitizedLeaky = sanitizeProfileApplyFailureDetail(leakyError)
        assertFalse(sanitizedLeaky.contains("AGE-SECRET-KEY-1"))
        assertFalse(sanitizedLeaky.contains("topsecret123"))
        assertFalse(sanitizedLeaky.contains("hunter2"))
        assertFalse(sanitizedLeaky.contains("1234-5678"))
        assertFalse(sanitizedLeaky.contains("com.private.app"))
        assertFalse(sanitizedLeaky.contains('\n'))

        // Overlong messages are capped cleanly.
        val veryLong = IllegalStateException("x".repeat(300))
        val capped = sanitizeProfileApplyFailureDetail(veryLong)
        assertTrue(capped.length <= 160)
        assertTrue(capped.endsWith("…"))

        // ProfileApplyFeedbackState records sanitized failure, isolates profile clears, and clears on success.
        val feedback = ProfileApplyFeedbackState()
        assertNull(feedback.failure.value)
        feedback.recordFailure(profileId = 1, failure = ProfileApplyFailure.Rejected, cause = coreRejected)
        val firstNotice = requireNotNull(feedback.failure.value)
        assertEquals(1, firstNotice.profileId)
        assertEquals(ProfileApplyFailure.Rejected, firstNotice.failure)
        assertTrue(firstNotice.detail.contains("MissingGroup"))

        // Clearing a different profile keeps profile 1's notice intact.
        feedback.clear(profileId = 2)
        assertEquals(firstNotice, feedback.failure.value)

        // Recording another failure advances sequence.
        feedback.recordFailure(profileId = 1, failure = ProfileApplyFailure.NotPrepared, cause = yamlError)
        val secondNotice = requireNotNull(feedback.failure.value)
        assertNotEquals(firstNotice.sequence, secondNotice.sequence)
        assertEquals(ProfileApplyFailure.NotPrepared, secondNotice.failure)

        feedback.clear(profileId = 1)
        assertNull(feedback.failure.value)
    }

    @Test
    fun runningConfigurationApplier_coalescesRapidMutationsAndSurvivesApplyFailure() = runBlocking {
        val applierScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val updatesBusy = MutableStateFlow(false)
            val applyCalls = AtomicInteger(0)
            val firstFailureReported = CompletableDeferred<Throwable>()
            val secondBatchDone = CompletableDeferred<Unit>()

            val applier = RunningConfigurationApplier(
                scope = applierScope,
                updatesBusy = updatesBusy,
                apply = {
                    when (applyCalls.incrementAndGet()) {
                        1 -> throw IllegalStateException("transient hot-reload failure")
                        else -> secondBatchDone.complete(Unit)
                    }
                },
                reportFailure = { error -> firstFailureReported.complete(error) },
                settleDelay = 25.milliseconds,
            )

            // Rapid burst of mutations (add + edit + toggle + reorder) settles into one hot-reload call.
            repeat(5) { applier.request() }
            val reported = withTimeout(2_000L) { firstFailureReported.await() }
            assertEquals("transient hot-reload failure", reported.message)
            assertEquals(1, applyCalls.get())

            // A subsequent mutation after failure still triggers hot reload cleanly.
            applier.request()
            withTimeout(2_000L) { secondBatchDone.await() }
            assertEquals(2, applyCalls.get())
        } finally {
            applierScope.cancel()
        }
    }

    @Test
    fun policyGroupInfos_extractsMetadataDeduplicatesAndPreservesScriptGroups() {
        val source = linkedMapOf<String, Any?>(
            "proxy-groups" to listOf(
                mapOf(
                    "name" to " 日本策略组 ",
                    "type" to " select ",
                    "proxies" to listOf("jp-1", "jp-2", "  ", 42),
                ),
                mapOf(
                    "name" to "♻️ Auto",
                    "type" to "url-test",
                    "use" to listOf("provider-a"),
                ),
                // Duplicate group name should keep first metadata entry only.
                mapOf(
                    "name" to "日本策略组",
                    "type" to "fallback",
                    "proxies" to listOf("ignored"),
                ),
                mapOf("name" to "NoTypeGroup"),
                mapOf("name" to "   ", "type" to "select"),
            ),
        )

        val options = source.extractMihomoAppRoutePolicyOptions()
        assertEquals(listOf("日本策略组", "♻️ Auto", "NoTypeGroup"), options.policyGroups)
        assertEquals(
            listOf(
                MihomoAppRoutePolicyGroupInfo(name = "日本策略组", type = "select", proxyCount = 2),
                MihomoAppRoutePolicyGroupInfo(name = "♻️ Auto", type = "url-test", proxyCount = 0),
                MihomoAppRoutePolicyGroupInfo(name = "NoTypeGroup", type = "", proxyCount = 0),
            ),
            options.policyGroupInfos,
        )
        assertEquals("select", options.policyGroupInfoByName["日本策略组"]?.type)
        assertEquals(2, options.policyGroupInfoByName["日本策略组"]?.proxyCount)
        assertEquals("url-test", options.policyGroupInfoByName["♻️ Auto"]?.type)
        assertNull(options.policyGroupInfoByName["Missing"])

        // Script-added groups also carry extracted metadata.
        val script = MihomoOverrideScriptState(
            id = 9,
            name = "AddLoadBalance",
            content = "const main = (config) => config",
        )
        val profile = MihomoProfileState(id = 1, name = "S", overrideScriptId = 9)
        val scriptEngine = MihomoProfileScriptEngine {
            """{"proxy-groups":[{"name":"日本策略组","type":"select","proxies":["jp-1"]},{"name":"Balance","type":"load-balance","proxies":["a","b","c"]}]}"""
        }
        val scriptedOptions = resolveMihomoAppRoutePolicyOptionsBlocking(
            source = source,
            profile = profile,
            scripts = listOf(script),
            scriptEngine = scriptEngine,
        )
        assertEquals(
            MihomoAppRoutePolicyGroupInfo(name = "Balance", type = "load-balance", proxyCount = 3),
            scriptedOptions.policyGroupInfoByName["Balance"],
        )
    }

    @Test
    fun homeAppRoutingEntryReducer_coversAllProfileModesWarningsAndCounts() {
        val noRootTun = CoreCapabilities(rootTun = false)

        // No selected profile -> NoProfile, null profileId, no badge.
        val noProfile = reduceHomeAppRoutingEntryState(
            selectedProfile = null,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertNull(noProfile.profileId)
        assertEquals(HomeAppRoutingStatus.NoProfile, noProfile.status)
        assertEquals(0, noProfile.activeRuleCount)
        assertEquals(HomeAppRoutingBadge.None, noProfile.badge)

        // Raw config mode -> RawConfigMode + RawConfig error badge, activeRuleCount zeroed.
        val rawProfile = MihomoProfileState(
            id = 5,
            name = "RawSub",
            disableOverrides = true,
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.example.a", targetPolicy = "DIRECT")),
            ),
        )
        val rawState = reduceHomeAppRoutingEntryState(
            selectedProfile = rawProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertEquals(5, rawState.profileId)
        assertEquals(HomeAppRoutingStatus.RawConfigMode, rawState.status)
        assertEquals(0, rawState.activeRuleCount)
        assertEquals(HomeAppRoutingBadge.RawConfig, rawState.badge)

        // Managed profile with 0 enabled rules (only disabled entry) -> Empty, no badge.
        val emptyProfile = MihomoProfileState(
            id = 6,
            name = "MySub",
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.example.off", targetPolicy = "DIRECT", enabled = false),
                ),
            ),
        )
        val emptyState = reduceHomeAppRoutingEntryState(
            selectedProfile = emptyProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertEquals(6, emptyState.profileId)
        assertEquals("MySub", emptyState.profileName)
        assertEquals(HomeAppRoutingStatus.Empty, emptyState.status)
        assertEquals(0, emptyState.activeRuleCount)
        assertEquals(HomeAppRoutingBadge.None, emptyState.badge)

        // Managed profile with 2 enabled rules (and 1 disabled) -> Active + ActiveCount badge.
        val activeProfile = emptyProfile.copy(
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.example.one", targetPolicy = "DIRECT", enabled = true),
                    AppRouteEntry(id = 2, packageName = "com.example.two", targetPolicy = "Proxy", enabled = true),
                    AppRouteEntry(id = 3, packageName = "com.example.off", targetPolicy = "REJECT", enabled = false),
                ),
            ),
        )
        val activeState = reduceHomeAppRoutingEntryState(
            selectedProfile = activeProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertEquals(HomeAppRoutingStatus.Active, activeState.status)
        assertEquals(2, activeState.activeRuleCount)
        assertEquals(HomeAppRoutingBadge.ActiveCount, activeState.badge)

        // Global find-process-mode = off -> FindProcessModeOff warning badge even when active rules exist.
        val processOffState = reduceHomeAppRoutingEntryState(
            selectedProfile = activeProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeOff,
            routingMode = MihomoModeRule,
        )
        assertEquals(HomeAppRoutingStatus.Active, processOffState.status)
        assertEquals(2, processOffState.activeRuleCount)
        assertEquals(HomeAppRoutingBadge.FindProcessModeOff, processOffState.badge)

        // Profile find-process-mode = off under FollowProfile -> FindProcessModeOff warning badge.
        val profileProcessOffState = reduceHomeAppRoutingEntryState(
            selectedProfile = emptyProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeFollowProfile,
            routingMode = MihomoModeRule,
            profileFindProcessModeOff = true,
        )
        assertEquals(HomeAppRoutingBadge.FindProcessModeOff, profileProcessOffState.badge)

        // Non-rule mode shows NonRuleMode warning only when active rules exist.
        val nonRuleActive = reduceHomeAppRoutingEntryState(
            selectedProfile = activeProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeGlobal,
        )
        assertEquals(HomeAppRoutingBadge.NonRuleMode, nonRuleActive.badge)

        val nonRuleEmpty = reduceHomeAppRoutingEntryState(
            selectedProfile = emptyProfile,
            runMode = RunModeVpnService,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeDirect,
        )
        assertEquals(HomeAppRoutingBadge.None, nonRuleEmpty.badge)

        // Unsupported runMode -> Unavailable badge.
        val unsupportedRunMode = reduceHomeAppRoutingEntryState(
            selectedProfile = activeProfile,
            runMode = RunModeTun,
            coreCapabilities = noRootTun,
            findProcessMode = MihomoFindProcessModeStrict,
            routingMode = MihomoModeRule,
        )
        assertEquals(HomeAppRoutingBadge.Unavailable, unsupportedRunMode.badge)
    }

    @Test
    fun proxyAppRoutingActionLayout_adaptsCleanlyAcrossPhoneWidthsAndFontScales() {
        // 1080p @ 420dpi (411dp): full tonal pill in both ZH and EN, with or without providers.
        assertFalse(shouldUseCompactProxyAppRoutingAction(411f, 1.0f, hasProviders = false, labelLength = 15))
        assertFalse(shouldUseCompactProxyAppRoutingAction(411f, 1.0f, hasProviders = true, labelLength = 15))
        assertFalse(shouldUseCompactProxyAppRoutingAction(411f, 1.0f, hasProviders = true, labelLength = 8))

        // 1080p @ 480dpi (360dp): ZH fits with providers, EN fits without providers, EN collapses with providers.
        assertFalse(shouldUseCompactProxyAppRoutingAction(360f, 1.0f, hasProviders = true, labelLength = 8))
        assertFalse(shouldUseCompactProxyAppRoutingAction(360f, 1.0f, hasProviders = false, labelLength = 15))
        assertTrue(shouldUseCompactProxyAppRoutingAction(360f, 1.0f, hasProviders = true, labelLength = 15))

        // Large accessibility font scale collapses to compact icon button to prevent title truncation.
        assertTrue(shouldUseCompactProxyAppRoutingAction(411f, 1.3f, hasProviders = false, labelLength = 4))
    }

    @Test
    fun observeProxyRunningForFeedbackReset_clearsStaleFailureWhenRootServiceStops() = runBlocking {
        val states = MutableStateFlow(AppState(proxyRunning = true, runMode = RunModeTproxy))
        val feedback = ProfileApplyFeedbackState()
        feedback.recordFailure(
            profileId = 1,
            failure = ProfileApplyFailure.Rejected,
            cause = IllegalStateException("stale root failure"),
        )
        assertNotNull(feedback.failure.value)

        val observerJob = launch(Dispatchers.Default) {
            observeProxyRunningForFeedbackReset(states, feedback)
        }
        try {
            // While proxy stays running, failure notice remains visible.
            states.value = states.value.copy(mihomoMode = MihomoModeGlobal)
            assertNotNull(feedback.failure.value)

            // Transitioning proxyRunning -> false (e.g., ROOT stop) clears the stale failure banner.
            states.value = states.value.copy(proxyRunning = false)
            withTimeout(2_000L) {
                feedback.failure.first { notice -> notice == null }
            }
            assertNull(feedback.failure.value)

            // Restarting proxyRunning -> true must not restore any stale notice.
            states.value = states.value.copy(proxyRunning = true)
            assertNull(feedback.failure.value)
        } finally {
            observerJob.cancel()
        }
    }

    @Test
    fun crossProfileDirectProxyNodeMerge_routesAppToExternalNodeWithoutAlteringActiveProfile() {
        val usYaml = """
            proxies:
              - name: US-LA
                type: vless
                server: us.example.com
                port: 443
                uuid: 11111111-1111-1111-1111-111111111111
            proxy-groups:
              - name: US-Group
                type: select
                proxies:
                  - US-LA
                  - DIRECT
            rules:
              - DOMAIN-SUFFIX,openai.com,US-Group
              - MATCH,US-Group
        """.trimIndent()
        val jpYaml = """
            proxies:
              - name: JP-Tokyo
                type: trojan
                server: jp.example.com
                port: 443
                password: jp-password
        """.trimIndent()

        val usSource = requireNotNull(usYaml.loadMihomoProfileObject())
        val jpSource = requireNotNull(jpYaml.loadMihomoProfileObject())

        val usProfile = MihomoProfileState(
            id = 1,
            name = "美国配置",
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(
                        id = 1,
                        packageName = "com.bybit.app",
                        appLabel = "Bybit",
                        targetPolicy = "JP-Tokyo",
                        targetProfileId = 2,
                        targetProfileName = "日本配置",
                    ),
                ),
            ),
        )
        val jpProfile = MihomoProfileState(id = 2, name = "日本配置")

        val compilation = usSource.compileMihomoProfile(
            appState = AppState(
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(usProfile, jpProfile),
                enableLocalDns = false,
            ),
            profile = usProfile,
            runMode = RunModeVpnService,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = false,
            controllerSocketPath = null,
            externalProfileConfigs = mapOf(2 to jpSource),
        )

        assertEquals(setOf(1), compilation.ruleDiagnostics.appRouteResult.activeEntryIds)
        assertEquals(setOf(1), compilation.ruleDiagnostics.appRouteResult.crossProfileEntryIds)
        assertTrue(compilation.ruleDiagnostics.appRouteResult.diagnostics.isEmpty())

        val finalObj = requireNotNull(compilation.finalYaml.loadMihomoProfileObject())
        assertTrue(
            "Compiled YAML must have zero missing rule targets",
            finalObj.mihomoRuleReferenceIssues().isEmpty(),
        )
        assertEquals(
            listOf(
                "PROCESS-NAME,com.bybit.app,__app_route_p2_JP-Tokyo",
                "DOMAIN-SUFFIX,openai.com,US-Group",
                "MATCH,US-Group",
            ),
            finalObj["rules"],
        )

        val proxies = (finalObj["proxies"] as List<*>).filterIsInstance<Map<*, *>>()
        assertEquals(listOf("US-LA", "__app_route_p2_JP-Tokyo"), proxies.map { it["name"] })
        val mergedJp = proxies.first { it["name"] == "__app_route_p2_JP-Tokyo" }
        assertEquals("trojan", mergedJp["type"])
        assertEquals("jp.example.com", mergedJp["server"])
        assertEquals(443, mergedJp["port"])

        // US profile's own proxy-groups and source map must remain untouched.
        val groups = (finalObj["proxy-groups"] as List<*>).filterIsInstance<Map<*, *>>()
        assertEquals(1, groups.size)
        assertEquals("US-Group", groups.single()["name"])
        assertEquals(listOf("US-LA", "DIRECT"), groups.single()["proxies"])
        assertEquals(1, (usSource["proxies"] as List<*>).size)
    }

    @Test
    fun crossProfileProxyGroupMerge_handlesSubGroupsDialerProvidersCyclesAndIncludeAllIsolation() {
        val usYaml = """
            proxies:
              - name: US-Node
                type: ss
                server: us.example.com
                port: 8388
            proxy-providers:
              us_sub:
                type: http
                url: https://us.example.com/sub.yaml
                path: ./providers/sub.yaml
            proxy-groups:
              - name: US-All
                type: url-test
                include-all: true
              - name: US-Static
                type: select
                proxies:
                  - US-Node
            rules:
              - MATCH,US-All
        """.trimIndent()
        val jpYaml = """
            proxies:
              - name: JP-Entry
                type: ss
                server: jp-entry.example.com
                port: 8388
              - name: JP-Exit
                type: vless
                server: jp-exit.example.com
                port: 443
                dialer-proxy: JP-Entry
              - name: HK-Expired
                type: ss
                server: hk.example.com
                port: 8388
              - name: JP-DirectType
                type: direct
            proxy-providers:
              jp_sub:
                type: http
                url: https://jp.example.com/sub.yaml
                path: ./providers/sub.yaml
              jp_local:
                type: file
                path: ./providers/local-jp.yaml
            proxy-groups:
              - name: JP-SubGroup
                type: fallback
                proxies:
                  - JP-Exit
                  - DIRECT
                  - JP-CycleA
              - name: JP-CycleA
                type: select
                proxies:
                  - JP-SubGroup
              - name: JP-Auto
                type: url-test
                include-all: true
                filter: "JP"
                exclude-filter: "Expired"
                exclude-type: "direct"
                proxies:
                  - JP-SubGroup
        """.trimIndent()

        val usSource = requireNotNull(usYaml.loadMihomoProfileObject())
        val jpSource = requireNotNull(jpYaml.loadMihomoProfileObject())

        val override = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(
                    id = 1,
                    packageName = "com.bybit.app",
                    targetPolicy = "JP-Auto",
                    targetProfileId = 2,
                    targetProfileName = "日本配置",
                ),
            ),
        )

        val result = usSource.applyMihomoRuleOverride(
            override = override,
            currentProfileId = 1,
            externalProfileConfigs = mapOf(2 to jpSource),
        )

        assertTrue(result.diagnostics.appRouteResult.diagnostics.isEmpty())
        assertEquals(
            listOf("PROCESS-NAME,com.bybit.app,__app_route_p2_JP-Auto", "MATCH,US-All"),
            result.config["rules"],
        )
        assertTrue(result.config.mihomoRuleReferenceIssues().isEmpty())

        val proxies = (result.config["proxies"] as List<*>).filterIsInstance<Map<*, *>>()
        val proxyByName = proxies.associateBy { it["name"] as String }
        assertTrue("US-Node" in proxyByName)
        assertTrue("__app_route_p2_JP-Entry" in proxyByName)
        assertTrue("__app_route_p2_JP-Exit" in proxyByName)
        // Filtered-out proxies must not be pulled into JP-Auto.
        assertFalse("__app_route_p2_HK-Expired" in proxyByName)
        assertFalse("__app_route_p2_JP-DirectType" in proxyByName)
        // dialer-proxy on JP-Exit must be rewritten to the namespaced JP-Entry.
        assertEquals("__app_route_p2_JP-Entry", proxyByName.getValue("__app_route_p2_JP-Exit")["dialer-proxy"])

        val groups = (result.config["proxy-groups"] as List<*>).filterIsInstance<Map<*, *>>()
        val groupByName = groups.associateBy { it["name"] as String }

        // Merged JP-Auto must be hidden, have include-all* removed, and contain ONLY JP items.
        val jpAuto = groupByName.getValue("__app_route_p2_JP-Auto")
        assertEquals(true, jpAuto["hidden"])
        assertFalse("include-all" in jpAuto)
        assertFalse("include-all-proxies" in jpAuto)
        assertFalse("include-all-providers" in jpAuto)
        assertEquals(
            listOf("__app_route_p2_JP-SubGroup", "__app_route_p2_JP-Entry", "__app_route_p2_JP-Exit"),
            jpAuto["proxies"],
        )
        assertEquals(
            listOf("__app_route_p2_jp_sub", "__app_route_p2_jp_local"),
            jpAuto["use"],
        )

        // Sub-group & cycle group merged safely without infinite recursion.
        val jpSub = groupByName.getValue("__app_route_p2_JP-SubGroup")
        assertEquals(true, jpSub["hidden"])
        assertEquals(
            listOf("__app_route_p2_JP-Exit", "DIRECT", "__app_route_p2_JP-CycleA"),
            jpSub["proxies"],
        )
        val jpCycle = groupByName.getValue("__app_route_p2_JP-CycleA")
        assertEquals(listOf("__app_route_p2_JP-SubGroup"), jpCycle["proxies"])

        // Providers merged with rewritten non-colliding http path and preserved file path.
        val providers = result.config["proxy-providers"] as Map<*, *>
        val usSubProv = providers["us_sub"] as Map<*, *>
        val jpSubProv = providers["__app_route_p2_jp_sub"] as Map<*, *>
        val jpLocalProv = providers["__app_route_p2_jp_local"] as Map<*, *>
        assertEquals("./providers/sub.yaml", usSubProv["path"])
        assertEquals("./providers/app_route_p2_jp_sub.yaml", jpSubProv["path"])
        assertEquals("./providers/local-jp.yaml", jpLocalProv["path"])

        // Bidirectional isolation: US-All must NOT sweep in merged JP proxies or JP providers!
        val usAll = groupByName.getValue("US-All")
        assertFalse("include-all" in usAll)
        assertEquals(true, usAll["include-all-proxies"])
        assertEquals(CrossProfileAppRouteExcludeRegex, usAll["exclude-filter"])
        assertEquals(listOf("us_sub"), usAll["use"])

        // Non-include-all existing US group stays completely untouched.
        val usStatic = groupByName.getValue("US-Static")
        assertEquals(listOf("US-Node"), usStatic["proxies"])
        assertFalse("exclude-filter" in usStatic)
    }

    @Test
    fun crossProfileMerge_preventsNameCollisionsAndDeduplicatesSharedExternalTargets() {
        val usSource = linkedMapOf<String, Any?>(
            "proxies" to listOf(
                mapOf("name" to "Node1", "type" to "ss", "server" to "us.example.com", "port" to 1080),
                mapOf("name" to "__app_route_p2_Node1", "type" to "ss", "server" to "reserved.example.com", "port" to 1081),
            ),
            "proxy-groups" to listOf(
                mapOf("name" to "PROXY", "type" to "select", "proxies" to listOf("Node1")),
            ),
            "rules" to listOf("MATCH,PROXY"),
        )
        val jpSource = linkedMapOf<String, Any?>(
            "proxies" to listOf(
                mapOf("name" to "Node1", "type" to "trojan", "server" to "jp.example.com", "port" to 443),
            ),
            "proxy-groups" to listOf(
                mapOf("name" to "PROXY", "type" to "select", "proxies" to listOf("Node1")),
            ),
        )

        val override = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(id = 1, packageName = "com.app.one", targetPolicy = "Node1", targetProfileId = 2),
                AppRouteEntry(id = 2, packageName = "com.app.two", targetPolicy = "Node1", targetProfileId = 2),
                AppRouteEntry(id = 3, packageName = "com.app.three", targetPolicy = "PROXY", targetProfileId = 2),
            ),
        )

        val applied = usSource.applyMihomoRuleOverride(
            override = override,
            currentProfileId = 1,
            externalProfileConfigs = mapOf(2 to jpSource),
        )

        assertEquals(
            listOf(
                "PROCESS-NAME,com.app.one,__app_route_p2_Node1_2",
                "PROCESS-NAME,com.app.two,__app_route_p2_Node1_2",
                "PROCESS-NAME,com.app.three,__app_route_p2_PROXY",
                "MATCH,PROXY",
            ),
            applied.config["rules"],
        )

        val proxies = (applied.config["proxies"] as List<*>).filterIsInstance<Map<*, *>>()
        // Shared JP Node1 merged only once, and existing US Node1 + __app_route_p2_Node1 remain untouched.
        assertEquals(listOf("Node1", "__app_route_p2_Node1", "__app_route_p2_Node1_2"), proxies.map { it["name"] })
        assertEquals("us.example.com", proxies[0]["server"])
        assertEquals("reserved.example.com", proxies[1]["server"])
        assertEquals("jp.example.com", proxies[2]["server"])

        val groups = (applied.config["proxy-groups"] as List<*>).filterIsInstance<Map<*, *>>()
        assertEquals(listOf("PROXY", "__app_route_p2_PROXY"), groups.map { it["name"] })
        assertEquals(listOf("Node1"), groups[0]["proxies"])
        assertEquals(listOf("__app_route_p2_Node1_2"), groups[1]["proxies"])
    }

    @Test
    fun crossProfileMerge_missingSourceProfileAndMissingTargetSkipSafelyWhileAllowingDirectCurrentProxy() {
        val usSource = linkedMapOf<String, Any?>(
            "proxies" to listOf(
                mapOf("name" to "US-DirectNode", "type" to "vless", "server" to "us.example.com", "port" to 443),
            ),
            "proxy-groups" to listOf(
                mapOf("name" to "US-Group", "type" to "select", "proxies" to listOf("US-DirectNode")),
            ),
            "rules" to listOf("MATCH,US-Group"),
        )
        val jpSource = linkedMapOf<String, Any?>(
            "proxies" to listOf(
                mapOf("name" to "JP-Valid", "type" to "ss", "server" to "jp.example.com", "port" to 443),
            ),
        )

        val override = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(
                    id = 1,
                    packageName = "com.deleted.profile",
                    targetPolicy = "JP-Valid",
                    targetProfileId = 99,
                    targetProfileName = "Deleted JP",
                ),
                AppRouteEntry(
                    id = 2,
                    packageName = "com.missing.node",
                    targetPolicy = "RemovedNode",
                    targetProfileId = 2,
                    targetProfileName = "日本配置",
                ),
                AppRouteEntry(
                    id = 3,
                    packageName = "com.current.proxy",
                    targetPolicy = "US-DirectNode",
                ),
            ),
        )

        val applied = usSource.applyMihomoRuleOverride(
            override = override,
            currentProfileId = 1,
            externalProfileConfigs = mapOf(2 to jpSource),
        )

        assertEquals(
            listOf("PROCESS-NAME,com.current.proxy,US-DirectNode", "MATCH,US-Group"),
            applied.config["rules"],
        )
        assertEquals(setOf(3), applied.diagnostics.appRouteResult.activeEntryIds)
        assertEquals(setOf(1), applied.diagnostics.appRouteResult.missingSourceProfileEntryIds)
        assertEquals(setOf(2), applied.diagnostics.appRouteResult.missingPolicyEntryIds)
        assertEquals("Deleted JP", applied.diagnostics.appRouteResult.diagnosticsByEntryId[1]?.targetProfileName)
        assertEquals(99, applied.diagnostics.appRouteResult.diagnosticsByEntryId[1]?.targetProfileId)
        assertEquals(2, applied.diagnostics.appRouteResult.diagnosticsByEntryId[2]?.targetProfileId)
        // Nothing external merged when external entries failed.
        assertEquals(1, (applied.config["proxies"] as List<*>).size)
        assertTrue(applied.config.mihomoRuleReferenceIssues().isEmpty())
    }

    @Test
    fun crossProfileTargets_surviveOverrideScriptReplacingProxyGroupsAndDebugPipeline() {
        val usYaml = """
            proxies:
              - name: US-1
                type: ss
                server: us.example.com
                port: 443
            proxy-groups:
              - name: BaseGroup
                type: select
                proxies:
                  - US-1
            rules:
              - MATCH,BaseGroup
        """.trimIndent()
        val jpSource = requireNotNull(
            """
            proxies:
              - name: JP-1
                type: trojan
                server: jp.example.com
                port: 443
            proxy-groups:
              - name: JP-Group
                type: select
                proxies:
                  - JP-1
            """.trimIndent().loadMihomoProfileObject(),
        )
        val usSource = requireNotNull(usYaml.loadMihomoProfileObject())
        val script = MihomoOverrideScriptState(id = 5, name = "ReplaceGroups", content = "const main = (c) => c")
        val profile = MihomoProfileState(
            id = 1,
            name = "US",
            overrideScriptId = 5,
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(
                        id = 1,
                        packageName = "com.bybit.app",
                        targetPolicy = "JP-Group",
                        targetProfileId = 2,
                        targetProfileName = "JP",
                    ),
                ),
            ),
        )

        // Simulate a common JS override script that replaces config['proxy-groups'] completely while keeping rules.
        val scriptEngine = MihomoProfileScriptEngine { evaluatedJs ->
            val rulesJson = if (evaluatedJs.contains("PROCESS-NAME,com.bybit.app,__app_route_p2_JP-Group")) {
                """["PROCESS-NAME,com.bybit.app,__app_route_p2_JP-Group","MATCH,ScriptOnly"]"""
            } else {
                """["MATCH,ScriptOnly"]"""
            }
            """{"proxies":[{"name":"US-1","type":"ss"}],"proxy-groups":[{"name":"ScriptOnly","type":"select","include-all":true}],"rules":$rulesJson}"""
        }

        val compilation = usSource.compileMihomoProfile(
            appState = AppState(
                mihomoProfiles = listOf(profile, MihomoProfileState(id = 2, name = "JP")),
                mihomoOverrideScripts = listOf(script),
                enableLocalDns = false,
            ),
            profile = profile,
            runMode = RunModeVpnService,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = false,
            controllerSocketPath = null,
            scriptEngine = scriptEngine,
            externalProfileConfigs = mapOf(2 to jpSource),
        )

        val finalObj = requireNotNull(compilation.finalYaml.loadMihomoProfileObject())
        assertTrue(finalObj.mihomoRuleReferenceIssues().isEmpty())
        val finalGroupNames = (finalObj["proxy-groups"] as List<*>).map { (it as Map<*, *>)["name"] }
        val finalProxyNames = (finalObj["proxies"] as List<*>).map { (it as Map<*, *>)["name"] }
        assertTrue("__app_route_p2_JP-Group" in finalGroupNames)
        assertTrue("__app_route_p2_JP-1" in finalProxyNames)
        val scriptOnlyGroup = (finalObj["proxy-groups"] as List<*>)
            .filterIsInstance<Map<*, *>>()
            .first { it["name"] == "ScriptOnly" }
        assertEquals(CrossProfileAppRouteExcludeRegex, scriptOnlyGroup["exclude-filter"])

        // Debug script override also forwards externalProfileConfigs cleanly.
        val debugEngine = MihomoProfileScriptDebugEngine { _, configJson ->
            assertTrue(configJson.contains("__app_route_p2_JP-Group"))
            """{"logs":[],"config":{"proxies":[{"name":"US-1","type":"ss"}],"proxy-groups":[{"name":"BaseGroup","type":"select","proxies":["US-1"]}],"rules":["PROCESS-NAME,com.bybit.app,__app_route_p2_JP-Group","MATCH,BaseGroup"]}}"""
        }
        val debugResult = debugMihomoProfileScriptOverride(
            rawProfileContent = usYaml,
            scriptContent = "const main = (c) => c",
            ruleOverride = profile.ruleOverride,
            managedStage = { it },
            engine = debugEngine,
            currentProfileId = 1,
            externalProfileConfigs = mapOf(2 to jpSource),
        )
        assertTrue(debugResult.success)
        val debugObj = requireNotNull(debugResult.outputYaml?.loadMihomoProfileObject())
        assertTrue(debugObj.mihomoRuleReferenceIssues().isEmpty())
    }

    @Test
    fun crossProfileChangeDetection_andJsonBackwardsCompatibility_andCatalogLoading() = runBlocking {
        // 1. JSON backwards compatibility: old JSON without targetProfileId/targetProfileName decodes cleanly.
        val oldAppRouteJson = """{"enabled":false,"prependRules":[],"beforeMatchRules":[],"sourceEdits":[],"matchTarget":null,"appRoutes":[{"id":1,"packageName":"com.bybit.app","appLabel":"Bybit","targetPolicy":"Auto","enabled":true,"remark":""}]}"""
        val decodedOld = MihomoRuleOverrideJson.decode(profileId = 1, payload = oldAppRouteJson)
        assertEquals(1, decodedOld.appRoutes.size)
        assertNull(decodedOld.appRoutes.single().targetProfileId)
        assertEquals("", decodedOld.appRoutes.single().targetProfileName)

        // New JSON with cross-profile fields round-trips and normalized() trims targetProfileName.
        val crossOverride = MihomoRuleOverrideState(
            appRoutes = listOf(
                AppRouteEntry(
                    id = 1,
                    packageName = " com.bybit.app ",
                    appLabel = " Bybit ",
                    targetPolicy = " Auto ",
                    targetProfileId = 2,
                    targetProfileName = " 日本配置 ",
                ),
            ),
        ).normalized()
        assertEquals("日本配置", crossOverride.appRoutes.single().targetProfileName)
        assertEquals(crossOverride, MihomoRuleOverrideJson.decode(1, MihomoRuleOverrideJson.encode(crossOverride)))

        // 2. hasRuntimeRelevantChanges detects targetProfileId change even when targetPolicy is identical!
        val currentAuto = MihomoProfileState(
            id = 1,
            name = "美国配置",
            contentSha256 = "sha-us",
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "Auto", targetProfileId = null)),
            ),
        )
        val sameProfileExplicitId = currentAuto.copy(
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "Auto", targetProfileId = 1)),
            ),
        )
        val externalProfile2Auto = currentAuto.copy(
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(
                        id = 1,
                        packageName = "com.bybit.app",
                        targetPolicy = "Auto",
                        targetProfileId = 2,
                        targetProfileName = "日本配置",
                    ),
                ),
            ),
        )
        val externalProfile2RenamedOnly = externalProfile2Auto.copy(
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(
                    AppRouteEntry(
                        id = 1,
                        packageName = "com.bybit.app",
                        targetPolicy = "Auto",
                        targetProfileId = 2,
                        targetProfileName = "日本配置(新名称)",
                    ),
                ),
            ),
        )
        val externalProfile3Auto = currentAuto.copy(
            ruleOverride = MihomoRuleOverrideState(
                appRoutes = listOf(AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "Auto", targetProfileId = 3)),
            ),
        )

        assertFalse("targetProfileId == currentProfileId behaves identically to null", currentAuto.hasRuntimeRelevantChanges(sameProfileExplicitId))
        assertTrue("Switching null -> external profile 2 with same targetPolicy must trigger reload", currentAuto.hasRuntimeRelevantChanges(externalProfile2Auto))
        assertFalse("Changing cached targetProfileName alone must not trigger reload", externalProfile2Auto.hasRuntimeRelevantChanges(externalProfile2RenamedOnly))
        assertTrue("Switching external profile 2 -> 3 with same targetPolicy must trigger reload", externalProfile2Auto.hasRuntimeRelevantChanges(externalProfile3Auto))

        // 3. SelectedMihomoProfileRuntimeSnapshot detects referenced external profile content/script/deletion changes.
        val jpBefore = MihomoProfileState(id = 2, name = "日本配置", contentSha256 = "sha-jp-1", contentSizeBytes = 100L)
        val sgUnrelated = MihomoProfileState(id = 3, name = "新加坡配置", contentSha256 = "sha-sg-1", contentSizeBytes = 100L)
        val stateBefore = AppState(
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(externalProfile2Auto, jpBefore, sgUnrelated),
        )
        assertEquals(setOf(2), externalProfile2Auto.referencedCrossProfileIds())

        val snapshotBefore = stateBefore.selectedMihomoProfileRuntimeSnapshot()
        val snapshotUnrelatedChanged = stateBefore.copy(
            mihomoProfiles = listOf(externalProfile2Auto, jpBefore, sgUnrelated.copy(contentSha256 = "sha-sg-2")),
        ).selectedMihomoProfileRuntimeSnapshot()
        val snapshotJpRenamedOnly = stateBefore.copy(
            mihomoProfiles = listOf(externalProfile2Auto, jpBefore.copy(name = "日本新名字"), sgUnrelated),
        ).selectedMihomoProfileRuntimeSnapshot()
        val snapshotJpContentUpdated = stateBefore.copy(
            mihomoProfiles = listOf(externalProfile2Auto, jpBefore.copy(contentSha256 = "sha-jp-2"), sgUnrelated),
        ).selectedMihomoProfileRuntimeSnapshot()
        val snapshotJpDeleted = stateBefore.copy(
            mihomoProfiles = listOf(externalProfile2Auto, sgUnrelated),
        ).selectedMihomoProfileRuntimeSnapshot()

        assertFalse("Unreferenced profile change must not trigger reload", snapshotBefore.hasRuntimeRelevantChanges(snapshotUnrelatedChanged))
        assertFalse("Referenced profile rename only must not trigger reload", snapshotBefore.hasRuntimeRelevantChanges(snapshotJpRenamedOnly))
        assertTrue("Referenced external profile content update must trigger reload", snapshotBefore.hasRuntimeRelevantChanges(snapshotJpContentUpdated))
        assertTrue("Deleting referenced external profile must trigger reload", snapshotBefore.hasRuntimeRelevantChanges(snapshotJpDeleted))

        // 4. Aggregated catalog loading + compileAppRoutesWithCatalog + display formatting.
        val usYaml = "proxies:\n  - name: US-1\n    type: vless\nproxy-groups:\n  - name: US-Group\n    type: select\n    proxies: [US-1]\n"
        val jpYaml = "proxies:\n  - name: JP-1\n    type: trojan\n"
        val brokenProfile = MihomoProfileState(id = 3, name = "Broken")
        val usOptions = requireNotNull(usYaml.loadMihomoProfileObject()).extractMihomoAppRoutePolicyOptions()
        assertEquals(listOf("US-Group"), usOptions.policyGroups)
        assertEquals(listOf("US-1"), usOptions.proxyNodes)

        val catalog = loadMihomoAppRouteCatalog(
            currentProfileId = 1,
            currentProfileName = "美国配置",
            currentOptions = usOptions,
            allProfiles = listOf(externalProfile2Auto, jpBefore, brokenProfile),
            overrideScripts = emptyList(),
            readProfileContent = { p ->
                when (p.id) {
                    2 -> jpYaml
                    3 -> "invalid: [unclosed"
                    else -> usYaml
                }
            },
        )
        assertEquals(3, catalog.profiles.size)
        assertTrue(catalog.currentProfile?.hasTarget("US-Group") == true)
        assertTrue(catalog.currentProfile?.hasTarget("US-1") == true)
        assertTrue(catalog.profilesById[2]?.hasTarget("JP-1") == true)
        assertEquals("trojan", catalog.profilesById[2]?.proxyNodeInfoByName?.get("JP-1")?.type)
        assertTrue(catalog.profilesById[3]?.loadFailed == true)

        val catalogCompile = compileAppRoutesWithCatalog(
            entries = listOf(
                AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "JP-1", targetProfileId = 2, targetProfileName = "日本配置"),
                AppRouteEntry(id = 2, packageName = "com.broken.app", targetPolicy = "X", targetProfileId = 3, targetProfileName = "Broken"),
                AppRouteEntry(id = 3, packageName = "com.missing.app", targetPolicy = "Ghost", targetProfileId = 2, targetProfileName = "日本配置"),
            ),
            currentProfileId = 1,
            catalog = catalog,
        )
        assertEquals(listOf("PROCESS-NAME,com.bybit.app,__app_route_p2_JP-1"), catalogCompile.rules)
        assertEquals(AppRouteInvalidReason.MissingSourceProfile, catalogCompile.diagnosticsByEntryId[2]?.reason)
        assertEquals(AppRouteInvalidReason.MissingPolicyGroup, catalogCompile.diagnosticsByEntryId[3]?.reason)

        assertEquals(
            "日本配置 · JP-1",
            formatAppRouteTargetLabel(
                entry = AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "JP-1", targetProfileId = 2, targetProfileName = "旧名"),
                currentProfileId = 1,
                profileNamesById = mapOf(1 to "美国配置", 2 to "日本配置"),
            ),
        )
        assertEquals(
            "旧名 · JP-1",
            formatAppRouteTargetLabel(
                entry = AppRouteEntry(id = 1, packageName = "com.bybit.app", targetPolicy = "JP-1", targetProfileId = 2, targetProfileName = "旧名"),
                currentProfileId = 1,
                profileNamesById = mapOf(1 to "美国配置"),
            ),
        )
    }

    @Test
    fun vpnApplicationPolicy_bypassesDirectAppRoutesAndTracksSnapshotChanges() {
        val profile = MihomoProfileState(
            id = 1,
            name = "US",
            ruleOverride = MihomoRuleOverrideState(
                enabled = true,
                appRoutes = listOf(
                    AppRouteEntry(id = 1, packageName = "com.tencent.mm", targetPolicy = "DIRECT", enabled = true),
                    AppRouteEntry(id = 2, packageName = "com.ss.android.ugc.aweme", targetPolicy = "direct", enabled = true),
                    AppRouteEntry(id = 3, packageName = "com.bybit.app", targetPolicy = "JP-Node", enabled = true),
                    AppRouteEntry(id = 4, packageName = "com.disabled.app", targetPolicy = "DIRECT", enabled = false),
                ),
            ),
        )

        // Global mode promotes to Blacklist containing enabled DIRECT app routes.
        val globalState = AppState(
            runMode = RunModeVpnService,
            mihomoMode = MihomoModeRule,
            selectedMihomoProfileId = 1,
            mihomoProfiles = listOf(profile),
            proxyAppListMode = ProxyAppListModeGlobal,
        )
        val globalPolicy = globalState.toVpnApplicationPolicy(currentUserId = 0)
        assertEquals(ProxyAppListModeBlacklist, globalPolicy.mode)
        assertEquals(listOf("com.tencent.mm", "com.ss.android.ugc.aweme"), globalPolicy.packageNames)

        // Blacklist mode merges ProxyAppList blacklist + DIRECT app routes without duplicates.
        val blacklistState = globalState.copy(
            proxyAppListMode = ProxyAppListModeBlacklist,
            proxyAppListSelectedApps = listOf("0:com.tencent.mm", "0:com.bank.app"),
        )
        val blacklistPolicy = blacklistState.toVpnApplicationPolicy(currentUserId = 0)
        assertEquals(ProxyAppListModeBlacklist, blacklistPolicy.mode)
        assertEquals(
            listOf("com.tencent.mm", "com.bank.app", "com.ss.android.ugc.aweme"),
            blacklistPolicy.packageNames,
        )

        // Whitelist mode excludes DIRECT app routes when other allowed apps remain.
        val whitelistState = globalState.copy(
            proxyAppListMode = ProxyAppListModeWhitelist,
            proxyAppListSelectedApps = listOf("0:com.tencent.mm", "0:com.bybit.app"),
        )
        val whitelistPolicy = whitelistState.toVpnApplicationPolicy(currentUserId = 0)
        assertEquals(ProxyAppListModeWhitelist, whitelistPolicy.mode)
        assertEquals(listOf("com.bybit.app"), whitelistPolicy.packageNames)

        // Non-rule mode (Global) or raw profile must NOT auto-bypass DIRECT app routes.
        val globalRoutingPolicy = globalState.copy(mihomoMode = MihomoModeGlobal).toVpnApplicationPolicy(0)
        assertEquals(ProxyAppListModeGlobal, globalRoutingPolicy.mode)
        assertTrue(globalRoutingPolicy.packageNames.isEmpty())

        val rawPolicy = globalState.copy(
            mihomoProfiles = listOf(profile.copy(disableOverrides = true)),
        ).toVpnApplicationPolicy(0)
        assertEquals(ProxyAppListModeGlobal, rawPolicy.mode)

        // Snapshot tracks blacklist edits for live restart trigger.
        val before = blacklistState.toAppBypassPolicySnapshot()
        val after = blacklistState.copy(
            proxyAppListSelectedApps = blacklistState.proxyAppListSelectedApps + "0:com.extra.app",
        ).toAppBypassPolicySnapshot()
        assertNotEquals(before, after)
    }

    @Test
    fun dnsOverrides_emitsDirectNameserver_replacesRootSystemDns_andGuardsRootBlacklistFakeIp() {
        val baseSource = requireNotNull(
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
        val profile = MihomoProfileState(id = 1, name = "US")

        // 1. ROOT mode with overrideDns=true replaces dead "system" with physical ISP DNS + fallback and sets direct-nameserver.
        val rootCompiled = baseSource.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTproxy,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = true,
                enableLocalDns = true,
            ),
            profile = profile,
            runMode = RunModeTproxy,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("192.168.1.1"),
        )
        val rootDns = requireNotNull(rootCompiled.finalYaml.loadMihomoProfileObject()?.get("dns") as? Map<*, *>)
        assertEquals(listOf("192.168.1.1", "223.5.5.5", "119.29.29.29"), rootDns["direct-nameserver"])
        assertEquals(false, rootDns["direct-nameserver-follow-policy"])
        assertEquals(listOf("192.168.1.1", "223.5.5.5", "119.29.29.29"), rootDns["default-nameserver"])
        val rootPolicy = requireNotNull(rootDns["nameserver-policy"] as? Map<*, *>)
        assertEquals(listOf("192.168.1.1", "223.5.5.5", "119.29.29.29"), rootPolicy["geosite:cn"])

        // 2. VPN mode keeps "system" first in direct-nameserver so live network changes are tracked.
        val vpnCompiled = baseSource.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeVpnService,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = true,
                enableLocalDns = true,
            ),
            profile = profile,
            runMode = RunModeVpnService,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = false,
            controllerSocketPath = null,
            physicalDnsServers = listOf("192.168.1.1"),
        )
        val vpnDns = requireNotNull(vpnCompiled.finalYaml.loadMihomoProfileObject()?.get("dns") as? Map<*, *>)
        assertEquals(listOf("system", "192.168.1.1", "223.5.5.5", "119.29.29.29"), vpnDns["direct-nameserver"])
        assertEquals(false, vpnDns["direct-nameserver-follow-policy"])

        // 3. Subscription with enhanced-mode: fake-ip under ROOT Blacklist without Asterisk Enhance
        //    must be downgraded to redir-host AND receive direct-nameserver so blacklisted apps never blackhole.
        val fakeIpSubscription = requireNotNull(
            """
            dns:
              enable: true
              enhanced-mode: fake-ip
              nameserver:
                - https://dns.google/dns-query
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
        val rootSubCompiled = fakeIpSubscription.compileMihomoProfile(
            appState = AppState(
                runMode = RunModeTproxy,
                selectedMihomoProfileId = 1,
                mihomoProfiles = listOf(profile),
                overrideDns = false,
                enableLocalDns = true,
                proxyAppListMode = ProxyAppListModeBlacklist,
                proxyAppListSelectedApps = listOf("0:com.tencent.mm", "0:com.ss.android.ugc.aweme"),
                enableAppListEnhancement = false,
            ),
            profile = profile,
            runMode = RunModeTproxy,
            exposePorts = false,
            tunApplicationUids = emptyList(),
            useRootProviderPaths = true,
            controllerSocketPath = null,
            physicalDnsServers = listOf("192.168.1.1"),
        )
        val rootSubDns = requireNotNull(rootSubCompiled.finalYaml.loadMihomoProfileObject()?.get("dns") as? Map<*, *>)
        assertEquals("redir-host", rootSubDns["enhanced-mode"])
        assertEquals(listOf("192.168.1.1", "223.5.5.5", "119.29.29.29"), rootSubDns["direct-nameserver"])
        assertEquals(false, rootSubDns["direct-nameserver-follow-policy"])
    }
}
