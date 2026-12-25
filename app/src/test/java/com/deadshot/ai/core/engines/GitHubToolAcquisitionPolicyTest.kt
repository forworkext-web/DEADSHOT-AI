package com.deadshot.ai.core.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubToolAcquisitionPolicyTest {
    private fun candidate(
        repo: String = "sample/tool",
        license: String? = "MIT",
        target: GitHubToolExecutionTarget = GitHubToolExecutionTarget.ANDROID_NATIVE,
        compatible: Boolean = true,
        archived: Boolean = false
    ) = GitHubToolCandidate(
        repository = repo,
        repositoryUrl = "https://github.com/$repo",
        description = "Test tool",
        stars = 100,
        archived = archived,
        defaultBranch = "main",
        pinnedCommitSha = "0123456789abcdef0123456789abcdef01234567",
        licenseSpdx = license,
        executionTarget = target,
        compatible = compatible,
        requiresNetwork = false,
        estimatedDownloadBytes = 1024,
        capabilities = setOf("test.capability")
    )

    @Test
    fun rankingPrefersCompatiblePermissivelyLicensedTools() {
        val ranked = GitHubToolAcquisitionPolicy.rank(
            listOf(
                candidate("sample/reference", target = GitHubToolExecutionTarget.REFERENCE_ONLY),
                candidate("sample/review", license = "GPL-3.0-only"),
                candidate("sample/native")
            )
        )
        assertEquals("sample/native", ranked.first().repository)
    }

    @Test
    fun ownerCanSelectMultiplePresentedTools() {
        val request = GitHubToolAcquisitionPolicy.createApprovalRequest(
            "request_1234567890",
            "Need document parsing and OCR",
            listOf(candidate("sample/parser"), candidate("sample/ocr")),
            100L
        )
        val decision = GitHubToolApprovalDecision(
            request.requestId,
            setOf("sample/parser", "sample/ocr"),
            approved = true,
            decidedAtEpochMillis = 101L
        )
        GitHubToolAcquisitionPolicy.validateDecision(request, decision)
    }

    @Test
    fun approvalCannotSelectUnpresentedRepository() {
        val request = GitHubToolAcquisitionPolicy.createApprovalRequest(
            "request_1234567890",
            "Need a tool",
            listOf(candidate()),
            100L
        )
        val decision = GitHubToolApprovalDecision(
            request.requestId,
            setOf("attacker/other"),
            approved = true,
            decidedAtEpochMillis = 101L
        )
        assertThrows(IllegalArgumentException::class.java) {
            GitHubToolAcquisitionPolicy.validateDecision(request, decision)
        }
    }

    @Test
    fun approvalCannotInstallUnknownLicenseWithoutLegalReview() {
        val request = GitHubToolAcquisitionPolicy.createApprovalRequest(
            "request_1234567890",
            "Need a tool",
            listOf(candidate(license = "GPL-3.0-only")),
            100L
        )
        val decision = GitHubToolApprovalDecision(
            request.requestId,
            setOf("sample/tool"),
            approved = true,
            decidedAtEpochMillis = 101L
        )
        assertThrows(IllegalArgumentException::class.java) {
            GitHubToolAcquisitionPolicy.validateDecision(request, decision)
        }
    }

    @Test
    fun installationRequiresApprovalThenVerificationAndBuild() {
        assertEquals(
            GitHubToolInstallState.APPROVED,
            GitHubToolAcquisitionPolicy.nextState(
                GitHubToolInstallState.AWAITING_OWNER_APPROVAL,
                GitHubToolInstallEvent.OWNER_APPROVED
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            GitHubToolAcquisitionPolicy.nextState(
                GitHubToolInstallState.DISCOVERED,
                GitHubToolInstallEvent.DOWNLOAD_STARTED
            )
        }
        assertEquals(
            GitHubToolInstallState.INSTALLED_INACTIVE,
            GitHubToolAcquisitionPolicy.nextState(
                GitHubToolInstallState.BUILDING,
                GitHubToolInstallEvent.ISOLATED_BUILD_PASSED
            )
        )
    }
}
