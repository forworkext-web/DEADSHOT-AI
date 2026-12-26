package com.deadshot.ai.core.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class EngineForgePreflightTest {
    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun dependencyScannerAcceptsOnlyPinnedAndAllowlistedDeclarations() {
        val report = EngineDependencyPolicyScanner().scan(
            listOf(EngineDependencyDeclaration(
                group = "com.example",
                artifact = "runtime",
                version = "1.2.3",
                sha256 = "a".repeat(64),
                licenseSpdx = "Apache-2.0"
            ))
        )
        assertTrue(report.accepted)
        assertEquals(1, report.checkedCount)
        assertTrue(report.blockers.isEmpty())
    }

    @Test
    fun dependencyScannerRejectsDynamicVersionsMissingHashesAndUnknownLicenses() {
        val report = EngineDependencyPolicyScanner().scan(
            listOf(
                EngineDependencyDeclaration("com.example", "dynamic", "1.+", null, "Apache-2.0"),
                EngineDependencyDeclaration("com.example", "snapshot", "2.0-SNAPSHOT", "z".repeat(64), "Custom-License")
            )
        )
        assertFalse(report.accepted)
        assertTrue(report.blockers.any { it.contains("version-is-not-immutable") })
        assertTrue(report.blockers.any { it.contains("sha256-is-missing-or-invalid") })
        assertTrue(report.blockers.any { it.contains("license-requires-owner-review") })
    }

    @Test
    fun artifactAttestorCreatesReceiptAndDetectsDescriptorMismatch() {
        val bytes = "verified engine payload".toByteArray()
        val file = File.createTempFile("engine-forge-", ".bin")
        try {
            file.writeBytes(bytes)
            val descriptor = EngineDescriptor(
                id = "sample_engine",
                version = "1.0.0",
                platform = "android",
                minSdk = 26,
                supportedAbis = setOf("arm64-v8a"),
                capabilities = setOf("sample.execute"),
                sourceUrl = "https://github.com/example/sample-engine",
                sourceRevision = "0123456789abcdef0123456789abcdef01234567",
                licenseSpdx = "Apache-2.0",
                artifactSha256 = sha256(bytes)
            )
            val receipt = EngineArtifactIntegrityAttestor().attest(descriptor, file)
            assertTrue(receipt.matchesDescriptor)
            assertEquals(bytes.size.toLong(), receipt.sizeBytes)
            assertEquals(sha256(bytes), receipt.sha256)

            val mismatched = EngineArtifactIntegrityAttestor().attest(
                descriptor.copy(artifactSha256 = "0".repeat(64)), file
            )
            assertFalse(mismatched.matchesDescriptor)
        } finally {
            file.delete()
        }
    }

    @Test
    fun artifactAttestorRejectsOversizedArtifacts() {
        val file = File.createTempFile("engine-forge-limit-", ".bin")
        try {
            file.writeBytes(ByteArray(32))
            val descriptor = EngineDescriptor(
                id = "sample_engine",
                version = "1.0.0",
                platform = "android",
                minSdk = 26,
                supportedAbis = setOf("arm64-v8a"),
                capabilities = setOf("sample.execute"),
                sourceUrl = "https://github.com/example/sample-engine",
                sourceRevision = "0123456789abcdef0123456789abcdef01234567",
                licenseSpdx = "Apache-2.0",
                artifactSha256 = "0".repeat(64)
            )
            val error = runCatching {
                EngineArtifactIntegrityAttestor(maximumArtifactBytes = 16).attest(descriptor, file)
            }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        } finally {
            file.delete()
        }
    }
}
