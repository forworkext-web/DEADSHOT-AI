package com.deadshot.ai.core.engines

import java.net.URI
import java.util.Locale

/**
 * Fail-closed preflight for Engine Forge source intake.
 *
 * This class validates provenance metadata only. It does not download source,
 * follow redirects, resolve dependencies, execute build scripts or install an
 * engine. Those operations must remain in a disposable worker with separate
 * network, filesystem, CPU and time limits.
 */
data class EngineSourceIntakeRequest(
    val repositoryUrl: String,
    val commitSha: String,
    val declaredSpdxLicense: String,
    val maximumSourceBytes: Long
)

data class EngineSourceIntakeAssessment(
    val accepted: Boolean,
    val canonicalRepositoryUrl: String?,
    val pinnedCommitSha: String?,
    val declaredSpdxLicense: String?,
    val maximumSourceBytes: Long,
    val blockers: List<String>
)

/** Validates immutable GitHub source identity before any future acquisition step. */
class EngineSourceIntakePolicy(
    private val maximumAllowedBytes: Long = DEFAULT_MAX_SOURCE_BYTES
) {
    init {
        require(maximumAllowedBytes in 1..HARD_MAX_SOURCE_BYTES) {
            "Engine Forge source limit must be between 1 byte and 500 MiB."
        }
    }

    fun assess(request: EngineSourceIntakeRequest): EngineSourceIntakeAssessment {
        val blockers = mutableListOf<String>()
        val repository = parseRepositoryUrl(request.repositoryUrl)
        if (repository == null) blockers += "source_url_not_an_approved_pinned_github_repository"

        val sha = request.commitSha.trim().lowercase(Locale.ROOT)
            .takeIf { FULL_COMMIT_SHA.matches(it) }
        if (sha == null) blockers += "source_revision_must_be_a_full_40_character_commit_sha"

        val license = request.declaredSpdxLicense.trim()
            .takeIf { it.length in 1..MAX_LICENSE_LENGTH && SPDX_TOKEN.matches(it) }
        if (license == null) blockers += "declared_spdx_license_is_missing_or_malformed"

        if (request.maximumSourceBytes !in 1..maximumAllowedBytes) {
            blockers += "source_size_limit_exceeds_policy"
        }

        return EngineSourceIntakeAssessment(
            accepted = blockers.isEmpty(),
            canonicalRepositoryUrl = repository,
            pinnedCommitSha = sha,
            declaredSpdxLicense = license,
            maximumSourceBytes = request.maximumSourceBytes,
            blockers = blockers
        )
    }

    private fun parseRepositoryUrl(raw: String): String? = runCatching {
        if (raw.isBlank() || raw.length > MAX_URL_LENGTH) return null
        val uri = URI(raw.trim()).normalize()
        val host = uri.host?.lowercase(Locale.ROOT)
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            host != GITHUB_HOST ||
            uri.userInfo != null ||
            uri.port != -1 ||
            uri.query != null ||
            uri.fragment != null
        ) return null

        val path = uri.path ?: return null
        if (!REPOSITORY_PATH.matches(path)) return null
        "https://$GITHUB_HOST" + path.removeSuffix(".git")
    }.getOrNull()

    private companion object {
        const val GITHUB_HOST = "github.com"
        const val MAX_URL_LENGTH = 2048
        const val MAX_LICENSE_LENGTH = 100
        const val DEFAULT_MAX_SOURCE_BYTES = 100L * 1024L * 1024L
        const val HARD_MAX_SOURCE_BYTES = 500L * 1024L * 1024L
        val FULL_COMMIT_SHA = Regex("^[0-9a-f]{40}$")
        val REPOSITORY_PATH = Regex("^/[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}(?:\\.git)?$")
        val SPDX_TOKEN = Regex("^[A-Za-z0-9][A-Za-z0-9.+-]{0,99}$")
    }
}
