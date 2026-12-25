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
class VersionedEngineRegistry(
    private val persistence: EngineRegistryPersistence? = null
) {
    // Every reviewed version is retained. Activation is a separate pointer so a
    // failed upgrade never overwrites the last known-good engine version.
    private val descriptors = linkedMapOf<String, LinkedHashMap<String, EngineDescriptor>>()
    private val activeVersions = linkedMapOf<String, String>()
    @Volatile private var restoreWarning: String? = null

    init {
        val stored = runCatching { persistence?.load() }.getOrElse {
            restoreWarning = "Saved engine registry could not be read: ${it.message ?: "invalid data"}"
            null
        }
        if (stored != null) {
            runCatching { restoreSnapshot(stored) }.onFailure { error ->
                descriptors.clear()
                activeVersions.clear()
                restoreWarning = "Saved engine registry failed validation: ${error.message ?: "invalid data"}"
            }
        }
    }

    fun persistenceWarning(): String? = restoreWarning

    private fun restoreSnapshot(snapshot: EngineRegistrySnapshot) {
        require(snapshot.candidates.size <= MAX_CANDIDATES) { "Saved engine registry has too many candidates." }
        snapshot.candidates.forEach { descriptor ->
            descriptor.validate()
            val versions = descriptors.getOrPut(descriptor.id) { linkedMapOf() }
            require(descriptor.version !in versions) { "Saved engine registry has duplicate versions." }
            versions[descriptor.version] = descriptor
        }
        snapshot.activeVersions.forEach { (engineId, version) ->
            require(descriptors[engineId]?.containsKey(version) == true) {
                "Saved active engine version does not exist in the candidate registry."
            }
            activeVersions[engineId] = version
        }
    }

    private fun persistSnapshot() {
        persistence?.save(
            EngineRegistrySnapshot(
                candidates = descriptors.values.flatMap { it.values },
                activeVersions = activeVersions.toMap()
            )
        )
        restoreWarning = null
    }

    private companion object {
        const val MAX_CANDIDATES = 128
    }

    @Synchronized
    fun registerCandidate(descriptor: EngineDescriptor) {
        descriptor.validate()
        val versions = descriptors.getOrPut(descriptor.id) { linkedMapOf() }
        require(descriptor.version !in versions) {
            "Engine version already exists; candidate versions must be immutable."
        }
        versions[descriptor.version] = descriptor
        try {
            require(all().size <= MAX_CANDIDATES) { "Engine registry candidate count exceeds its limit." }
            persistSnapshot()
        } catch (error: Exception) {
            versions.remove(descriptor.version)
            if (versions.isEmpty()) descriptors.remove(descriptor.id)
            throw error
        }
    }

    /** Returns the newest staged candidate, whether or not it is active yet. */
    @Synchronized
    fun get(engineId: String): EngineDescriptor? = descriptors[engineId]?.values?.lastOrNull()

    @Synchronized
    fun get(engineId: String, version: String): EngineDescriptor? = descriptors[engineId]?.get(version)

    /** Returns only the version that has passed every activation gate. */
    @Synchronized
    fun getActive(engineId: String): EngineDescriptor? =
        activeVersions[engineId]?.let { version -> descriptors[engineId]?.get(version) }

    @Synchronized fun all(): List<EngineDescriptor> = descriptors.values.flatMap { it.values }
    @Synchronized fun versions(engineId: String): List<String> = descriptors[engineId]?.keys?.toList().orEmpty()
    @Synchronized fun activeVersion(engineId: String): String? = activeVersions[engineId]

    fun assess(
        engineId: String,
        environment: EngineRuntimeEnvironment,
        version: String? = null
    ): EngineAssessment {
        val descriptor = if (version == null) get(engineId) else get(engineId, version)
        descriptor ?: return EngineAssessment(
            engineId, version.orEmpty(), EngineReadiness.BLOCKED, EngineLicenseDisposition.REVIEW_REQUIRED,
            listOf(if (version == null) "Engine is not registered." else "Engine version is not registered."), emptyList()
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
    fun activate(
        engineId: String,
        environment: EngineRuntimeEnvironment,
        version: String? = null
    ): EngineAssessment {
        val assessment = assess(engineId, environment, version)
        require(assessment.mayActivate) {
            "Engine cannot activate: ${(assessment.blockers + assessment.pendingChecks).joinToString(" ")}"
        }
        val previous = activeVersions.put(engineId, assessment.version)
        try {
            persistSnapshot()
        } catch (error: Exception) {
            if (previous == null) activeVersions.remove(engineId) else activeVersions[engineId] = previous
            throw error
        }
        return assessment
    }

    @Synchronized
    fun deactivate(engineId: String) {
        val previous = activeVersions.remove(engineId) ?: return
        try {
            persistSnapshot()
        } catch (error: Exception) {
            activeVersions[engineId] = previous
            throw error
        }
    }

    /**
     * Transaction compensation used only after a downstream activation commit
     * fails. The target must already be a registered immutable version.
     */
    @Synchronized
    fun restoreActiveVersion(engineId: String, version: String?) {
        if (version != null) {
            require(descriptors[engineId]?.containsKey(version) == true) {
                "Cannot restore an engine version that is not registered."
            }
        }
        val previous = activeVersions[engineId]
        if (previous == version) return
        if (version == null) activeVersions.remove(engineId) else activeVersions[engineId] = version
        try {
            persistSnapshot()
        } catch (error: Exception) {
            if (previous == null) activeVersions.remove(engineId) else activeVersions[engineId] = previous
            throw error
        }
    }

    private fun licenseDisposition(spdx: String): EngineLicenseDisposition {
        // Copyleft, source-available, commercial and unknown licenses are not
        // automatically rejected. They require explicit legal/owner review before
        // activation; only the narrow permissive allowlist is auto-approved.
        val value = spdx.trim()
        return when (value.uppercase()) {
            "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD" ->
                EngineLicenseDisposition.ALLOWLISTED
            else -> EngineLicenseDisposition.REVIEW_REQUIRED
        }
    }
}
