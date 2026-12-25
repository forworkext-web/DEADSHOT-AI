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

    @Test fun sameSourceCanBeRecordedWithOppositeEvidencePolarity() {
        val project = Files.createTempDirectory("deadshot-evidence-polarity").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val supporting = ledger.savePending(
                "claim_0003", "A disputed factual claim.", "Same source",
                "https://source.example.org/report", "The exact excerpt is retained unchanged.",
                supportsClaim = true
            )
            val contradicting = ledger.savePending(
                "claim_0003", "A disputed factual claim.", "Same source",
                "https://source.example.org/report", "The exact excerpt is retained unchanged.",
                supportsClaim = false
            )
            assertTrue(supporting.evidenceRecordId != contradicting.evidenceRecordId)
            assertEquals(2, ledger.listRecords().size)
            assertTrue(ledger.load(supporting.evidenceRecordId).supportsClaim)
            assertFalse(ledger.load(contradicting.evidenceRecordId).supportsClaim)
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun siblingPublisherSubdomainsDoNotUnlockTimelineTrust() {
        val project = Files.createTempDirectory("deadshot-evidence-sibling-hosts").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val claimId = "claim_sibling_hosts"
            val first = ledger.savePending(
                claimId, "A bounded claim.", "Publisher journal A",
                "https://journal-a.example.org/a",
                "First exact source excerpt with enough words."
            )
            val second = ledger.savePending(
                claimId, "A bounded claim.", "Publisher journal B",
                "https://journal-b.example.org/b",
                "Second exact source excerpt with enough words."
            )
            ledger.review(first.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_000L, true)
            ledger.review(second.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_001L, true)
            assertFalse(ledger.verifiedClaimIds().contains(claimId))
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun twoDoisFromOneRegistrantDoNotUnlockTimelineTrust() {
        val project = Files.createTempDirectory("deadshot-evidence-doi-prefix").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            val claimId = "claim_doi_prefix"
            val first = ledger.savePending(
                claimId, "A bounded claim.", "Study one", "https://doi.org/10.1234/first",
                "First exact source excerpt with enough words."
            )
            val second = ledger.savePending(
                claimId, "A bounded claim.", "Study two", "https://doi.org/10.1234/second",
                "Second exact source excerpt with enough words."
            )
            ledger.review(first.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_000L, true)
            ledger.review(second.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_001L, true)
            assertFalse(ledger.verifiedClaimIds().contains(claimId))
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
