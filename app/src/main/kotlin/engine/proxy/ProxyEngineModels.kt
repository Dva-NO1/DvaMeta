// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package engine.proxy

import android.content.Intent
import app.AppState
import engine.root.runtime.model.RootRuntimeOwner
import engine.root.runtime.model.RootRuntimeSnapshot
import engine.mihomo.raw.MihomoRawConfigCheckResult
import engine.mihomo.raw.MihomoRawConfigSnapshot
import engine.mihomo.raw.usesRawMihomoConfig
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException

/** Asks the user for VPN consent; returns whether it was granted. */
typealias VpnPermissionRequester = suspend (Intent) -> Boolean

/** Used by entry points that cannot show the system VPN consent dialog. */
val DenyVpnPermission: VpnPermissionRequester = { false }

internal data class ProxyEngineStartRequest(
    val appState: AppState,
    val rawConfig: MihomoRawConfigSnapshot? = null,
    val rawConfigCheck: MihomoRawConfigCheckResult? = null,
    val preparedMihomoProfileBytes: ByteArray? = null,
)

internal fun ProxyEngineStartRequest.prepareNormalMihomoProfile(
    resolveAppState: (AppState) -> AppState,
    buildProfileBytes: (AppState) -> ByteArray,
): ProxyEngineStartRequest {
    if (appState.usesRawMihomoConfig()) return this
    val resolvedAppState = resolveAppState(appState)
    val profileBytes = buildProfileBytes(resolvedAppState)
    return copy(
        appState = resolvedAppState,
        preparedMihomoProfileBytes = profileBytes,
    )
}

/** Why a changed profile did not reach the running core the ordinary way. */
internal enum class ProfileApplyFailure {
    /** Compiling, publishing or reaching the core failed before it was asked; it runs what it ran. */
    NotPrepared,

    /** The core parsed the new configuration and refused it; it runs what it ran. */
    Rejected,

    /** The request was sent and no answer arrived, so either configuration may be running. */
    Unconfirmed,

    /** The core runs the new configuration, but the runtime file still holds the old one. */
    RuntimeFileNotSaved,
}

/**
 * A hot reload that did not complete. The service is never restarted because of it: [failure]
 * tells what the core is running now.
 */
internal class ProfileApplyException(
    val failure: ProfileApplyFailure,
    cause: Throwable,
) : IllegalStateException(cause.message, cause)

/**
 * Latest hot-reload failure for a selected profile, kept in memory for in-page feedback until the
 * next successful apply, profile switch, service stop, or explicit dismissal.
 */
internal data class ProfileApplyFailureNotice(
    val profileId: Int,
    val failure: ProfileApplyFailure,
    val detail: String,
    val sequence: Long,
)

internal class ProfileApplyFeedbackState {
    private val mutableFailure = MutableStateFlow<ProfileApplyFailureNotice?>(null)
    private val nextSequence = AtomicLong(0L)

    val failure: StateFlow<ProfileApplyFailureNotice?> = mutableFailure.asStateFlow()

    fun recordFailure(profileId: Int, failure: ProfileApplyFailure, cause: Throwable?) {
        mutableFailure.value = ProfileApplyFailureNotice(
            profileId = profileId,
            failure = failure,
            detail = sanitizeProfileApplyFailureDetail(cause),
            sequence = nextSequence.incrementAndGet(),
        )
    }

    fun clear(profileId: Int? = null) {
        if (profileId == null || mutableFailure.value?.profileId == profileId) {
            mutableFailure.value = null
        }
    }
}

/**
 * Produces a concise, single-line UI error detail that never quotes multi-line YAML snippets,
 * AGE keys, bearer tokens, passwords, or private config excerpts.
 */
internal fun sanitizeProfileApplyFailureDetail(cause: Throwable?): String {
    if (cause == null) return "unknown"
    val raw = if (cause is MarkedYamlEngineException) {
        val problem = cause.problem.orEmpty().trim()
        val line = cause.problemMark.orElse(null)?.let { mark -> "line ${mark.line + 1}" }
        when {
            problem.isNotEmpty() && line != null -> "$problem ($line)"
            problem.isNotEmpty() -> problem
            line != null -> "YAML syntax error ($line)"
            else -> ""
        }
    } else {
        cause.message.orEmpty()
            .lineSequence()
            .map(String::trim)
            .firstOrNull(String::isNotEmpty)
            .orEmpty()
    }
    val redacted = raw
        .replace(AgeSecretKeyPattern, RedactedPlaceholder)
        .replace(BearerTokenPattern, "Bearer $RedactedPlaceholder")
        .replace(SensitiveAssignmentPattern, "$1$2$RedactedPlaceholder")
        .replace(WhitespaceRunPattern, " ")
        .trim()
    val summary = when {
        redacted.isEmpty() -> cause.javaClass.simpleName.ifBlank { "unknown" }
        redacted.length > MaxProfileApplyDetailLength ->
            redacted.take(MaxProfileApplyDetailLength - 1).trimEnd() + "…"
        else -> redacted
    }
    return summary
}

private const val MaxProfileApplyDetailLength = 160
private const val RedactedPlaceholder = "<redacted>"
private val AgeSecretKeyPattern = Regex("AGE-SECRET-KEY-1[A-Za-z0-9]+", RegexOption.IGNORE_CASE)
private val BearerTokenPattern = Regex("\\bBearer\\s+\\S+", RegexOption.IGNORE_CASE)
private val SensitiveAssignmentPattern = Regex(
    "\\b(password|passwd|secret|token|private[-_]?key|uuid|age[-_]?secret[-_]?key)\\b(\\s*[:=]\\s*)(\\S+)",
    RegexOption.IGNORE_CASE,
)
private val WhitespaceRunPattern = Regex("\\s+")

data class ProxyEngineStatus(
    val running: Boolean,
    val runMode: Int? = null,
    val appState: AppState? = null,
    val rootSnapshot: RootRuntimeSnapshot? = null,
) {
    companion object {
        fun fromRootSnapshot(
            localOwner: RootRuntimeOwner,
            runMode: Int,
            snapshot: RootRuntimeSnapshot,
        ): ProxyEngineStatus = ProxyEngineStatus(
            running = snapshot.owner == localOwner && snapshot.running,
            runMode = runMode,
            rootSnapshot = snapshot,
        )
    }
}
