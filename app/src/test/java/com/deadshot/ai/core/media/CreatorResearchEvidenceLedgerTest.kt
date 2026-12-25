package com.deadshot.ai.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.io.File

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

    @Test fun aClaimIdCannotBeReusedForDifferentClaimText() {
        val project = Files.createTempDirectory("deadshot-claim-id-stability").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(project)
            ledger.savePending(
                "claim_stable", "The original factual claim.", "Publisher",
                "https://stable.example.org/article", "Exact excerpt supporting the original claim."
            )
            val failure = runCatching {
                ledger.savePending(
                    "claim_stable", "A different factual claim.", "Publisher two",
                    "https://stable-two.example.net/article", "An excerpt supporting a different claim."
                )
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun derivedShortLedgerReceivesExactEvidenceAndLaterOwnerReviewDecisions() {
        val sourceProject = Files.createTempDirectory("deadshot-evidence-source").toFile()
        val shortProject = Files.createTempDirectory("deadshot-evidence-derived").toFile()
        try {
            val source = CreatorResearchEvidenceLedger(sourceProject)
            val derived = CreatorResearchEvidenceLedger(shortProject)
            val unrelatedProjectFile = File(shortProject, "project.json").apply { writeText("keep=true") }
            derived.savePending(
                "claim_stale", "A stale claim that no longer exists in the documentary.", "Old publisher",
                "https://old.example.com/article", "An obsolete source excerpt that must not survive ledger synchronization."
            )
            val claimId = "claim_derived_copy"
            val first = source.savePending(
                claimId, "A supported factual claim.", "Publisher one",
                "https://one.example.org/article", "Exact first supporting excerpt from source one."
            )
            val second = source.savePending(
                claimId, "A supported factual claim.", "Publisher two",
                "https://two.example.net/article", "Exact second supporting excerpt from source two."
            )

            assertEquals(2, source.copyRecordsTo(derived))
            assertEquals(setOf(first.evidenceRecordId, second.evidenceRecordId), derived.listRecords().map { it.evidenceRecordId }.toSet())
            assertFalse(derived.listRecords().any { it.claimId == "claim_stale" })
            assertTrue(unrelatedProjectFile.readText().contains("keep"))
            assertFalse(derived.verifiedClaimIds().contains(claimId))

            val reviewedAt = System.currentTimeMillis() - 10_000L
            source.review(first.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", reviewedAt, true)
            source.review(second.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", reviewedAt + 1L, true)
            assertEquals(2, source.copyRecordsTo(derived))
            assertTrue(derived.verifiedClaimIds().contains(claimId))
            assertTrue(derived.listRecords().all { it.status == CreatorClaimReviewStatus.VERIFIED })
        } finally {
            sourceProject.deleteRecursively()
            shortProject.deleteRecursively()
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
