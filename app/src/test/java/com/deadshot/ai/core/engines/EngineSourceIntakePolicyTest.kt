package com.deadshot.ai.core.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineSourceIntakePolicyTest {
    private val policy = EngineSourceIntakePolicy()
    private val valid = EngineSourceIntakeRequest(
        repositoryUrl = "https://github.com/example/safe-engine.git",
        commitSha = "0123456789abcdef0123456789abcdef01234567",
        declaredSpdxLicense = "Apache-2.0",
        maximumSourceBytes = 10L * 1024L * 1024L
    )

    @Test
    fun acceptsOnlyPinnedHttpsGithubRepositoryMetadata() {
        val result = policy.assess(valid)
        assertTrue(result.accepted)
        assertEquals("https://github.com/example/safe-engine", result.canonicalRepositoryUrl)
        assertEquals(valid.commitSha, result.pinnedCommitSha)
        assertTrue(result.blockers.isEmpty())
    }

    @Test
    fun rejectsUnpinnedOrUntrustedSourceUrls() {
        val urls = listOf(
            "http://github.com/example/repo",
            "https://github.com.evil.example/example/repo",
            "https://user:password@github.com/example/repo",
            "https://github.com/example/repo/tree/main",
            "https://github.com/example/repo?download=1",
            "https://github.com/example/repo#readme",
            "https://raw.githubusercontent.com/example/repo/main"
        )
        urls.forEach { url ->
            val result = policy.assess(valid.copy(repositoryUrl = url))
            assertFalse("Expected URL to be rejected: $url", result.accepted)
            assertNull(result.canonicalRepositoryUrl)
        }
    }

    @Test
    fun rejectsShortOrMalformedCommitIdentifiers() {
        listOf("main", "abcdef0", "g".repeat(40), "0".repeat(39), "0".repeat(41)).forEach { sha ->
            val result = policy.assess(valid.copy(commitSha = sha))
            assertFalse(result.accepted)
            assertTrue(result.blockers.contains("source_revision_must_be_a_full_40_character_commit_sha"))
        }
    }

    @Test
    fun rejectsMissingOrMalformedLicenseAndOversizedSourceLimit() {
        val missingLicense = policy.assess(valid.copy(declaredSpdxLicense = ""))
        assertFalse(missingLicense.accepted)
        assertTrue(missingLicense.blockers.contains("declared_spdx_license_is_missing_or_malformed"))

        val oversized = policy.assess(valid.copy(maximumSourceBytes = 101L * 1024L * 1024L))
        assertFalse(oversized.accepted)
        assertTrue(oversized.blockers.contains("source_size_limit_exceeds_policy"))
    }

    @Test
    fun rejectsInvalidPolicyConfiguration() {
        val error = runCatching { EngineSourceIntakePolicy(501L * 1024L * 1024L) }.exceptionOrNull()
        assertNotNull(error)
    }

    @Test
    fun explicitlyDoesNotClaimToDownloadOrExecuteSource() {
        val result = policy.assess(valid)
        assertTrue(result.accepted)
        assertEquals(10L * 1024L * 1024L, result.maximumSourceBytes)
    }
}
