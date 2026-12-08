// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.mihomo

import androidx.compose.runtime.Immutable
import app.AppRouteEntry
import app.AppState
import app.DefaultMihomoOverrideScriptId
import app.MihomoOverrideScriptState
import app.MihomoProfileState
import app.MihomoRuleOverrideState
import app.modes.MihomoModeRule
import app.nextEntryId
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val MihomoProcessNameRuleType = "PROCESS-NAME"

/** Built-in policy targets always offered alongside profile policy groups and nodes. */
internal val MihomoAppRouteBuiltInTargets = listOf("DIRECT", "REJECT")

internal const val CrossProfileAppRoutePrefix = "__app_route_p"
internal const val CrossProfileAppRouteExcludeRegex = "^__app_route_p[0-9]+_"

private val MihomoCrossProfileBuiltInTargets = setOf(
    "DIRECT",
    "REJECT",
    "REJECT-DROP",
    "PASS",
    "PASS-RULE",
    "COMPATIBLE",
)

private val MihomoReservedTargetNames = MihomoCrossProfileBuiltInTargets + setOf(
    "GLOBAL",
    MihomoTags.DNS_OUT,
)

/**
 * Deterministic, rule-safe namespaced runtime target name for an external profile's node or
 * policy group merged into the active configuration.
 */
internal fun crossProfileAppRouteTargetName(
    sourceProfileId: Int,
    originalTarget: String,
): String {
    val safeName = originalTarget
        .trim()
        .replace(',', '_')
        .replace('\n', '_')
        .replace('\r', '_')
    return "${CrossProfileAppRoutePrefix}${sourceProfileId}_$safeName"
}

internal enum class AppRouteInvalidReason {
    MissingSourceProfile,
    MissingPolicyGroup,
    DuplicatePackage,
    InvalidPackageName,
    BlankTargetPolicy,
}

@Immutable
internal data class AppRouteCompileDiagnostic(
    val entryId: Int,
    val packageName: String,
    val targetPolicy: String,
    val reason: AppRouteInvalidReason,
    val targetProfileId: Int? = null,
    val targetProfileName: String = "",
)

@Immutable
internal data class AppRouteCompileResult(
    val rules: List<String> = emptyList(),
    val diagnostics: List<AppRouteCompileDiagnostic> = emptyList(),
    val activeEntryIds: Set<Int> = emptySet(),
    val crossProfileEntryIds: Set<Int> = emptySet(),
) {
    val invalidEntryIds: Set<Int>
        get() = diagnostics.mapTo(linkedSetOf(), AppRouteCompileDiagnostic::entryId)

    val diagnosticsByEntryId: Map<Int, AppRouteCompileDiagnostic>
        get() = diagnostics.associateBy(AppRouteCompileDiagnostic::entryId)

    val missingSourceProfileEntryIds: Set<Int>
        get() = diagnostics
            .filter { diagnostic -> diagnostic.reason == AppRouteInvalidReason.MissingSourceProfile }
            .mapTo(linkedSetOf(), AppRouteCompileDiagnostic::entryId)

    val missingPolicyEntryIds: Set<Int>
        get() = diagnostics
            .filter { diagnostic -> diagnostic.reason == AppRouteInvalidReason.MissingPolicyGroup }
            .mapTo(linkedSetOf(), AppRouteCompileDiagnostic::entryId)

    val hasInvalidEntries: Boolean
        get() = diagnostics.isNotEmpty()

    val hasCrossProfileRules: Boolean
        get() = crossProfileEntryIds.isNotEmpty()

    companion object {
        val Empty = AppRouteCompileResult()
    }
}

/**
 * Pure compiler that turns per-app routing entries into `PROCESS-NAME,<packageName>,<target>`
 * rules and structured diagnostics without side effects.
 *
 * - Disabled entries are ignored and do not shadow later enabled entries for the same package.
 * - Duplicate enabled packages are matched case-insensitively (matching Mihomo/Meow semantics);
 *   only the first enabled entry emits a rule and later duplicates emit [AppRouteInvalidReason.DuplicatePackage].
 * - Current-profile entries (`targetProfileId == null` or `targetProfileId == currentProfileId`)
 *   are validated against [availablePolicyGroups] when non-null.
 * - Cross-profile entries emit [resolvedTargetNames] when provided (or a deterministic projected
 *   name when neither [availablePolicyGroups] nor [resolvedTargetNames] is supplied, so runtime
 *   change detection catches `targetProfileId` changes even when `targetPolicy` text is unchanged).
 */
internal fun compileAppRoutes(
    entries: List<AppRouteEntry>,
    availablePolicyGroups: Set<String>? = null,
    currentProfileId: Int? = null,
    resolvedTargetNames: Map<Int, String>? = null,
    targetErrors: Map<Int, AppRouteInvalidReason>? = null,
): AppRouteCompileResult {
    if (entries.isEmpty()) return AppRouteCompileResult.Empty

    val rules = mutableListOf<String>()
    val diagnostics = mutableListOf<AppRouteCompileDiagnostic>()
    val activeEntryIds = linkedSetOf<Int>()
    val crossProfileEntryIds = linkedSetOf<Int>()
    val seenPackages = hashSetOf<String>()

    entries.forEach { entry ->
        if (!entry.enabled) return@forEach

        val packageName = entry.packageName.trim()
        val targetPolicy = entry.targetPolicy.trim()
        val targetProfileName = entry.targetProfileName.trim()
        val externalProfileId = entry.targetProfileId?.takeIf {
            it != currentProfileId && targetPolicy !in MihomoAppRouteBuiltInTargets
        }

        if (packageName.isEmpty() || packageName.hasInvalidAppRouteChars()) {
            diagnostics += AppRouteCompileDiagnostic(
                entryId = entry.id,
                packageName = packageName,
                targetPolicy = targetPolicy,
                reason = AppRouteInvalidReason.InvalidPackageName,
            )
            return@forEach
        }
        if (targetPolicy.isEmpty() || targetPolicy.hasInvalidAppRouteChars()) {
            diagnostics += AppRouteCompileDiagnostic(
                entryId = entry.id,
                packageName = packageName,
                targetPolicy = targetPolicy,
                reason = AppRouteInvalidReason.BlankTargetPolicy,
            )
            return@forEach
        }

        val packageKey = packageName.lowercase(Locale.ROOT)
        if (!seenPackages.add(packageKey)) {
            diagnostics += AppRouteCompileDiagnostic(
                entryId = entry.id,
                packageName = packageName,
                targetPolicy = targetPolicy,
                reason = AppRouteInvalidReason.DuplicatePackage,
                targetProfileId = externalProfileId,
                targetProfileName = if (externalProfileId != null) targetProfileName else "",
            )
            return@forEach
        }

        val precomputedError = targetErrors?.get(entry.id)
        if (precomputedError != null) {
            diagnostics += AppRouteCompileDiagnostic(
                entryId = entry.id,
                packageName = packageName,
                targetPolicy = targetPolicy,
                reason = precomputedError,
                targetProfileId = externalProfileId,
                targetProfileName = if (externalProfileId != null) targetProfileName else "",
            )
            return@forEach
        }

        if (externalProfileId != null) {
            val runtimeTarget = when {
                resolvedTargetNames != null -> resolvedTargetNames[entry.id]
                availablePolicyGroups != null -> null
                else -> crossProfileAppRouteTargetName(externalProfileId, targetPolicy)
            }
            if (runtimeTarget == null) {
                diagnostics += AppRouteCompileDiagnostic(
                    entryId = entry.id,
                    packageName = packageName,
                    targetPolicy = targetPolicy,
                    reason = AppRouteInvalidReason.MissingSourceProfile,
                    targetProfileId = externalProfileId,
                    targetProfileName = targetProfileName,
                )
                return@forEach
            }
            rules += "$MihomoProcessNameRuleType,$packageName,$runtimeTarget"
            activeEntryIds += entry.id
            crossProfileEntryIds += entry.id
            return@forEach
        }

        if (availablePolicyGroups != null && targetPolicy !in availablePolicyGroups) {
            diagnostics += AppRouteCompileDiagnostic(
                entryId = entry.id,
                packageName = packageName,
                targetPolicy = targetPolicy,
                reason = AppRouteInvalidReason.MissingPolicyGroup,
            )
            return@forEach
        }

        rules += "$MihomoProcessNameRuleType,$packageName,$targetPolicy"
        activeEntryIds += entry.id
    }

    if (rules.isEmpty() && diagnostics.isEmpty()) return AppRouteCompileResult.Empty
    return AppRouteCompileResult(
        rules = rules,
        diagnostics = diagnostics,
        activeEntryIds = activeEntryIds,
        crossProfileEntryIds = crossProfileEntryIds,
    )
}

/** Lightweight metadata for one `proxy-groups` entry extracted from profile YAML. */
@Immutable
internal data class MihomoAppRoutePolicyGroupInfo(
    val name: String,
    val type: String = "",
    val proxyCount: Int = 0,
)

/** Lightweight metadata for one `proxies` node entry extracted from profile YAML. */
@Immutable
internal data class MihomoAppRouteProxyNodeInfo(
    val name: String,
    val type: String = "",
)

/** Policy targets available to an App Routing picker and compiler for one profile. */
@Immutable
internal data class MihomoAppRoutePolicyOptions(
    val policyGroups: List<String> = emptyList(),
    val builtInTargets: List<String> = MihomoAppRouteBuiltInTargets,
    val profileFindProcessModeOff: Boolean = false,
    val policyGroupInfos: List<MihomoAppRoutePolicyGroupInfo> = emptyList(),
    val proxyNodes: List<String> = emptyList(),
    val proxyNodeInfos: List<MihomoAppRouteProxyNodeInfo> = emptyList(),
) {
    val allTargets: List<String>
        get() = (builtInTargets + policyGroups + proxyNodes).distinct()

    val allTargetSet: Set<String>
        get() = allTargets.toCollection(linkedSetOf())

    val policyGroupInfoByName: Map<String, MihomoAppRoutePolicyGroupInfo>
        get() = policyGroupInfos.associateBy(MihomoAppRoutePolicyGroupInfo::name)

    val proxyNodeInfoByName: Map<String, MihomoAppRouteProxyNodeInfo>
        get() = proxyNodeInfos.associateBy(MihomoAppRouteProxyNodeInfo::name)
}

/** Selectable policy groups and individual proxy nodes extracted from one imported profile. */
@Immutable
internal data class MihomoAppRouteProfileCatalog(
    val profileId: Int,
    val profileName: String,
    val isCurrentProfile: Boolean,
    val policyGroups: List<MihomoAppRoutePolicyGroupInfo> = emptyList(),
    val proxyNodes: List<MihomoAppRouteProxyNodeInfo> = emptyList(),
    val loadFailed: Boolean = false,
) {
    val policyGroupInfoByName: Map<String, MihomoAppRoutePolicyGroupInfo>
        get() = policyGroups.associateBy(MihomoAppRoutePolicyGroupInfo::name)

    val proxyNodeInfoByName: Map<String, MihomoAppRouteProxyNodeInfo>
        get() = proxyNodes.associateBy(MihomoAppRouteProxyNodeInfo::name)

    val allTargetNames: Set<String>
        get() = buildSet {
            policyGroups.forEach { add(it.name) }
            proxyNodes.forEach { add(it.name) }
        }

    val totalTargetCount: Int
        get() = policyGroups.size + proxyNodes.size

    fun hasTarget(name: String): Boolean =
        policyGroups.any { it.name == name } || proxyNodes.any { it.name == name }
}

/** Aggregated selectable targets across the edited profile and all other imported profiles. */
@Immutable
internal data class MihomoAppRouteCatalog(
    val profiles: List<MihomoAppRouteProfileCatalog> = emptyList(),
    val builtInTargets: List<String> = MihomoAppRouteBuiltInTargets,
    val profileFindProcessModeOff: Boolean = false,
) {
    val currentProfile: MihomoAppRouteProfileCatalog?
        get() = profiles.firstOrNull(MihomoAppRouteProfileCatalog::isCurrentProfile)

    val externalProfiles: List<MihomoAppRouteProfileCatalog>
        get() = profiles.filterNot(MihomoAppRouteProfileCatalog::isCurrentProfile)

    val profilesById: Map<Int, MihomoAppRouteProfileCatalog>
        get() = profiles.associateBy(MihomoAppRouteProfileCatalog::profileId)

    val currentAvailableTargetSet: Set<String>
        get() = buildSet {
            addAll(builtInTargets)
            currentProfile?.let { addAll(it.allTargetNames) }
        }

    val totalSelectableTargetCount: Int
        get() = profiles.sumOf(MihomoAppRouteProfileCatalog::totalTargetCount)
}

/**
 * Compiles [entries] against an aggregated [MihomoAppRouteCatalog] for UI validation and preview,
 * matching the runtime merger's validation semantics for both current and external profiles.
 */
internal fun compileAppRoutesWithCatalog(
    entries: List<AppRouteEntry>,
    currentProfileId: Int?,
    catalog: MihomoAppRouteCatalog?,
): AppRouteCompileResult {
    if (catalog == null) {
        return compileAppRoutes(
            entries = entries,
            availablePolicyGroups = null,
            currentProfileId = currentProfileId,
        )
    }
    val profilesById = catalog.profilesById
    val resolvedTargetNames = hashMapOf<Int, String>()
    val targetErrors = hashMapOf<Int, AppRouteInvalidReason>()
    entries.forEach { entry ->
        if (!entry.enabled) return@forEach
        val targetPolicy = entry.targetPolicy.trim()
        val extId = entry.targetProfileId?.takeIf {
            it != currentProfileId && targetPolicy !in MihomoAppRouteBuiltInTargets
        } ?: return@forEach
        val extCatalog = profilesById[extId]
        when {
            extCatalog == null || extCatalog.loadFailed ->
                targetErrors[entry.id] = AppRouteInvalidReason.MissingSourceProfile
            !extCatalog.hasTarget(targetPolicy) ->
                targetErrors[entry.id] = AppRouteInvalidReason.MissingPolicyGroup
            else ->
                resolvedTargetNames[entry.id] = crossProfileAppRouteTargetName(extId, targetPolicy)
        }
    }
    return compileAppRoutes(
        entries = entries,
        availablePolicyGroups = catalog.currentAvailableTargetSet,
        currentProfileId = currentProfileId,
        resolvedTargetNames = resolvedTargetNames,
        targetErrors = targetErrors,
    )
}

/** Whether the profile YAML explicitly sets `find-process-mode: off`. */
internal fun Map<String, Any?>.isProfileFindProcessModeOff(): Boolean =
    (this["find-process-mode"] as? String)?.trim()?.equals("off", ignoreCase = true) == true

/**
 * Extracts `proxy-groups` and `proxies` names and metadata from a parsed YAML profile in
 * declaration order.
 */
internal fun Map<String, Any?>.extractMihomoAppRoutePolicyOptions(): MihomoAppRoutePolicyOptions {
    val seenGroupNames = linkedSetOf<String>()
    val groupInfos = mutableListOf<MihomoAppRoutePolicyGroupInfo>()
    (this["proxy-groups"] as? List<*>)
        .orEmpty()
        .forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val name = (map["name"] as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            if (!seenGroupNames.add(name)) return@forEach
            val type = (map["type"] as? String)?.trim().orEmpty()
            val proxyCount = (map["proxies"] as? List<*>)?.count { proxy ->
                (proxy as? String)?.isNotBlank() == true
            } ?: 0
            groupInfos += MihomoAppRoutePolicyGroupInfo(
                name = name,
                type = type,
                proxyCount = proxyCount,
            )
        }

    val seenProxyNames = linkedSetOf<String>()
    val proxyInfos = mutableListOf<MihomoAppRouteProxyNodeInfo>()
    (this["proxies"] as? List<*>)
        .orEmpty()
        .forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val name = (map["name"] as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            val type = (map["type"] as? String)?.trim().orEmpty()
            if (type.equals("dns", ignoreCase = true) || name == MihomoTags.DNS_OUT) return@forEach
            if (name in seenGroupNames || name in MihomoAppRouteBuiltInTargets) return@forEach
            if (!seenProxyNames.add(name)) return@forEach
            proxyInfos += MihomoAppRouteProxyNodeInfo(
                name = name,
                type = type,
            )
        }

    return MihomoAppRoutePolicyOptions(
        policyGroups = groupInfos.map(MihomoAppRoutePolicyGroupInfo::name),
        profileFindProcessModeOff = isProfileFindProcessModeOff(),
        policyGroupInfos = groupInfos,
        proxyNodes = proxyInfos.map(MihomoAppRouteProxyNodeInfo::name),
        proxyNodeInfos = proxyInfos,
    )
}

/** Result of merging referenced external profile targets into the active profile YAML map. */
internal data class CrossProfileMergeResult(
    val config: Map<String, Any?>,
    val resolvedTargetNames: Map<Int, String> = emptyMap(),
    val targetErrors: Map<Int, AppRouteInvalidReason> = emptyMap(),
    val mergedProxies: List<Map<String, Any?>> = emptyList(),
    val mergedGroups: List<Map<String, Any?>> = emptyList(),
    val mergedProviders: Map<String, Map<String, Any?>> = emptyMap(),
) {
    val mergedProxyCount: Int get() = mergedProxies.size
    val mergedGroupCount: Int get() = mergedGroups.size
    val mergedProviderCount: Int get() = mergedProviders.size
    val hasMergedTargets: Boolean
        get() = mergedProxies.isNotEmpty() || mergedGroups.isNotEmpty() || mergedProviders.isNotEmpty()
}

private class ExternalProfileIndex(
    val proxiesByName: Map<String, Map<String, Any?>>,
    val proxyOrder: List<String>,
    val groupsByName: Map<String, Map<String, Any?>>,
    val providersByName: Map<String, Map<String, Any?>>,
    val providerOrder: List<String>,
)

/**
 * Pure, side-effect-free merger that deep-clones and namespaces external-profile proxies,
 * proxy-groups (including recursive sub-groups, `dialer-proxy` chains, `proxy-providers`, and
 * `include-all*` expansion) into [currentConfig] without clobbering any existing definitions.
 *
 * Isolation guarantees:
 * - Merged external groups have `include-all`, `include-all-proxies`, and `include-all-providers`
 *   expanded strictly against their source profile and removed, so active-profile nodes never
 *   bleed into external groups.
 * - Any existing active-profile group using `include-all*` gets guarded against merged external
 *   proxies (`exclude-filter`) and external providers (explicit original `use` list), so external
 *   nodes never bleed into active-profile groups.
 * - Unconfigured apps and non-`include-all*` groups/proxies/rules in [currentConfig] are untouched.
 */
internal fun mergeCrossProfileAppRouteTargets(
    currentConfig: Map<String, Any?>,
    currentProfileId: Int?,
    appRoutes: List<AppRouteEntry>,
    externalProfileConfigs: Map<Int, Map<String, Any?>>,
): CrossProfileMergeResult {
    if (appRoutes.isEmpty()) return CrossProfileMergeResult(config = currentConfig)

    val externalEntries = mutableListOf<Triple<AppRouteEntry, Int, String>>()
    val seenPackages = hashSetOf<String>()
    appRoutes.forEach { entry ->
        if (!entry.enabled) return@forEach
        val pkg = entry.packageName.trim()
        val target = entry.targetPolicy.trim()
        if (pkg.isEmpty() || pkg.hasInvalidAppRouteChars()) return@forEach
        if (target.isEmpty() || target.hasInvalidAppRouteChars()) return@forEach
        if (!seenPackages.add(pkg.lowercase(Locale.ROOT))) return@forEach
        val extId = entry.targetProfileId?.takeIf {
            it != currentProfileId && target !in MihomoAppRouteBuiltInTargets
        } ?: return@forEach
        externalEntries += Triple(entry, extId, target)
    }

    if (externalEntries.isEmpty()) {
        return CrossProfileMergeResult(config = currentConfig)
    }

    val usedNodeNames = linkedSetOf<String>().apply {
        addAll(MihomoReservedTargetNames)
        (currentConfig["proxies"] as? List<*>).orEmpty().forEach { item ->
            ((item as? Map<*, *>)?.get("name") as? String)?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
        }
        (currentConfig["proxy-groups"] as? List<*>).orEmpty().forEach { item ->
            ((item as? Map<*, *>)?.get("name") as? String)?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
        }
    }
    val existingProviderMap = (currentConfig["proxy-providers"] as? Map<*, *>).orEmpty()
    val originalCurrentProviderOrder = existingProviderMap.keys.mapNotNull { key ->
        (key as? String)?.takeIf(String::isNotEmpty)
    }
    val usedProviderNames = originalCurrentProviderOrder.toCollection(linkedSetOf())
    val usedProviderPaths = linkedSetOf<String>().apply {
        existingProviderMap.values.forEach { value ->
            ((value as? Map<*, *>)?.get("path") as? String)?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
        }
    }

    val appendedProxies = mutableListOf<Map<String, Any?>>()
    val appendedGroups = mutableListOf<Map<String, Any?>>()
    val appendedProviders = linkedMapOf<String, Map<String, Any?>>()
    val mergedNodeNames = hashMapOf<Pair<Int, String>, String>()
    val mergedProviderNames = hashMapOf<Pair<Int, String>, String>()
    val externalIndices = hashMapOf<Int, ExternalProfileIndex>()

    fun indexOf(sourceProfileId: Int): ExternalProfileIndex? {
        externalIndices[sourceProfileId]?.let { return it }
        val config = externalProfileConfigs[sourceProfileId] ?: return null
        val proxiesByName = linkedMapOf<String, Map<String, Any?>>()
        val proxyOrder = mutableListOf<String>()
        (config["proxies"] as? List<*>).orEmpty().forEach { item ->
            val rawMap = item as? Map<*, *> ?: return@forEach
            val copied = rawMap.deepCopyYamlMapWithMerge()
            val name = (copied["name"] as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            val type = (copied["type"] as? String)?.trim().orEmpty()
            if (type.equals("dns", ignoreCase = true) || name == MihomoTags.DNS_OUT) return@forEach
            if (name !in proxiesByName) {
                proxiesByName[name] = copied
                proxyOrder += name
            }
        }
        val groupsByName = linkedMapOf<String, Map<String, Any?>>()
        (config["proxy-groups"] as? List<*>).orEmpty().forEach { item ->
            val rawMap = item as? Map<*, *> ?: return@forEach
            val copied = rawMap.deepCopyYamlMapWithMerge()
            val name = (copied["name"] as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            if (name !in groupsByName) {
                groupsByName[name] = copied
            }
        }
        val providersByName = linkedMapOf<String, Map<String, Any?>>()
        val providerOrder = mutableListOf<String>()
        (config["proxy-providers"] as? Map<*, *>).orEmpty().forEach { (key, value) ->
            val name = (key as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            val rawMap = value as? Map<*, *> ?: return@forEach
            if (name !in providersByName) {
                providersByName[name] = rawMap.deepCopyYamlMapWithMerge()
                providerOrder += name
            }
        }
        return ExternalProfileIndex(
            proxiesByName = proxiesByName,
            proxyOrder = proxyOrder,
            groupsByName = groupsByName,
            providersByName = providersByName,
            providerOrder = providerOrder,
        ).also { externalIndices[sourceProfileId] = it }
    }

    fun allocateUniqueName(sourceProfileId: Int, originalName: String, used: MutableSet<String>): String {
        val base = crossProfileAppRouteTargetName(sourceProfileId, originalName)
        if (used.add(base)) return base
        var suffix = 2
        while (true) {
            val candidate = "${base}_$suffix"
            if (used.add(candidate)) return candidate
            suffix += 1
        }
    }

    lateinit var mergeTarget: (Int, ExternalProfileIndex, String, MutableSet<Pair<Int, String>>) -> String?

    fun mergeProvider(
        sourceProfileId: Int,
        index: ExternalProfileIndex,
        providerName: String,
        inProgress: MutableSet<Pair<Int, String>>,
    ): String? {
        val cacheKey = sourceProfileId to providerName
        mergedProviderNames[cacheKey]?.let { return it }
        val sourceProvider = index.providersByName[providerName] ?: return null
        val allocatedKey = allocateUniqueName(sourceProfileId, providerName, usedProviderNames)
        mergedProviderNames[cacheKey] = allocatedKey

        val copied = sourceProvider.deepCopyYamlMapWithMerge()
        val providerType = (copied["type"] as? String)?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val hasPath = (copied["path"] as? String)?.trim()?.isNotEmpty() == true
        val hasUrl = (copied["url"] as? String)?.trim()?.isNotEmpty() == true
        if (hasPath && providerType != "file" && providerType != "inline" && (providerType == "http" || hasUrl)) {
            copied["path"] = buildCrossProfileProviderPath(sourceProfileId, providerName, usedProviderPaths)
        }
        @Suppress("UNCHECKED_CAST")
        val overrideMap = copied["override"] as? MutableMap<String, Any?>
        val overrideDialer = (overrideMap?.get("dialer-proxy") as? String)?.trim()?.takeIf(String::isNotEmpty)
        if (overrideMap != null && overrideDialer != null && overrideDialer !in MihomoCrossProfileBuiltInTargets) {
            mergeTarget(sourceProfileId, index, overrideDialer, inProgress)?.let { mergedDialer ->
                overrideMap["dialer-proxy"] = mergedDialer
            }
        }
        appendedProviders[allocatedKey] = copied
        return allocatedKey
    }

    mergeTarget = { sourceProfileId, index, targetName, inProgress ->
        when {
            targetName in MihomoCrossProfileBuiltInTargets -> targetName
            (sourceProfileId to targetName) in mergedNodeNames -> mergedNodeNames.getValue(sourceProfileId to targetName)
            else -> {
                val proxy = index.proxiesByName[targetName]
                val group = if (proxy == null) index.groupsByName[targetName] else null
                if (proxy == null && group == null) {
                    null
                } else {
                    val key = sourceProfileId to targetName
                    val allocatedName = allocateUniqueName(sourceProfileId, targetName, usedNodeNames)
                    mergedNodeNames[key] = allocatedName
                    inProgress += key
                    try {
                        if (proxy != null) {
                            val copied = proxy.deepCopyYamlMapWithMerge()
                            copied["name"] = allocatedName
                            val dialer = (copied["dialer-proxy"] as? String)?.trim()?.takeIf(String::isNotEmpty)
                            if (dialer != null && dialer !in MihomoCrossProfileBuiltInTargets) {
                                val resolvedDialer = if ((sourceProfileId to dialer) in inProgress) {
                                    mergedNodeNames[sourceProfileId to dialer]
                                } else {
                                    mergeTarget(sourceProfileId, index, dialer, inProgress)
                                }
                                if (resolvedDialer != null) {
                                    copied["dialer-proxy"] = resolvedDialer
                                }
                            }
                            appendedProxies += copied
                        } else if (group != null) {
                            val copied = group.deepCopyYamlMapWithMerge()
                            copied["name"] = allocatedName
                            copied["hidden"] = true

                            val includeAll = copied["include-all"] == true
                            val includeAllProxies = copied["include-all-proxies"] == true
                            val includeAllProviders = copied["include-all-providers"] == true
                            copied.remove("include-all")
                            copied.remove("include-all-proxies")
                            copied.remove("include-all-providers")

                            val newProxies = mutableListOf<String>()
                            (copied["proxies"] as? List<*>).orEmpty().forEach { item ->
                                val ref = (item as? String)?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
                                val mergedRef = if (ref in MihomoCrossProfileBuiltInTargets) {
                                    ref
                                } else if ((sourceProfileId to ref) in inProgress) {
                                    mergedNodeNames[sourceProfileId to ref]
                                } else {
                                    mergeTarget(sourceProfileId, index, ref, inProgress)
                                }
                                if (mergedRef != null && mergedRef !in newProxies) {
                                    newProxies += mergedRef
                                }
                            }

                            if (includeAll || includeAllProxies) {
                                val filterRegex = (copied["filter"] as? String)
                                    ?.trim()?.takeIf(String::isNotEmpty)
                                    ?.let { pattern -> runCatching { Regex(pattern) }.getOrNull() }
                                val excludeFilterRegex = (copied["exclude-filter"] as? String)
                                    ?.trim()?.takeIf(String::isNotEmpty)
                                    ?.let { pattern -> runCatching { Regex(pattern) }.getOrNull() }
                                val excludedTypes = (copied["exclude-type"] as? String)
                                    ?.trim()?.takeIf(String::isNotEmpty)
                                    ?.lowercase(Locale.ROOT)?.split('|')
                                    ?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
                                    .orEmpty()

                                index.proxyOrder.forEach { proxyName ->
                                    val proxyMap = index.proxiesByName[proxyName] ?: return@forEach
                                    val proxyType = (proxyMap["type"] as? String)?.trim()?.lowercase(Locale.ROOT).orEmpty()
                                    if (excludedTypes.isNotEmpty() && proxyType in excludedTypes) return@forEach
                                    if (filterRegex != null && !filterRegex.containsMatchIn(proxyName)) return@forEach
                                    if (excludeFilterRegex != null && excludeFilterRegex.containsMatchIn(proxyName)) return@forEach
                                    val mergedRef = mergeTarget(sourceProfileId, index, proxyName, inProgress)
                                    if (mergedRef != null && mergedRef !in newProxies) {
                                        newProxies += mergedRef
                                    }
                                }
                            }

                            val providerRefs = linkedSetOf<String>()
                            (copied["use"] as? List<*>).orEmpty().forEach { item ->
                                (item as? String)?.trim()?.takeIf(String::isNotEmpty)?.let(providerRefs::add)
                            }
                            if (includeAll || includeAllProviders) {
                                providerRefs.addAll(index.providerOrder)
                            }
                            val newUse = mutableListOf<String>()
                            providerRefs.forEach { provName ->
                                mergeProvider(sourceProfileId, index, provName, inProgress)?.let { mergedProv ->
                                    if (mergedProv !in newUse) newUse += mergedProv
                                }
                            }

                            if (newUse.isEmpty()) {
                                copied.remove("use")
                                if (includeAll || includeAllProxies) {
                                    copied.remove("filter")
                                    copied.remove("exclude-filter")
                                    copied.remove("exclude-type")
                                }
                            } else {
                                copied["use"] = newUse
                            }

                            if (newProxies.isEmpty() && newUse.isEmpty()) {
                                copied["proxies"] = listOf("COMPATIBLE")
                            } else if (newProxies.isEmpty()) {
                                copied.remove("proxies")
                            } else {
                                copied["proxies"] = newProxies
                            }

                            appendedGroups += copied
                        }
                    } finally {
                        inProgress -= key
                    }
                    allocatedName
                }
            }
        }
    }

    val resolvedTargetNames = linkedMapOf<Int, String>()
    val targetErrors = linkedMapOf<Int, AppRouteInvalidReason>()
    val inProgress = hashSetOf<Pair<Int, String>>()

    externalEntries.forEach { (entry, extId, targetName) ->
        val index = indexOf(extId)
        if (index == null) {
            targetErrors[entry.id] = AppRouteInvalidReason.MissingSourceProfile
            return@forEach
        }
        val mergedName = mergeTarget(extId, index, targetName, inProgress)
        if (mergedName == null) {
            targetErrors[entry.id] = AppRouteInvalidReason.MissingPolicyGroup
            return@forEach
        }
        resolvedTargetNames[entry.id] = mergedName
    }

    if (appendedProxies.isEmpty() && appendedGroups.isEmpty() && appendedProviders.isEmpty()) {
        return CrossProfileMergeResult(
            config = currentConfig,
            resolvedTargetNames = resolvedTargetNames,
            targetErrors = targetErrors,
        )
    }

    val mergedConfig = LinkedHashMap<String, Any?>(currentConfig.size + 3)
    mergedConfig.putAll(currentConfig)

    if (appendedProxies.isNotEmpty()) {
        val existingProxies = (currentConfig["proxies"] as? List<*>).orEmpty()
        mergedConfig["proxies"] = ArrayList<Any?>(existingProxies.size + appendedProxies.size).apply {
            addAll(existingProxies)
            addAll(appendedProxies)
        }
    }

    val existingGroups = (currentConfig["proxy-groups"] as? List<*>).orEmpty()
    val isolatedExistingGroups = existingGroups.isolateExistingIncludeAllGroups(
        hasAppendedProxies = appendedProxies.isNotEmpty(),
        hasAppendedProviders = appendedProviders.isNotEmpty(),
        originalProviderOrder = originalCurrentProviderOrder,
    )
    if (appendedGroups.isNotEmpty() || isolatedExistingGroups !== existingGroups) {
        mergedConfig["proxy-groups"] = ArrayList<Any?>(isolatedExistingGroups.size + appendedGroups.size).apply {
            addAll(isolatedExistingGroups)
            addAll(appendedGroups)
        }
    }

    if (appendedProviders.isNotEmpty()) {
        val combinedProviders = LinkedHashMap<String, Any?>()
        existingProviderMap.forEach { (key, value) ->
            val name = key as? String ?: return@forEach
            combinedProviders[name] = value
        }
        combinedProviders.putAll(appendedProviders)
        mergedConfig["proxy-providers"] = combinedProviders
    }

    return CrossProfileMergeResult(
        config = mergedConfig,
        resolvedTargetNames = resolvedTargetNames,
        targetErrors = targetErrors,
        mergedProxies = appendedProxies,
        mergedGroups = appendedGroups,
        mergedProviders = appendedProviders,
    )
}

/**
 * Ensures merged cross-profile proxies, groups, and providers survive an active override script
 * that replaces top-level `proxy-groups`/`proxies`/`proxy-providers` while keeping `PROCESS-NAME`
 * rules that reference them.
 */
internal fun Map<String, Any?>.preserveCrossProfileMergedTargetsAfterScript(
    mergeResult: CrossProfileMergeResult,
): Map<String, Any?> {
    if (!mergeResult.hasMergedTargets) return this
    val rules = (this["rules"] as? List<*>).orEmpty().filterIsInstance<String>()
    val referencedTargets = mergeResult.resolvedTargetNames.values.toSet()
    val stillReferenced = rules.any { rule ->
        val tokens = rule.split(',')
        tokens.size >= 3 && tokens[2].trim() in referencedTargets
    }
    if (!stillReferenced) return this

    val existingProxyNames = (this["proxies"] as? List<*>).orEmpty()
        .mapNotNullTo(hashSetOf()) { ((it as? Map<*, *>)?.get("name") as? String)?.trim() }
    val missingProxies = mergeResult.mergedProxies.filter { proxy ->
        (proxy["name"] as? String)?.trim() !in existingProxyNames
    }

    val existingGroupNames = (this["proxy-groups"] as? List<*>).orEmpty()
        .mapNotNullTo(hashSetOf()) { ((it as? Map<*, *>)?.get("name") as? String)?.trim() }
    val missingGroups = mergeResult.mergedGroups.filter { group ->
        (group["name"] as? String)?.trim() !in existingGroupNames
    }

    val existingProviderMap = (this["proxy-providers"] as? Map<*, *>).orEmpty()
    val existingProviderNames = existingProviderMap.keys.filterIsInstance<String>().toHashSet()
    val missingProviders = mergeResult.mergedProviders.filterKeys { key -> key !in existingProviderNames }

    val existingGroups = (this["proxy-groups"] as? List<*>).orEmpty()
    val originalProviderOrder = existingProviderMap.keys
        .filterIsInstance<String>()
        .filterNot { it in mergeResult.mergedProviders.keys }
    val isolatedExistingGroups = existingGroups.isolateExistingIncludeAllGroups(
        hasAppendedProxies = mergeResult.mergedProxies.isNotEmpty(),
        hasAppendedProviders = mergeResult.mergedProviders.isNotEmpty(),
        originalProviderOrder = originalProviderOrder,
    )

    if (missingProxies.isEmpty() && missingGroups.isEmpty() && missingProviders.isEmpty() &&
        isolatedExistingGroups === existingGroups
    ) {
        return this
    }

    val updated = LinkedHashMap<String, Any?>(this)
    if (missingProxies.isNotEmpty()) {
        val currentProxies = (this["proxies"] as? List<*>).orEmpty()
        updated["proxies"] = currentProxies + missingProxies
    }
    if (missingGroups.isNotEmpty() || isolatedExistingGroups !== existingGroups) {
        updated["proxy-groups"] = isolatedExistingGroups + missingGroups
    }
    if (missingProviders.isNotEmpty()) {
        val combined = LinkedHashMap<String, Any?>()
        existingProviderMap.forEach { (key, value) ->
            val name = key as? String ?: return@forEach
            combined[name] = value
        }
        combined.putAll(missingProviders)
        updated["proxy-providers"] = combined
    }
    return updated
}

/**
 * Prevents active-profile groups with `include-all*` from sweeping in cross-profile merged
 * proxies or providers. Groups without `include-all*` are returned untouched.
 */
private fun List<*>.isolateExistingIncludeAllGroups(
    hasAppendedProxies: Boolean,
    hasAppendedProviders: Boolean,
    originalProviderOrder: List<String>,
): List<*> {
    var changed = false
    val result = map { item ->
        val map = item as? Map<*, *> ?: return@map item
        val includeAll = map["include-all"] == true
        val includeAllProxies = map["include-all-proxies"] == true
        val includeAllProviders = map["include-all-providers"] == true
        val needsProxyGuard = hasAppendedProxies && (includeAll || includeAllProxies)
        val needsProviderGuard = hasAppendedProviders && (includeAll || includeAllProviders)
        if (!needsProxyGuard && !needsProviderGuard) return@map item

        val copied = map.deepCopyYamlMapWithMerge()
        var groupChanged = false
        if (needsProxyGuard) {
            val currentExclude = (copied["exclude-filter"] as? String)?.trim().orEmpty()
            if (!currentExclude.contains(CrossProfileAppRouteExcludeRegex)) {
                copied["exclude-filter"] = if (currentExclude.isEmpty()) {
                    CrossProfileAppRouteExcludeRegex
                } else {
                    "(?:$currentExclude)|$CrossProfileAppRouteExcludeRegex"
                }
                groupChanged = true
            }
        }
        if (needsProviderGuard) {
            val currentUse = (copied["use"] as? List<*>).orEmpty()
                .mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
            val pinnedUse = (currentUse + originalProviderOrder).distinct()
            if (includeAll) {
                copied.remove("include-all")
                copied["include-all-proxies"] = true
            }
            copied.remove("include-all-providers")
            if (pinnedUse.isNotEmpty()) {
                copied["use"] = pinnedUse
            }
            groupChanged = true
        }
        if (groupChanged) {
            changed = true
            copied
        } else {
            item
        }
    }
    return if (changed) result else this
}

/**
 * Loads parsed (and post-override-script when active) YAML maps ONLY for external profiles
 * actively referenced by enabled cross-profile entries in [effectiveOverride]. Zero I/O and zero
 * parsing overhead when no cross-profile entries exist.
 */
internal fun loadReferencedExternalMihomoConfigs(
    appState: AppState,
    currentProfile: MihomoProfileState?,
    effectiveOverride: MihomoRuleOverrideState,
    readProfileContent: (MihomoProfileState) -> String?,
    scriptEngine: MihomoProfileScriptEngine = DefaultMihomoProfileScriptEngine,
): Map<Int, Map<String, Any?>> {
    val currentId = currentProfile?.id
    val referencedIds = effectiveOverride.appRoutes
        .asSequence()
        .filter { entry ->
            val target = entry.targetPolicy.trim()
            entry.enabled &&
                entry.packageName.isNotBlank() &&
                target.isNotEmpty() &&
                target !in MihomoAppRouteBuiltInTargets
        }
        .mapNotNull { entry -> entry.targetProfileId?.takeIf { it != currentId } }
        .toCollection(linkedSetOf())
    if (referencedIds.isEmpty()) return emptyMap()

    val profilesById = appState.mihomoProfiles.associateBy(MihomoProfileState::id)
    val result = linkedMapOf<Int, Map<String, Any?>>()
    referencedIds.forEach { extId ->
        val extProfile = profilesById[extId] ?: return@forEach
        val raw = runCatching { readProfileContent(extProfile) }.getOrNull()
            ?.takeIf(String::isNotBlank)
            ?: return@forEach
        val parsed = runCatching { raw.loadMihomoProfileObject() }.getOrNull()
            ?: return@forEach
        val resolved = if (extProfile.hasActiveOverrideScript(appState.mihomoOverrideScripts)) {
            try {
                parsed.applyMihomoProfileScriptOverride(extProfile, appState.mihomoOverrideScripts, scriptEngine)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                parsed
            }
        } else {
            parsed
        }
        result[extId] = resolved
    }
    return result
}

/**
 * Loads the aggregated selectable target catalog across the edited profile and every other
 * imported profile in [allProfiles]. Broken or unreadable unrelated profiles are marked with
 * [MihomoAppRouteProfileCatalog.loadFailed] and never fail the catalog load.
 */
internal suspend fun loadMihomoAppRouteCatalog(
    currentProfileId: Int?,
    currentProfileName: String,
    currentOptions: MihomoAppRoutePolicyOptions?,
    allProfiles: List<MihomoProfileState>,
    overrideScripts: List<MihomoOverrideScriptState>,
    readProfileContent: (MihomoProfileState) -> String?,
    scriptEngine: MihomoProfileScriptEngine = DefaultMihomoProfileScriptEngine,
): MihomoAppRouteCatalog = withContext(Dispatchers.IO) {
    val profiles = mutableListOf<MihomoAppRouteProfileCatalog>()
    if (currentProfileId != null || currentOptions != null) {
        profiles += MihomoAppRouteProfileCatalog(
            profileId = currentProfileId ?: 0,
            profileName = currentProfileName,
            isCurrentProfile = true,
            policyGroups = currentOptions?.policyGroupInfos.orEmpty(),
            proxyNodes = currentOptions?.proxyNodeInfos.orEmpty(),
            loadFailed = currentOptions == null,
        )
    }
    allProfiles.forEach { profile ->
        if (currentProfileId != null && profile.id == currentProfileId) return@forEach
        val options = try {
            val raw = readProfileContent(profile)?.takeIf(String::isNotBlank)
            val parsed = raw?.let { runCatching { it.loadMihomoProfileObject() }.getOrNull() }
            parsed?.let { obj ->
                resolveMihomoAppRoutePolicyOptionsBlocking(
                    source = obj,
                    profile = profile,
                    scripts = overrideScripts,
                    scriptEngine = scriptEngine,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
        profiles += MihomoAppRouteProfileCatalog(
            profileId = profile.id,
            profileName = profile.name,
            isCurrentProfile = false,
            policyGroups = options?.policyGroupInfos.orEmpty(),
            proxyNodes = options?.proxyNodeInfos.orEmpty(),
            loadFailed = options == null,
        )
    }
    MihomoAppRouteCatalog(
        profiles = profiles,
        builtInTargets = currentOptions?.builtInTargets ?: MihomoAppRouteBuiltInTargets,
        profileFindProcessModeOff = currentOptions?.profileFindProcessModeOff == true,
    )
}

internal enum class AppRouteUnavailableReason {
    RawConfigMode,
    CoreRunModeUnsupported,
    ProcessMatchingUnavailableInMode,
}

internal enum class AppRouteRuntimeWarning {
    FindProcessModeOff,
    NonRuleRoutingMode,
}

@Immutable
internal data class AppRouteAvailability(
    val enabled: Boolean,
    val unavailableReason: AppRouteUnavailableReason? = null,
    val warnings: List<AppRouteRuntimeWarning> = emptyList(),
)

/**
 * Evaluates whether App Routing can take effect for the current profile and runtime settings.
 *
 * Unavailable states disable editing/application; runtime warnings inform the user that rules are
 * stored and valid but will not match traffic until settings change.
 */
internal fun evaluateAppRouteAvailability(
    rawMode: Boolean,
    runMode: Int,
    coreCapabilities: CoreCapabilities,
    findProcessMode: Int,
    routingMode: Int,
    profileFindProcessModeOff: Boolean = false,
): AppRouteAvailability {
    if (rawMode) {
        return AppRouteAvailability(
            enabled = false,
            unavailableReason = AppRouteUnavailableReason.RawConfigMode,
        )
    }
    if (!coreCapabilities.supportsRunMode(runMode)) {
        return AppRouteAvailability(
            enabled = false,
            unavailableReason = AppRouteUnavailableReason.CoreRunModeUnsupported,
        )
    }
    val warnings = buildList {
        val findProcessDisabled = findProcessMode == MihomoFindProcessModeOff ||
            (findProcessMode == MihomoFindProcessModeFollowProfile && profileFindProcessModeOff)
        if (findProcessDisabled) {
            add(AppRouteRuntimeWarning.FindProcessModeOff)
        }
        if (routingMode != MihomoModeRule) {
            add(AppRouteRuntimeWarning.NonRuleRoutingMode)
        }
    }
    return AppRouteAvailability(
        enabled = true,
        unavailableReason = null,
        warnings = warnings,
    )
}

/** Finds the first enabled app route matching [packageName] case-insensitively. */
internal fun List<AppRouteEntry>.findEnabledAppRouteByPackage(
    packageName: String,
    excludeEntryId: Int? = null,
): AppRouteEntry? {
    val needle = packageName.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return null
    return firstOrNull { entry ->
        entry.enabled &&
            entry.id != excludeEntryId &&
            entry.packageName.trim().lowercase(Locale.ROOT) == needle
    }
}

internal fun MihomoRuleOverrideState.addAppRoute(
    packageName: String,
    appLabel: String,
    targetPolicy: String,
    enabled: Boolean = true,
    remark: String = "",
    targetProfileId: Int? = null,
    targetProfileName: String = "",
): MihomoRuleOverrideState {
    val entry = AppRouteEntry(
        id = nextEntryId(),
        packageName = packageName.trim(),
        appLabel = appLabel.trim(),
        targetPolicy = targetPolicy.trim(),
        enabled = enabled,
        remark = remark.trim(),
        targetProfileId = targetProfileId,
        targetProfileName = targetProfileName.trim(),
    )
    return copy(appRoutes = appRoutes + entry)
}

internal fun MihomoRuleOverrideState.updateAppRoute(entry: AppRouteEntry): MihomoRuleOverrideState =
    copy(appRoutes = appRoutes.map { item -> if (item.id == entry.id) entry else item })

internal fun MihomoRuleOverrideState.deleteAppRoute(id: Int): MihomoRuleOverrideState =
    copy(appRoutes = appRoutes.filterNot { item -> item.id == id })

internal fun MihomoRuleOverrideState.moveAppRoute(id: Int, targetId: Int): MihomoRuleOverrideState {
    val routes = appRoutes.toMutableList()
    val from = routes.indexOfFirst { item -> item.id == id }
    val to = routes.indexOfFirst { item -> item.id == targetId }
    if (from < 0 || to < 0 || from == to) return this
    routes.add(to, routes.removeAt(from))
    return copy(appRoutes = routes)
}

internal fun MihomoRuleOverrideState.shiftAppRoute(id: Int, delta: Int): MihomoRuleOverrideState {
    val target = appRoutes.getOrNull(appRoutes.indexOfFirst { item -> item.id == id } + delta) ?: return this
    return moveAppRoute(id, target.id)
}

internal fun MihomoProfileState?.hasActiveOverrideScript(
    scripts: List<MihomoOverrideScriptState>,
): Boolean {
    if (this == null || disableOverrides || overrideScriptId == DefaultMihomoOverrideScriptId) {
        return false
    }
    return scripts.any { script -> script.id == overrideScriptId && script.content.isNotBlank() }
}

/**
 * Resolves available policy groups and proxy nodes for [profile] without running user rule
 * overrides first, so a stale rule never blocks reading valid targets. Runs the profile's
 * override script when active and not in raw mode; falls back to [source] if script evaluation fails.
 */
internal suspend fun resolveMihomoAppRoutePolicyOptions(
    source: Map<String, Any?>,
    profile: MihomoProfileState?,
    scripts: List<MihomoOverrideScriptState>,
    scriptEngine: MihomoProfileScriptEngine = DefaultMihomoProfileScriptEngine,
): MihomoAppRoutePolicyOptions = withContext(Dispatchers.Default) {
    resolveMihomoAppRoutePolicyOptionsBlocking(source, profile, scripts, scriptEngine)
}

internal fun resolveMihomoAppRoutePolicyOptionsBlocking(
    source: Map<String, Any?>,
    profile: MihomoProfileState?,
    scripts: List<MihomoOverrideScriptState>,
    scriptEngine: MihomoProfileScriptEngine = DefaultMihomoProfileScriptEngine,
): MihomoAppRoutePolicyOptions {
    if (!profile.hasActiveOverrideScript(scripts)) {
        return source.extractMihomoAppRoutePolicyOptions()
    }
    val scripted = try {
        source.applyMihomoProfileScriptOverride(profile, scripts, scriptEngine)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        source
    }
    return scripted.extractMihomoAppRoutePolicyOptions()
}

private fun Map<*, *>.deepCopyYamlMapWithMerge(): LinkedHashMap<String, Any?> {
    val copy = linkedMapOf<String, Any?>()
    mergeYamlInto(copy, this["<<"])
    forEach { (key, value) ->
        val name = key as? String ?: return@forEach
        if (name == "<<") return@forEach
        copy[name] = deepCopyYamlValue(value)
    }
    return copy
}

private fun mergeYamlInto(target: LinkedHashMap<String, Any?>, mergeValue: Any?) {
    when (mergeValue) {
        is Map<*, *> -> {
            mergeValue.deepCopyYamlMapWithMerge().forEach { (key, value) ->
                target.putIfAbsent(key, value)
            }
        }
        is List<*> -> {
            mergeValue.forEach { item -> mergeYamlInto(target, item) }
        }
    }
}

private fun deepCopyYamlValue(value: Any?): Any? = when (value) {
    is Map<*, *> -> value.deepCopyYamlMapWithMerge()
    is List<*> -> ArrayList<Any?>(value.size).apply {
        value.forEach { item -> add(deepCopyYamlValue(item)) }
    }
    else -> value
}

private fun buildCrossProfileProviderPath(
    sourceProfileId: Int,
    providerName: String,
    usedPaths: MutableSet<String>,
): String {
    val asciiSlug = buildString(providerName.length) {
        providerName.forEach { ch ->
            if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-') {
                append(ch)
            } else {
                append('_')
            }
        }
    }.trim('_').take(40)
    val slug = if (asciiSlug.isNotEmpty() && asciiSlug == providerName) {
        asciiSlug
    } else {
        val hash = providerName.stableShortHash()
        if (asciiSlug.isEmpty()) hash else "${asciiSlug}_$hash"
    }
    val base = "./providers/app_route_p${sourceProfileId}_$slug.yaml"
    if (usedPaths.add(base)) return base
    var suffix = 2
    while (true) {
        val candidate = "./providers/app_route_p${sourceProfileId}_${slug}_$suffix.yaml"
        if (usedPaths.add(candidate)) return candidate
        suffix += 1
    }
}

private fun String.stableShortHash(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray(Charsets.UTF_8))
    return digest.take(4).joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
}

private fun String.hasInvalidAppRouteChars(): Boolean =
    ',' in this || '\n' in this || '\r' in this
