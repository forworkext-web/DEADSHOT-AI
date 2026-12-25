package com.deadshot.ai.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CreatorResearchEvidenceLedgerTest {
    @Test fun sameClaimCanPersistMultipleIndependentSourcesWithoutOverwriting() {
        val project = Files.createTempDirectory("deadshot-multisource-ledger").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val first = ledger.savePending(
                "claim_001", "A factual claim.", "Source A",
                "https://a.example.org/paper", "Exact excerpt from source A."
            )
            val second = ledger.savePending(
                "claim_001", "A factual claim.", "Source B",
                "https://b.example.net/paper", "Exact excerpt from source B."
            )
            val duplicate = ledger.savePending(
                "claim_001", "A factual claim.", "Source A",
                "https://a.example.org/paper", "Exact excerpt from source A."
            )
            assertEquals(first.evidenceRecordId, duplicate.evidenceRecordId)
            assertTrue(first.evidenceRecordId != second.evidenceRecordId)
            assertEquals(2, ledger.listRecords().size)
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun twoIndependentOwnerVerifiedSupportingHostsUnlockTimelineTrust() {
        val project = Files.createTempDirectory("deadshot-evidence-support").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val claimId = "claim_0002"
            val first = ledger.savePending(
                claimId, "A bounded claim.", "Source one", "https://one.example.org/a",
                "First exact supporting source excerpt with enough words."
            )
            val second = ledger.savePending(
                claimId, "A bounded claim.", "Source two", "https://two.example.net/b",
                "Second exact supporting source excerpt with enough words."
            )
            ledger.review(first.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_000L, true)
            assertFalse(ledger.verifiedClaimIds().contains(claimId))
            ledger.review(second.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_001L, true)
            assertTrue(ledger.verifiedClaimIds().contains(claimId))
        } finally {
            project.deleteRecursively()
        }
    }
}
