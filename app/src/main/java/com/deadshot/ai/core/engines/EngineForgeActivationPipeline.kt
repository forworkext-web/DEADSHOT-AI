package com.deadshot.ai.core.engines

import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class EngineForgeSignatureEnvelope(
    val keyId: String,
    val signatureBase64: String
)

/** Canonical bytes signed by the trusted engine release key. */
object EngineForgeSignaturePayload {
    fun canonicalBytes(descriptor: EngineDescriptor): ByteArray {
        descriptor.validate()
        return buildString {
            fun field(name: String, value: String) {
                append(name).append('=').append(value.length).append(':').append(value).append(10.toChar())
            }
            field("engine_id", descriptor.id)
            field("version", descriptor.version)
            field("platform", descriptor.platform)
            field("min_sdk", descriptor.minSdk.toString())
            field("source_url", descriptor.sourceUrl)
            field("source_revision", descriptor.sourceRevision.lowercase())
            field("license_spdx", descriptor.licenseSpdx)
            field("artifact_sha256", descriptor.artifactSha256.lowercase())
            descriptor.supportedAbis.sorted().forEach { field("abi", it) }
            descriptor.capabilities.sorted().forEach { field("capability", it) }
            descriptor.dependencies.sorted().forEach { field("dependency", it) }
            descriptor.permissions.sorted().forEach { field("permission", it) }
        }.toByteArray(Charsets.UTF_8)
    }
}

/** Verifies RSA signatures only against public keys pinned by key ID in the app. */
class EngineForgeRsaSignatureVerifier(
    private val trustedPublicKeysBase64: Map<String, String>
) {
    fun verify(descriptor: EngineDescriptor, envelope: EngineForgeSignatureEnvelope): Boolean =
        runCatching {
            require(envelope.keyId.matches(Regex("^[A-Za-z0-9._-]{1,80}$")))
            require(envelope.signatureBase64.length in 16..8192)
            val publicKeyBytes = Base64.getDecoder().decode(
                trustedPublicKeysBase64[envelope.keyId]
                    ?: throw IllegalArgumentException("Engine signing key is not trusted.")
            )
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(publicKeyBytes))
            Signature.getInstance("SHA256withRSA").run {
                initVerify(publicKey)
                update(EngineForgeSignaturePayload.canonicalBytes(descriptor))
                verify(Base64.getDecoder().decode(envelope.signatureBase64))
            }
        }.getOrDefault(false)
}

data class EngineForgeStagedInstall(val opaqueId: String)

/**
 * Application-owned adapter boundary. Implementations may stage approved engine
 * data/resources only; they must not execute downloaded source or load arbitrary
 * native libraries from an untrusted repository.
 */
interface EngineForgeInstallAdapter {
    suspend fun stage(descriptor: EngineDescriptor, artifact: File): EngineForgeStagedInstall
    suspend fun healthCheck(staged: EngineForgeStagedInstall, descriptor: EngineDescriptor): Boolean
    suspend fun promote(staged: EngineForgeStagedInstall)
    suspend fun rollback(staged: EngineForgeStagedInstall)
    /** Releases transaction bookkeeping only after registry activation commits. */
    suspend fun complete(staged: EngineForgeStagedInstall) {}
}

data class EngineForgeActivationResult(
    val engineId: String,
    val version: String,
    val artifactSha256: String,
    val dependencyCount: Int,
    val vulnerabilityCount: Int,
    val assessment: EngineAssessment
)

/**
 * Fail-closed activation transaction: immutable candidate -> artifact integrity
 * -> exact dependency set and hash/licence policy -> OSV -> trusted signature ->
 * staged install -> runtime health -> promote -> registry activation.
 * A failure after staging rolls the adapter back and never advances the registry.
 */
class EngineForgeActivationPipeline(
    private val registry: VersionedEngineRegistry,
    private val dependencyPolicy: EngineDependencyPolicyScanner,
    private val vulnerabilityScanner: OsvDependencyScanner,
    private val signatureVerifier: EngineForgeRsaSignatureVerifier,
    private val installer: EngineForgeInstallAdapter,
    private val artifactAttestor: EngineArtifactIntegrityAttestor = EngineArtifactIntegrityAttestor()
) {
    suspend fun activate(
        descriptor: EngineDescriptor,
        artifact: File,
        dependencyDeclarations: List<EngineDependencyDeclaration>,
        signature: EngineForgeSignatureEnvelope,
        device: EngineRuntimeEnvironment
    ): EngineForgeActivationResult {
        descriptor.validate()
        require(descriptor.sourceRevision.matches(Regex("(?i)^[a-f0-9]{40}$"))) {
            "Engine source must be pinned to a full 40-character Git commit SHA."
        }
        require(registry.get(descriptor.id, descriptor.version) == descriptor) {
            "The exact immutable descriptor must be registered before activation."
        }

        val artifactReceipt = artifactAttestor.attest(descriptor, artifact)
        require(artifactReceipt.matchesDescriptor) {
            "Built artifact SHA-256 differs from the immutable engine descriptor."
        }

        val declaredCoordinates = dependencyDeclarations.map { it.coordinate }.toSet()
        require(declaredCoordinates.size == dependencyDeclarations.size &&
            declaredCoordinates == descriptor.dependencies) {
            "Dependency inventory differs from the signed engine descriptor."
        }
        val policy = dependencyPolicy.scan(dependencyDeclarations)
        require(policy.accepted) {
            "Dependency policy rejected the engine: ${policy.blockers.joinToString()}"
        }

        val osv = if (dependencyDeclarations.isEmpty()) null else {
            vulnerabilityScanner.scan(dependencyDeclarations.map {
                EngineMavenDependency(it.group, it.artifact, it.version)
            })
        }
        require(osv == null || osv.vulnerabilityCount == 0) {
            "OSV reported ${osv?.vulnerabilityCount ?: 0} known dependency vulnerabilities."
        }
        require(signatureVerifier.verify(descriptor, signature)) {
            "Engine signature is missing, invalid or signed by an untrusted key."
        }

        val previousActiveVersion = registry.activeVersion(descriptor.id)
        val staged = installer.stage(descriptor, artifact)
        var registryActivated = false
        try {
            require(installer.healthCheck(staged, descriptor)) {
                "Staged engine failed its allowlisted runtime health check."
            }
            val environment = device.copy(
                installed = true,
                installedArtifactSha256 = artifactReceipt.sha256,
                dependenciesAvailable = device.dependenciesAvailable + declaredCoordinates,
                securityReviewPassed = true,
                signatureVerified = true,
                healthCheckPassed = true
            )
            val assessment = registry.assess(descriptor.id, environment, descriptor.version)
            require(assessment.readiness == EngineReadiness.READY && assessment.mayActivate) {
                "Engine activation gates did not pass: ${(assessment.blockers + assessment.pendingChecks).joinToString()}"
            }

            installer.promote(staged)
            val activated = registry.activate(descriptor.id, environment, descriptor.version)
            registryActivated = true
            installer.complete(staged)
            return EngineForgeActivationResult(
                engineId = descriptor.id,
                version = descriptor.version,
                artifactSha256 = artifactReceipt.sha256,
                dependencyCount = policy.checkedCount,
                vulnerabilityCount = osv?.vulnerabilityCount ?: 0,
                assessment = activated
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                if (registryActivated) {
                    runCatching { registry.restoreActiveVersion(descriptor.id, previousActiveVersion) }
                }
                runCatching { installer.rollback(staged) }
            }
            throw cancelled
        } catch (error: Exception) {
            withContext(NonCancellable) {
                if (registryActivated) {
                    runCatching { registry.restoreActiveVersion(descriptor.id, previousActiveVersion) }
                        .onFailure { restoreError -> error.addSuppressed(restoreError) }
                }
                runCatching { installer.rollback(staged) }
                    .onFailure { rollbackError -> error.addSuppressed(rollbackError) }
            }
            throw error
        }
    }
}
