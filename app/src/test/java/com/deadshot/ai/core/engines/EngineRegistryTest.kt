package com.deadshot.ai.core.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRegistryTest {
    private class MemoryRegistryStore : EngineRegistryPersistence {
        var snapshot = EngineRegistrySnapshot()
        var failWrites = false
        override fun load(): EngineRegistrySnapshot = snapshot
        override fun save(snapshot: EngineRegistrySnapshot) {
            check(!failWrites) { "simulated persistence failure" }
            this.snapshot = snapshot
        }
    }

    private val descriptor = EngineDescriptor(
        id = "photo-color-engine", version = "1.0.0", platform = "android", minSdk = 30,
        supportedAbis = setOf("arm64-v8a"), capabilities = setOf("photo.crop", "photo.color-grade"),
        sourceUrl = "https://github.com/example/photo-engine", sourceRevision = "abcdef1234567890",
        licenseSpdx = "Apache-2.0", artifactSha256 = "a".repeat(64),
        dependencies = setOf("android.graphics")
    )
    private fun readyEnvironment() = EngineRuntimeEnvironment(
        sdkInt = 30, abi = "arm64-v8a", installed = true,
        installedArtifactSha256 = "a".repeat(64), dependenciesAvailable = setOf("android.graphics"),
        grantedPermissions = emptySet(), securityReviewPassed = true, signatureVerified = true,
        healthCheckPassed = true
    )

    @Test fun candidateIsNotActiveBeforeAllGatesPass() {
        val registry = VersionedEngineRegistry()
        registry.registerCandidate(descriptor)
        assertEquals(null, registry.activeVersion(descriptor.id))
        val assessment = registry.assess(descriptor.id, readyEnvironment().copy(installed = false))
        assertEquals(EngineReadiness.PARTIAL, assessment.readiness)
        assertFalse(assessment.mayActivate)
    }

    @Test fun verifiedEngineCanBeActivated() {
        val registry = VersionedEngineRegistry()
        registry.registerCandidate(descriptor)
        assertEquals(EngineReadiness.READY, registry.activate(descriptor.id, readyEnvironment()).readiness)
        assertEquals("1.0.0", registry.activeVersion(descriptor.id))
    }

    @Test fun copyleftLicenseRequiresReviewRatherThanBeingSilentlyRejectedOrAllowed() {
        val registry = VersionedEngineRegistry()
        registry.registerCandidate(descriptor.copy(licenseSpdx = "AGPL-3.0"))
        val result = registry.assess(descriptor.id, readyEnvironment())
        assertEquals(EngineReadiness.PARTIAL, result.readiness)
        assertEquals(EngineLicenseDisposition.REVIEW_REQUIRED, result.licenseDisposition)
        assertFalse(result.mayActivate)
        assertTrue(result.pendingChecks.any { it.contains("License") })
    }

    @Test fun artifactTamperingBlocksActivation() {
        val registry = VersionedEngineRegistry()
        registry.registerCandidate(descriptor)
        assertEquals(EngineReadiness.BLOCKED, registry.assess(
            descriptor.id, readyEnvironment().copy(installedArtifactSha256 = "b".repeat(64))
        ).readiness)
    }

    @Test fun multipleImmutableVersionsCanBeStagedAndSelectedWithoutReplacingActiveVersion() {
        val registry = VersionedEngineRegistry()
        registry.registerCandidate(descriptor)
        registry.activate(descriptor.id, readyEnvironment())
        registry.registerCandidate(descriptor.copy(version = "1.1.0", artifactSha256 = "b".repeat(64)))
        assertEquals(listOf("1.0.0", "1.1.0"), registry.versions(descriptor.id))
        assertEquals("1.0.0", registry.activeVersion(descriptor.id))
        assertEquals("1.1.0", registry.get(descriptor.id)!!.version)
        assertEquals("1.0.0", registry.getActive(descriptor.id)!!.version)
        assertEquals("1.0.0", registry.get(descriptor.id, "1.0.0")!!.version)
        assertEquals(EngineReadiness.BLOCKED, registry.assess(
            descriptor.id, readyEnvironment(), version = "2.0.0"
        ).readiness)
    }

    @Test fun unknownLicenseMissingPermissionAndHealthEvidenceRemainPartial() {
        val registry = VersionedEngineRegistry()
        registry.registerCandidate(descriptor.copy(licenseSpdx = "MPL-2.0", permissions = setOf("android.permission.CAMERA")))
        val result = registry.assess(descriptor.id, readyEnvironment().copy(healthCheckPassed = false))
        assertEquals(EngineReadiness.PARTIAL, result.readiness)
        assertEquals(EngineLicenseDisposition.REVIEW_REQUIRED, result.licenseDisposition)
        assertTrue(result.pendingChecks.size >= 3)
    }

    @Test fun candidatesAndActiveVersionSurviveRegistryRecreation() {
        val store = MemoryRegistryStore()
        val registry = VersionedEngineRegistry(store)
        registry.registerCandidate(descriptor)
        registry.activate(descriptor.id, readyEnvironment())
        registry.registerCandidate(descriptor.copy(version = "1.1.0", artifactSha256 = "b".repeat(64)))

        val restored = VersionedEngineRegistry(store)
        assertEquals(listOf("1.0.0", "1.1.0"), restored.versions(descriptor.id))
        assertEquals("1.0.0", restored.activeVersion(descriptor.id))
        assertEquals("1.0.0", restored.getActive(descriptor.id)!!.version)
        assertEquals("1.1.0", restored.get(descriptor.id)!!.version)
    }

    @Test fun failedPersistenceRollsBackCandidateRegistration() {
        val store = MemoryRegistryStore().apply { failWrites = true }
        val registry = VersionedEngineRegistry(store)
        assertTrue(runCatching { registry.registerCandidate(descriptor) }.isFailure)
        assertTrue(registry.all().isEmpty())
        assertTrue(registry.versions(descriptor.id).isEmpty())
    }

    @Test fun invalidSavedRegistryFailsClosedAndExposesWarning() {
        val store = MemoryRegistryStore().apply {
            snapshot = EngineRegistrySnapshot(
                candidates = listOf(descriptor.copy(sourceUrl = "http://untrusted.invalid/engine"))
            )
        }
        val registry = VersionedEngineRegistry(store)
        assertTrue(registry.all().isEmpty())
        assertTrue(registry.persistenceWarning() != null)
    }

    @Test fun successfulSaveClearsPreviousRestoreWarning() {
        val store = MemoryRegistryStore().apply {
            snapshot = EngineRegistrySnapshot(
                candidates = listOf(descriptor.copy(sourceUrl = "http://untrusted.invalid/engine"))
            )
        }
        val registry = VersionedEngineRegistry(store)
        assertTrue(registry.persistenceWarning() != null)
        registry.registerCandidate(descriptor)
        assertEquals(null, registry.persistenceWarning())
        assertEquals(listOf(descriptor), registry.all())
    }

    @Test fun nonHttpsOrUntrustedSourceIsRejected() {
        assertTrue(runCatching { descriptor.copy(sourceUrl = "http://github.com/example/repo").validate() }.isFailure)
        assertTrue(runCatching { descriptor.copy(sourceUrl = "https://example.invalid/repo").validate() }.isFailure)
    }
}
