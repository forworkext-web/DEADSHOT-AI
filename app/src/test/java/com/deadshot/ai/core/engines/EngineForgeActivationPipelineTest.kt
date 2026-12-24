package com.deadshot.ai.core.engines

import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineForgeActivationPipelineTest {
    @Test
    fun validSignedArtifactPassesAllGatesAndActivates() = runBlocking {
        val f = Fixture()
        val result = f.pipeline().activate(f.descriptor, f.artifact, f.dependencies, f.signature(), f.device)
        assertEquals(EngineReadiness.READY, result.assessment.readiness)
        assertEquals(0, result.vulnerabilityCount)
        assertEquals("1.0.0", f.registry.getActive("sample_engine")?.version)
        assertTrue(f.installer.promoted)
        assertFalse(f.installer.rolledBack)
    }

    @Test
    fun descriptorTamperingInvalidatesItsSignatureBeforeStaging() = runBlocking {
        val f = Fixture()
        val tampered = f.descriptor.copy(version = "1.0.1")
        val error = runCatching {
            f.pipeline().activate(tampered, f.artifact, f.dependencies, f.signature(), f.device)
        }.exceptionOrNull()
        assertNotNull(error)
        assertFalse(f.installer.staged)
        assertNull(f.registry.getActive("sample_engine"))
    }

    @Test
    fun vulnerableDependencyBlocksBeforeStaging() = runBlocking {
        val f = Fixture(vulnerable = true)
        val error = runCatching {
            f.pipeline().activate(f.descriptor, f.artifact, f.dependencies, f.signature(), f.device)
        }.exceptionOrNull()
        assertNotNull(error)
        assertFalse(f.installer.staged)
        assertNull(f.registry.getActive("sample_engine"))
    }

    @Test
    fun failedHealthCheckRollsBackWithoutChangingTheActiveRegistry() = runBlocking {
        val f = Fixture(healthy = false)
        val error = runCatching {
            f.pipeline().activate(f.descriptor, f.artifact, f.dependencies, f.signature(), f.device)
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(f.installer.staged)
        assertTrue(f.installer.rolledBack)
        assertFalse(f.installer.promoted)
        assertNull(f.registry.getActive("sample_engine"))
    }

    @Test
    fun promotionFailureInvokesRollback() = runBlocking {
        val f = Fixture(promoteFails = true)
        val error = runCatching {
            f.pipeline().activate(f.descriptor, f.artifact, f.dependencies, f.signature(), f.device)
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(f.installer.rolledBack)
        assertNull(f.registry.getActive("sample_engine"))
    }


    @Test
    fun completionFailureRestoresRegistryAndRollsBackPromotedInstall() = runBlocking {
        val f = Fixture(completeFails = true)
        val error = runCatching {
            f.pipeline().activate(f.descriptor, f.artifact, f.dependencies, f.signature(), f.device)
        }.exceptionOrNull()
        assertNotNull(error)
        assertNull(f.registry.getActive("sample_engine"))
        assertTrue(f.installer.rolledBack)
        assertFalse(f.installer.promoted)
    }

    private class Fixture(
        private val vulnerable: Boolean = false,
        healthy: Boolean = true,
        promoteFails: Boolean = false,
        completeFails: Boolean = false
    ) {
        val registry = VersionedEngineRegistry()
        val artifact = File.createTempFile("deadshot-engine-", ".bin").apply {
            writeText("pinned engine payload")
        }
        private val keyPair: KeyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048)
        }.generateKeyPair()
        private val digest = MessageDigest.getInstance("SHA-256")
            .digest(artifact.readBytes()).joinToString("") { "%02x".format(it) }
        val dependencies = listOf(
            EngineDependencyDeclaration(
                "com.example", "engine-runtime", "1.2.3",
                "a".repeat(64), "Apache-2.0"
            )
        )
        val descriptor = EngineDescriptor(
            id = "sample_engine",
            version = "1.0.0",
            platform = "android",
            minSdk = 30,
            supportedAbis = setOf("arm64-v8a"),
            capabilities = setOf("sample.run"),
            sourceUrl = "https://github.com/example/sample-engine",
            sourceRevision = "0123456789abcdef0123456789abcdef01234567",
            licenseSpdx = "Apache-2.0",
            artifactSha256 = digest,
            dependencies = setOf(dependencies.single().coordinate)
        )
        val device = EngineRuntimeEnvironment(
            sdkInt = 30, abi = "arm64-v8a", installed = false,
            installedArtifactSha256 = null, dependenciesAvailable = emptySet(),
            grantedPermissions = emptySet(), securityReviewPassed = false,
            signatureVerified = false, healthCheckPassed = false
        )
        val installer = FakeInstaller(healthy, promoteFails, completeFails)

        init { registry.registerCandidate(descriptor) }

        fun signature(): EngineForgeSignatureEnvelope {
            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(keyPair.private)
            signer.update(EngineForgeSignaturePayload.canonicalBytes(descriptor))
            return EngineForgeSignatureEnvelope(
                "release-key-1", Base64.getEncoder().encodeToString(signer.sign())
            )
        }

        fun pipeline(): EngineForgeActivationPipeline {
            val scanner = OsvDependencyScanner(transport = OsvQueryBatchTransport { values ->
                values.map {
                    if (vulnerable) listOf(OsvVulnerabilityId("GHSA-test-0000-0000", null))
                    else emptyList()
                }
            })
            val verifier = EngineForgeRsaSignatureVerifier(
                mapOf("release-key-1" to Base64.getEncoder().encodeToString(keyPair.public.encoded))
            )
            return EngineForgeActivationPipeline(
                registry, EngineDependencyPolicyScanner(), scanner, verifier, installer
            )
        }
    }

    private class FakeInstaller(
        private val healthy: Boolean,
        private val promoteFails: Boolean,
        private val completeFails: Boolean
    ) : EngineForgeInstallAdapter {
        var staged = false
        var promoted = false
        var rolledBack = false

        override suspend fun stage(
            descriptor: EngineDescriptor,
            artifact: File
        ): EngineForgeStagedInstall {
            staged = true
            return EngineForgeStagedInstall("staged-${descriptor.id}-${descriptor.version}")
        }

        override suspend fun healthCheck(
            staged: EngineForgeStagedInstall,
            descriptor: EngineDescriptor
        ): Boolean = healthy

        override suspend fun promote(staged: EngineForgeStagedInstall) {
            if (promoteFails) error("Simulated atomic promotion failure.")
            promoted = true
        }

        override suspend fun rollback(staged: EngineForgeStagedInstall) {
            rolledBack = true
            promoted = false
        }

        override suspend fun complete(staged: EngineForgeStagedInstall) {
            if (completeFails) error("Simulated transaction cleanup failure.")
        }
    }
}
