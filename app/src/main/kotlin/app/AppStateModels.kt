// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package app

import androidx.compose.runtime.Stable
import engine.mihomo.BundledCore
import features.resources.ResourceFileCountryMmdbName
import features.resources.ResourceFileCountryMmdbUrl
import features.resources.ResourceFileDirectCidrIpv4Name
import features.resources.ResourceFileDirectCidrIpv4Url
import features.resources.ResourceFileDirectCidrIpv6Name
import features.resources.ResourceFileDirectCidrIpv6Url
import features.resources.ResourceFileMihomoCoreName
import features.resources.ResourceFileAsnName
import features.resources.ResourceFileAsnUrl
import features.resources.ResourceFileGeoIpName
import features.resources.ResourceFileGeoIpUrl
import features.resources.ResourceFileGeoSiteName
import features.resources.ResourceFileGeoSiteUrl
import features.resources.ResourceFileMmdbName
import features.resources.ResourceFileMmdbUrl
import features.resources.ResourceFileSourceCustom
import features.resources.ResourceFileSourceMetaCubeXGithub

@Stable
data class MihomoProfileState(
    val id: Int,
    val name: String,
    val type: MihomoProfileType = MihomoProfileType.File,
    val url: String = "",
    val userAgent: String = DefaultMihomoProfileUserAgent,
    val requestHeaders: Map<String, String>? = null,
    val updateInterval: String = DefaultMihomoProfileUpdateInterval,
    val updateViaProxy: Boolean = false,
    val ageSecretKey: String = "",
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val lastUpdatedAtMillis: Long = 0L,
    val contentPath: String = "",
    val contentSha256: String = "",
    val contentSizeBytes: Long = 0L,
    val subscriptionInfo: MihomoSubscriptionInfo = MihomoSubscriptionInfo(),
    val overrideScriptId: Int = DefaultMihomoOverrideScriptId,
    val disableOverrides: Boolean = false,
    val syncFailed: Boolean = false,
    val ruleOverride: MihomoRuleOverrideState = MihomoRuleOverrideState(),
) {
    val hasContent: Boolean
        get() = contentPath.isNotBlank() && contentSizeBytes > 0L
}

enum class MihomoProfileType(
    val storageValue: Int,
) {
    File(0),
    Url(1),
    ;

    companion object {
        fun fromStorageValue(value: Int): MihomoProfileType {
            return entries.first { type -> type.storageValue == value }
        }
    }
}

@Stable
data class MihomoSubscriptionInfo(
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireAtSeconds: Long = 0L,
) {
    val usedBytes: Long
        get() = uploadBytes + downloadBytes

    val hasTraffic: Boolean
        get() = totalBytes > 0L
}

const val DefaultMihomoProfileId = 0
const val DefaultMihomoProfileUserAgent = "clash.meta"
const val DefaultMihomoProfileUpdateInterval = ""
const val DefaultMihomoOverrideScriptId = 0
const val DefaultMihomoOverrideScript = """const main = (config) => {
  return config
}"""

val DefaultMihomoProfiles = emptyList<MihomoProfileState>()

@Stable
data class MihomoOverrideScriptState(
    val id: Int,
    val name: String,
    val content: String = DefaultMihomoOverrideScript,
    val sourceUrl: String? = null,
    val updateViaProxy: Boolean = false,
)

enum class ResourceFileKind(
    val fileName: String,
) {
    MihomoCore(ResourceFileMihomoCoreName),
    GeoIp(ResourceFileGeoIpName),
    GeoSite(ResourceFileGeoSiteName),
    Mmdb(ResourceFileMmdbName),
    CountryMmdb(ResourceFileCountryMmdbName),
    Asn(ResourceFileAsnName),
    DirectCidrIpv4(ResourceFileDirectCidrIpv4Name),
    DirectCidrIpv6(ResourceFileDirectCidrIpv6Name),
    ;

    val displayName: String
        get() = when (this) {
            MihomoCore -> BundledCore.displayName
            else -> fileName
        }
}

@Stable
data class ResourceFileStatus(
    val exists: Boolean = false,
    val sizeBytes: Long = 0,
    val updatedAtMillis: Long = 0,
    val isBundledCore: Boolean = false,
)

@Stable
data class ResourceFilesStatus(
    val resourceFiles: Map<ResourceFileKind, ResourceFileStatus> = emptyMap(),
)

data class ResourceFileUpdateSource(
    val id: Int,
    val geoIpUrl: String,
    val geoSiteUrl: String,
    val mmdbUrl: String,
    val countryMmdbUrl: String,
    val asnUrl: String,
    val directCidrIpv4Url: String,
    val directCidrIpv6Url: String,
)

val ResourceFileUpdateSources = listOf(
    ResourceFileUpdateSource(
        id = ResourceFileSourceMetaCubeXGithub,
        geoIpUrl = ResourceFileGeoIpUrl,
        geoSiteUrl = ResourceFileGeoSiteUrl,
        mmdbUrl = ResourceFileMmdbUrl,
        countryMmdbUrl = ResourceFileCountryMmdbUrl,
        asnUrl = ResourceFileAsnUrl,
        directCidrIpv4Url = ResourceFileDirectCidrIpv4Url,
        directCidrIpv6Url = ResourceFileDirectCidrIpv6Url,
    ),
)

fun resourceFileUpdateSourceAt(index: Int): ResourceFileUpdateSource {
    return ResourceFileUpdateSources.getOrElse(index) { ResourceFileUpdateSources.first() }
}

fun AppState.nextAvailableMihomoProfileId(): Int {
    val usedIds = mihomoProfiles.mapTo(mutableSetOf()) { profile -> profile.id }
    var candidate = nextMihomoProfileId.coerceAtLeast(1)
    while (candidate in usedIds) {
        candidate += 1
    }
    return candidate
}

fun AppState.nextAvailableMihomoOverrideScriptId(): Int {
    val usedIds = mihomoOverrideScripts.mapTo(mutableSetOf()) { script -> script.id }
    var candidate = nextMihomoOverrideScriptId.coerceAtLeast(1)
    while (candidate in usedIds) {
        candidate += 1
    }
    return candidate
}

fun AppState.resourceFileUpdateSource(): ResourceFileUpdateSource {
    if (resourceFileSource != ResourceFileSourceCustom) {
        return resourceFileUpdateSourceAt(resourceFileSource)
    }
    val fallback = ResourceFileUpdateSources.first()
    return ResourceFileUpdateSource(
        id = ResourceFileSourceCustom,
        geoIpUrl = customResourceFileGeoIpUrl.trim().ifBlank { fallback.geoIpUrl },
        geoSiteUrl = customResourceFileGeoSiteUrl.trim().ifBlank { fallback.geoSiteUrl },
        mmdbUrl = customResourceFileMmdbUrl.trim().ifBlank { fallback.mmdbUrl },
        countryMmdbUrl = customResourceFileCountryMmdbUrl.trim().ifBlank { fallback.countryMmdbUrl },
        asnUrl = customResourceFileAsnUrl.trim().ifBlank { fallback.asnUrl },
        directCidrIpv4Url = customResourceFileDirectCidrIpv4Url.trim().ifBlank { fallback.directCidrIpv4Url },
        directCidrIpv6Url = customResourceFileDirectCidrIpv6Url.trim().ifBlank { fallback.directCidrIpv6Url },
    )
}

fun MihomoProfileState.hasRuntimeRelevantChanges(next: MihomoProfileState): Boolean =
    type != next.type ||
        url != next.url ||
        ageSecretKey != next.ageSecretKey ||
        contentPath != next.contentPath ||
        contentSha256 != next.contentSha256 ||
        contentSizeBytes != next.contentSizeBytes ||
        overrideScriptId != next.overrideScriptId ||
        disableOverrides != next.disableOverrides ||
        // Remarks, IDs and disabled entries never reach the core.
        ruleOverrideRuntimeProjection() != next.ruleOverrideRuntimeProjection()

/** External profile IDs referenced by enabled cross-profile app routes of this profile. */
fun MihomoProfileState.referencedCrossProfileIds(): Set<Int> {
    if (disableOverrides) return emptySet()
    return ruleOverride.appRoutes
        .asSequence()
        .filter { entry ->
            val target = entry.targetPolicy.trim()
            entry.enabled &&
                entry.packageName.isNotBlank() &&
                target.isNotEmpty() &&
                target !in engine.mihomo.MihomoAppRouteBuiltInTargets
        }
        .mapNotNull { entry -> entry.targetProfileId?.takeIf { it != id } }
        .toCollection(linkedSetOf())
}

/**
 * Runtime-relevant fingerprint of a referenced external profile whose nodes or policy groups
 * may be merged into the selected profile during compilation.
 */
data class CrossProfileDependencyFingerprint(
    val profileId: Int,
    val contentSha256: String,
    val contentSizeBytes: Long,
    val overrideScriptId: Int,
    val disableOverrides: Boolean,
    val overrideScriptContent: String?,
)

data class SelectedMihomoProfileRuntimeSnapshot(
    val selectedProfileId: Int,
    val selectedProfile: MihomoProfileState?,
    val externalDependencies: Map<Int, CrossProfileDependencyFingerprint?> = emptyMap(),
)

fun AppState.selectedMihomoProfileRuntimeSnapshot(): SelectedMihomoProfileRuntimeSnapshot {
    val selected = mihomoProfiles.firstOrNull { profile -> profile.id == selectedMihomoProfileId }
        ?: mihomoProfiles.firstOrNull()
    val referencedIds = selected?.referencedCrossProfileIds().orEmpty()
    val dependencies = if (referencedIds.isEmpty()) {
        emptyMap()
    } else {
        val profilesById = mihomoProfiles.associateBy(MihomoProfileState::id)
        val scriptsById = mihomoOverrideScripts.associateBy(MihomoOverrideScriptState::id)
        referencedIds.associateWith { refId ->
            val external = profilesById[refId] ?: return@associateWith null
            val scriptContent = if (!external.disableOverrides && external.overrideScriptId != DefaultMihomoOverrideScriptId) {
                scriptsById[external.overrideScriptId]?.content
            } else {
                null
            }
            CrossProfileDependencyFingerprint(
                profileId = external.id,
                contentSha256 = external.contentSha256,
                contentSizeBytes = external.contentSizeBytes,
                overrideScriptId = external.overrideScriptId,
                disableOverrides = external.disableOverrides,
                overrideScriptContent = scriptContent,
            )
        }
    }
    return SelectedMihomoProfileRuntimeSnapshot(
        selectedProfileId = selectedMihomoProfileId,
        selectedProfile = selected,
        externalDependencies = dependencies,
    )
}

fun SelectedMihomoProfileRuntimeSnapshot.hasRuntimeRelevantChanges(
    next: SelectedMihomoProfileRuntimeSnapshot,
): Boolean {
    if (selectedProfileId != next.selectedProfileId) return false
    val before = selectedProfile ?: return false
    val after = next.selectedProfile ?: return false
    // Every sync writes a new content file; identical content is not a change.
    val comparable = if (before.contentSha256 == after.contentSha256) {
        after.copy(contentPath = before.contentPath)
    } else {
        after
    }
    return before.hasRuntimeRelevantChanges(comparable) ||
        externalDependencies != next.externalDependencies
}

fun ResourceFileUpdateSource.urlFor(kind: ResourceFileKind): String? {
    return when (kind) {
        ResourceFileKind.MihomoCore -> null
        ResourceFileKind.GeoIp -> geoIpUrl.takeUnless { BundledCore.usesRealMmdb }
        ResourceFileKind.GeoSite -> geoSiteUrl
        ResourceFileKind.Mmdb -> mmdbUrl.takeUnless { BundledCore.usesRealMmdb }
        ResourceFileKind.CountryMmdb -> countryMmdbUrl.takeIf { BundledCore.usesRealMmdb }
        ResourceFileKind.Asn -> asnUrl
        ResourceFileKind.DirectCidrIpv4 -> directCidrIpv4Url
        ResourceFileKind.DirectCidrIpv6 -> directCidrIpv6Url
    }
}

fun ResourceFilesStatus.statusOf(kind: ResourceFileKind): ResourceFileStatus {
    return resourceFiles[kind] ?: ResourceFileStatus()
}
