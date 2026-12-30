package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CreatorLedgerClaimEvidenceVerifierTest {
    @Test fun supportingAndContradictingSourcesAreVerifiedOnlyAfterExactOwnerReview() {
        val project = Files.createTempDirectory("deadshot-evidence-verifier").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val claimId = "claim_0001"
            val supportExcerpt = "The study reports a measured association in the observed sample."
            val refuteExcerpt = "The study reports no statistically significant association in the observed sample."
            val support = ledger.savePending(
                claimId, "A bounded claim from the study.", "Peer-reviewed study A",
                "https://journal-a.example.org/study", supportExcerpt
            )
            val refutation = ledger.savePending(
                claimId, "A bounded claim from the study.", "Peer-reviewed study B",
                "https://journal-b.example.org/study", refuteExcerpt
            )
            assertTrue(support.claimId == refutation.claimId)
            assertTrue(support.evidenceRecordId != refutation.evidenceRecordId)

            val verifier = CreatorLedgerClaimEvidenceVerifier { project }
            val supportEvidence = ClaimEvidence(
                claimId, "Peer-reviewed study A", "https://journal-a.example.org/study",
                supportsClaim = true, authorityScore = 1.0, excerpt = supportExcerpt
            )
            val refutationEvidence = ClaimEvidence(
                claimId, "Peer-reviewed study B", "https://journal-b.example.org/study",
                supportsClaim = false, authorityScore = 1.0, excerpt = refuteExcerpt
            )
            assertFalse(verifier.verifies(supportEvidence))
            ledger.review(support.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner-review", 1_800_000_000_000L, true)
            ledger.review(refutation.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner-review", 1_800_000_000_001L, false)
            assertTrue(verifier.verifies(supportEvidence))
            assertTrue(verifier.verifies(refutationEvidence))
            assertFalse(verifier.verifies(refutationEvidence.copy(supportsClaim = true)))
            assertFalse(verifier.verifies(supportEvidence.copy(sourceId = "Invented source")))
            assertFalse(verifier.verifies(supportEvidence.copy(reference = "https://journal-c.example.org/fake")))
            assertFalse(verifier.verifies(supportEvidence.copy(excerpt = "Different excerpt")))
            assertFalse("A contradicted claim must not enter timeline trust.", ledger.verifiedClaimIds().contains(claimId))
        } finally {
            project.deleteRecursively()
        }
    }
}
