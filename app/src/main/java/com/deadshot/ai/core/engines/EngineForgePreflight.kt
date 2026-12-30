package com.deadshot.ai.core.engines

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Deterministic dependency admission checks for Engine Forge.
 *
 * This is a pre-build policy gate, not a vulnerability database. It rejects
 * unpinned or unverifiable dependency declarations before a sandbox build.
 * A later scanner may add CVE intelligence without weakening these checks.
 */
data class EngineDependencyDeclaration(
    val group: String,
    val artifact: String,
    val version: String,
    val sha256: String?,
    val licenseSpdx: String?
) {
    val coordinate: String get() = "$group:$artifact:$version"
}

data class EngineDependencyScanReport(
    val accepted: Boolean,
    val checkedCount: Int,
    val blockers: List<String>
)

class EngineDependencyPolicyScanner(
    private val allowedLicenses: Set<String> = DEFAULT_ALLOWED_LICENSES
) {
    fun scan(dependencies: List<EngineDependencyDeclaration>): EngineDependencyScanReport {
        val blockers = mutableListOf<String>()
        if (dependencies.size > MAX_DEPENDENCIES) {
            blockers += "dependency_count_exceeds_policy_limit"
        }
        if (dependencies.map { it.coordinate }.distinct().size != dependencies.size) {
            blockers += "duplicate_dependency_coordinates"
        }
        dependencies.take(MAX_DEPENDENCIES).forEachIndexed { index, dependency ->
            val prefix = "dependency[$index]"
            if (!TOKEN.matches(dependency.group) || !TOKEN.matches(dependency.artifact)) {
                blockers += "$prefix-invalid-coordinate"
            }
            if (!PINNED_VERSION.matches(dependency.version) || dependency.version.contains("snapshot", ignoreCase = true) || dependency.version.startsWith("latest", ignoreCase = true)) {
                blockers += "$prefix-version-is-not-immutable"
            }
            if (dependency.sha256?.matches(SHA256) != true) {
                blockers += "$prefix-sha256-is-missing-or-invalid"
            }
            val license = dependency.licenseSpdx?.trim()
            if (license.isNullOrBlank()) {
                blockers += "$prefix-license-is-missing"
            } else if (license !in allowedLicenses) {
                blockers += "$prefix-license-requires-owner-review"
            }
        }
        return EngineDependencyScanReport(
            accepted = blockers.isEmpty(),
            checkedCount = minOf(dependencies.size, MAX_DEPENDENCIES),
            blockers = blockers
        )
    }

    private companion object {
        const val MAX_DEPENDENCIES = 512
        val TOKEN = Regex("^[A-Za-z0-9_.-]{1,128}$")
        val PINNED_VERSION = Regex("^[0-9A-Za-z][0-9A-Za-z_.-]{0,63}$")
        val SHA256 = Regex("(?i)^[a-f0-9]{64}$")
        val DEFAULT_ALLOWED_LICENSES = setOf("MIT", "Apache-2.0", "BSD-2-Clause", "BSD-3-Clause", "ISC", "0BSD")
    }
}

data class EngineArtifactAttestation(
    val engineId: String,
    val version: String,
    val canonicalPath: String,
    val sizeBytes: Long,
    val sha256: String,
    val matchesDescriptor: Boolean
)

/**
 * Computes a byte-level artifact receipt against an immutable EngineDescriptor.
 * It does not claim signature verification, malware scanning, or a successful
 * isolated build; those remain separate release gates.
 */
class EngineArtifactIntegrityAttestor(
    private val maximumArtifactBytes: Long = DEFAULT_MAX_ARTIFACT_BYTES
) {
    init {
        require(maximumArtifactBytes in 1..HARD_MAX_ARTIFACT_BYTES)
    }

    @Throws(IOException::class)
    fun attest(descriptor: EngineDescriptor, artifact: File): EngineArtifactAttestation {
        descriptor.validate()
        val file = artifact.canonicalFile
        require(file.isFile && file.canRead()) { "Engine artifact must be a readable regular file." }
        val size = file.length()
        require(size in 1..maximumArtifactBytes) { "Engine artifact size is outside the configured policy." }

        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            var consumed = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                consumed += count
                require(consumed <= maximumArtifactBytes) {
                    "Engine artifact grew beyond the configured size limit while hashing."
                }
                digest.update(buffer, 0, count)
            }
            require(consumed == size && file.length() == size) {
                "Engine artifact changed while its integrity receipt was being calculated."
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return EngineArtifactAttestation(
            engineId = descriptor.id,
            version = descriptor.version,
            canonicalPath = file.path,
            sizeBytes = size,
            sha256 = actual,
            matchesDescriptor = actual.equals(descriptor.artifactSha256, ignoreCase = true)
        )
    }

    private companion object {
        const val BUFFER_BYTES = 128 * 1024
        const val DEFAULT_MAX_ARTIFACT_BYTES = 500L * 1024L * 1024L
        const val HARD_MAX_ARTIFACT_BYTES = 2L * 1024L * 1024L * 1024L
    }
}
