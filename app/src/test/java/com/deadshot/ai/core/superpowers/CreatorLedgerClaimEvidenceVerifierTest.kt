package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CreatorLedgerClaimEvidenceVerifierTest {
    @Test fun pendingEvidenceIsNeverTrustedAndExactOwnerReviewedEvidenceIsTrusted() {
        val project = Files.createTempDirectory("deadshot-evidence-verifier").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val excerpt = "The study reports a measured association in the observed sample."
            ledger.savePending(
                claimId = "claim_0001",
                claimText = "A bounded claim from the study.",
                sourceTitle = "Peer-reviewed study",
                sourceUrl = "https://example.org/study",
                excerpt = excerpt
            )
            val verifier = CreatorLedgerClaimEvidenceVerifier { project }
            val exact = ClaimEvidence(
                claimId = "claim_0001",
                sourceId = "Peer-reviewed study",
                reference = "https://example.org/study",
                supportsClaim = true,
                authorityScore = 1.0,
                excerpt = excerpt
            )

            assertFalse("Model-proposed PENDING evidence must not pass.", verifier.verifies(exact))
            ledger.review("claim_0001", CreatorClaimReviewStatus.VERIFIED, "owner-review", 1_800_000_000_000L)
            assertTrue("Exact owner-reviewed ledger evidence should pass.", verifier.verifies(exact))
            assertFalse("A substituted source title must fail.", verifier.verifies(exact.copy(sourceId = "Invented source")))
            assertFalse("A substituted URL must fail.", verifier.verifies(exact.copy(reference = "https://example.net/fake")))
            assertFalse("A substituted excerpt must fail.", verifier.verifies(exact.copy(excerpt = "Different excerpt")))
            assertFalse("An unsupported claim direction must fail.", verifier.verifies(exact.copy(supportsClaim = false)))

            ledger.review("claim_0001", CreatorClaimReviewStatus.REJECTED, "owner-review", 1_800_000_000_001L)
            assertFalse("Rejected evidence must not pass.", verifier.verifies(exact))
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun missingProjectAndMissingLedgerFailClosed() {
        val emptyProject = Files.createTempDirectory("deadshot-empty-evidence").toFile()
        try {
            val verifierWithoutProject = CreatorLedgerClaimEvidenceVerifier { null }
            val verifierWithEmptyProject = CreatorLedgerClaimEvidenceVerifier { emptyProject }
            val evidence = ClaimEvidence(
                claimId = "claim_0002",
                sourceId = "Source",
                reference = "https://example.org/source",
                supportsClaim = true,
                authorityScore = 1.0,
                excerpt = "A long enough source excerpt that should not be accepted without a record."
            )
            assertFalse(verifierWithoutProject.verifies(evidence))
            assertFalse(verifierWithEmptyProject.verifies(evidence))
        } finally {
            emptyProject.deleteRecursively()
        }
    }
}
