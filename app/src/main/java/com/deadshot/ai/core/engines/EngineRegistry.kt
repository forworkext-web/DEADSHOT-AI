package com.deadshot.ai.core.engines

import java.net.URI

enum class EngineReadiness { CANDIDATE, READY, PARTIAL, BLOCKED }
enum class EngineLicenseDisposition { ALLOWLISTED, REVIEW_REQUIRED, PROHIBITED }

data class EngineDescriptor(
    val id: String, val version: String, val platform: String, val minSdk: Int,
    val supportedAbis: Set<String>, val capabilities: Set<String>,
    val sourceUrl: String, val sourceRevision: String, val licenseSpdx: String,
    val artifactSha256: String, val dependencies: Set<String> = emptySet(),
    val permissions: Set<String> = emptySet()
) {
    fun validate() {
        require(Regex("^[a-z][a-z0-9_.-]{2,79}$").matches(id)) { "Engine ID is invalid." }
        require(Regex("^[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][A-Za-z0-9.-]+)?$").matches(version)) {
            "Engine version must use semantic version syntax."
        }
        require(platform.matches(Regex("^[a-z][a-z0-9-]{1,31}$")) && minSdk >= 21) {
            "Engine platform or minimum SDK is invalid."
        }
        require(capabilities.isNotEmpty() && capabilities.all {
            Regex("^[a-z][a-z0-9_.-]{1,79}$").matches(it)
        }) { "Engine capability IDs are invalid." }
        require(sourceUrl.length <= 2048 && trustedSourceUrl(sourceUrl)) {
            "Engine source must be HTTPS on an approved source host."
        }
        require(Regex("^[a-fA-F0-9]{7,40}$").matches(sourceRevision)) {
            "Source revision must be a Git commit SHA."
        }
        require(Regex("^[a-fA-F0-9]{64}$").matches(artifactSha256)) {
            "Artifact SHA-256 is invalid."
        }
        require(licenseSpdx.isNotBlank() && licenseSpdx.length <= 100) { "SPDX license is required." }
        require(dependencies.size <= 64 && permissions.size <= 64) { "Engine manifest is too large." }
    }

    companion object {
        private fun trustedSourceUrl(raw: String): Boolean = runCatching {
            val uri = URI(raw)
            val hostAllowed = uri.host?.lowercase()?.let {
                it in setOf("github.com", "raw.githubusercontent.com", "repo.maven.apache.org", "maven.google.com", "jitpack.io")
            } == true
            uri.scheme.equals("https", true) && uri.userInfo == null && hostAllowed
        }.getOrDefault(false)
    }
}

data class EngineRuntimeEnvironment(
    val sdkInt: Int, val abi: String, val installed: Boolean,
    val installedArtifactSha256: String?, val dependenciesAvailable: Set<String>,
    val grantedPermissions: Set<String>, val securityReviewPassed: Boolean,
    val signatureVerified: Boolean, val healthCheckPassed: Boolean
)

data class EngineAssessment(
    val engineId: String, val version: String, val readiness: EngineReadiness,
    val licenseDisposition: EngineLicenseDisposition, val blockers: List<String>,
    val pendingChecks: List<String>
) {
    val mayActivate: Boolean get() = readiness == EngineReadiness.READY
}

/** Candidate registration is separate from activation; every runtime gate is fail-closed. */
class VersionedEngineRegistry {
    private val descriptors = linkedMapOf<String, EngineDescriptor>()
    private val activeVersions = linkedMapOf<String, String>()

    @Synchronized
    fun registerCandidate(descriptor: EngineDescriptor) {
        descriptor.validate()
        require(descriptors[descriptor.id] == null) { "Engine ID already exists; use a reviewed version migration." }
        descriptors[descriptor.id] = descriptor
    }

    @Synchronized fun get(engineId: String): EngineDescriptor? = descriptors[engineId]
    @Synchronized fun all(): List<EngineDescriptor> = descriptors.values.toList()
    @Synchronized fun activeVersion(engineId: String): String? = activeVersions[engineId]

    fun assess(engineId: String, environment: EngineRuntimeEnvironment): EngineAssessment {
        val descriptor = get(engineId) ?: return EngineAssessment(
            engineId, "", EngineReadiness.BLOCKED, EngineLicenseDisposition.REVIEW_REQUIRED,
            listOf("Engine is not registered."), emptyList()
        )
        val license = licenseDisposition(descriptor.licenseSpdx)
        val blockers = mutableListOf<String>()
        val pending = mutableListOf<String>()
        if (license == EngineLicenseDisposition.PROHIBITED) blockers += "License policy prohibits integration."
        if (!descriptor.platform.equals("android", true)) blockers += "Engine is not an Android runtime."
        if (environment.sdkInt < descriptor.minSdk) blockers += "Device API is below the engine minimum."
        if (descriptor.supportedAbis.isNotEmpty() && environment.abi !in descriptor.supportedAbis) {
            blockers += "Device ABI is not supported."
        }
        if (environment.installed) {
            if (environment.installedArtifactSha256.isNullOrBlank() ||
                !environment.installedArtifactSha256.equals(descriptor.artifactSha256, true)
            ) blockers += "Installed bytes do not match the pinned SHA-256."
        } else pending += "Engine artifact is not installed."
        val missingDependencies = descriptor.dependencies - environment.dependenciesAvailable
        if (missingDependencies.isNotEmpty()) pending += "Missing dependencies: ${missingDependencies.sorted().joinToString(", ")}"
        val missingPermissions = descriptor.permissions - environment.grantedPermissions
        if (missingPermissions.isNotEmpty()) pending += "Owner-granted permissions required: ${missingPermissions.sorted().joinToString(", ")}"
        if (license == EngineLicenseDisposition.REVIEW_REQUIRED) pending += "License requires owner/legal review."
        if (!environment.signatureVerified) pending += "Artifact signature/provenance verification is pending."
        if (!environment.securityReviewPassed) pending += "Security review is pending."
        if (!environment.healthCheckPassed) pending += "Real engine health check is pending."
        val readiness = when {
            blockers.isNotEmpty() -> EngineReadiness.BLOCKED
            pending.isNotEmpty() -> EngineReadiness.PARTIAL
            else -> EngineReadiness.READY
        }
        return EngineAssessment(descriptor.id, descriptor.version, readiness, license, blockers, pending)
    }

    @Synchronized
    fun activate(engineId: String, environment: EngineRuntimeEnvironment): EngineAssessment {
        val assessment = assess(engineId, environment)
        require(assessment.mayActivate) {
            "Engine cannot activate: ${(assessment.blockers + assessment.pendingChecks).joinToString(" ")}"
        }
        activeVersions[engineId] = assessment.version
        return assessment
    }

    @Synchronized fun deactivate(engineId: String) { activeVersions.remove(engineId) }

    private fun licenseDisposition(spdx: String): EngineLicenseDisposition {
        val value = spdx.trim()
        if (value.startsWith("GPL-", true) || value.startsWith("AGPL-", true) ||
            value.equals("SSPL-1.0", true) || value.equals("BUSL-1.1", true)
        ) return EngineLicenseDisposition.PROHIBITED
        return when (value.uppercase()) {
            "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD" ->
                EngineLicenseDisposition.ALLOWLISTED
            else -> EngineLicenseDisposition.REVIEW_REQUIRED
        }
    }
}
