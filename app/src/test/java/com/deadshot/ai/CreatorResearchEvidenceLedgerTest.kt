package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CreatorResearchEvidenceLedgerTest {
    @Test
    fun pendingEvidenceIsNotTrustedUntilExplicitReview() {
        val root = Files.createTempDirectory("deadshot-evidence").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val pending = ledger.savePending(
                claimId = "claim_venus_001",
                claimText = "Venus has a dense carbon-dioxide atmosphere.",
                sourceTitle = "Venus Fact Sheet",
                sourceUrl = "https://example.org/venus",
                excerpt = "The atmosphere is composed primarily of carbon dioxide."
            )

            assertEquals(CreatorClaimReviewStatus.PENDING, pending.status)
            assertFalse(ledger.verifiedClaimIds().contains("claim_venus_001"))

            val second = ledger.savePending(
                claimId = "claim_venus_001",
                claimText = "Venus has a dense carbon-dioxide atmosphere.",
                sourceTitle = "Independent Venus Reference",
                sourceUrl = "https://science.example.net/venus",
                excerpt = "An independent source confirms the atmosphere is carbon dioxide."
            )
            val reviewed = ledger.review(
                evidenceRecordId = pending.evidenceRecordId,
                status = CreatorClaimReviewStatus.VERIFIED,
                reviewer = "owner",
                reviewedAtEpochMillis = 1_800_000_000_000L
            )
            assertFalse(ledger.verifiedClaimIds().contains("claim_venus_001"))
            ledger.review(
                evidenceRecordId = second.evidenceRecordId,
                status = CreatorClaimReviewStatus.VERIFIED,
                reviewer = "owner",
                reviewedAtEpochMillis = 1_800_000_000_001L
            )

            assertEquals("owner", reviewed.reviewedBy)
            assertTrue(ledger.verifiedClaimIds().contains("claim_venus_001"))
            assertEquals(reviewed, ledger.load(pending.evidenceRecordId))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun sameSourceCanRetainBothSupportingAndContradictingEvidence() {
        val root = Files.createTempDirectory("deadshot-evidence-polarity").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val supporting = ledger.savePending(
                "claim_polarity",
                "A disputed factual claim.",
                "Same source",
                "https://source.example.org/report",
                "The exact excerpt is retained unchanged.",
                supportsClaim = true
            )
            val contradicting = ledger.savePending(
                "claim_polarity",
                "A disputed factual claim.",
                "Same source",
                "https://source.example.org/report",
                "The exact excerpt is retained unchanged.",
                supportsClaim = false
            )
            assertTrue(supporting.evidenceRecordId != contradicting.evidenceRecordId)
            assertEquals(2, ledger.listRecords().size)
            assertTrue(ledger.load(supporting.evidenceRecordId).supportsClaim)
            assertFalse(ledger.load(contradicting.evidenceRecordId).supportsClaim)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun changedClaimTextDoesNotOverwriteAnExistingEvidenceRecord() {
        val root = Files.createTempDirectory("deadshot-evidence-identity").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val first = ledger.savePending(
                "claim_identity",
                "The first factual wording.",
                "Same source",
                "https://example.org/report",
                "The exact source excerpt."
            )
            val failure = runCatching {
                ledger.savePending(
                    "claim_identity",
                    "A materially changed factual wording.",
                    "Same source",
                    "https://example.org/report",
                    "The exact source excerpt."
                )
            }.exceptionOrNull()
            assertTrue("A claim ID must not be rebound to different factual text.", failure is IllegalArgumentException)
            assertEquals(1, ledger.listRecords().size)
            assertEquals("The first factual wording.", ledger.load(first.evidenceRecordId).claimText)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun malformedEvidencePolarityFailsClosed() {
        val root = Files.createTempDirectory("deadshot-evidence-malformed-polarity").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val record = ledger.savePending(
                "claim_bad_polarity",
                "A factual claim.",
                "Source",
                "https://example.org/report",
                "An exact source excerpt with enough text."
            )
            val file = File(root, "research-evidence/${record.evidenceRecordId}.properties")
            file.writeText(
                file.readText(Charsets.ISO_8859_1).replace("supportsClaim=true", "supportsClaim=unknown"),
                Charsets.ISO_8859_1
            )
            assertTrue(runCatching { ledger.listRecords() }.isFailure)
            assertTrue(runCatching { ledger.verifiedClaimIds() }.isFailure)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedEvidenceNeverEntersVerifiedClaimSet() {
        val root = Files.createTempDirectory("deadshot-evidence").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val pending = ledger.savePending(
                "claim_rejected",
                "Unsubstantiated claim",
                "Weak source",
                "https://example.org/weak",
                "A source excerpt that does not support the claim."
            )
            ledger.review(pending.evidenceRecordId, CreatorClaimReviewStatus.REJECTED, "owner", 1_800_000_000_000L)

            assertEquals(CreatorClaimReviewStatus.REJECTED, ledger.load(pending.evidenceRecordId).status)
            assertFalse(ledger.verifiedClaimIds().contains("claim_rejected"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun unsafeClaimIdentifiersAndNonHttpSourcesAreRejected() {
        val root = Files.createTempDirectory("deadshot-evidence").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            assertTrue(runCatching {
                ledger.savePending("../escape", "Claim", "Source", "https://example.org", "Excerpt")
            }.isFailure)
            assertTrue(runCatching {
                ledger.savePending("claim_bad_url", "Claim", "Source", "javascript:alert(1)", "Excerpt")
            }.isFailure)
            assertTrue(runCatching {
                ledger.savePending("claim_http", "Claim", "Source", "http://example.org/source", "Excerpt")
            }.isFailure)
            assertTrue(runCatching {
                ledger.savePending("claim_userinfo", "Claim", "Source", "https://user:pass@example.org/source", "Excerpt")
            }.isFailure)
            assertTrue(runCatching {
                ledger.savePending("claim_no_host", "Claim", "Source", "https:///missing-host", "Excerpt")
            }.isFailure)
            assertTrue(runCatching {
                ledger.savePending("claim_long", "x".repeat(4_001), "Source", "https://example.org/source", "Excerpt")
            }.isFailure)
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun repeatedPendingSaveIsIdempotentAndPreservesOwnerReview() {
        val root = Files.createTempDirectory("deadshot-evidence").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val first = ledger.savePending(
                "claim_idempotent",
                "Venus has a dense carbon-dioxide atmosphere.",
                "Venus Fact Sheet",
                "https://example.org/venus",
                "The atmosphere is composed primarily of carbon dioxide."
            )
            val reviewed = ledger.review(
                first.evidenceRecordId,
                CreatorClaimReviewStatus.VERIFIED,
                "owner",
                1_800_000_000_000L
            )
            val repeated = ledger.savePending(
                "claim_idempotent",
                "Venus has a dense carbon-dioxide atmosphere.",
                "Venus Fact Sheet",
                "https://example.org/venus",
                "The atmosphere is composed primarily of carbon dioxide."
            )
            assertEquals(reviewed, repeated)
            assertEquals(CreatorClaimReviewStatus.VERIFIED, ledger.load(first.evidenceRecordId).status)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun corruptExistingEvidenceIsNeverOverwrittenByRepeatedIntake() {
        val root = Files.createTempDirectory("deadshot-evidence").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val original = ledger.savePending(
                "claim_corrupt",
                "Original claim",
                "Source",
                "https://example.org/source",
                "A sufficiently long source excerpt for this claim."
            )
            val file = File(root, "research-evidence/${original.evidenceRecordId}.properties")
            file.writeText("corrupt-record", Charsets.UTF_8)
            assertTrue(runCatching {
                ledger.savePending(
                    "claim_corrupt",
                    "Original claim",
                    "Source",
                    "https://example.org/source",
                    "A sufficiently long source excerpt for this claim."
                )
            }.isFailure)
            assertEquals("corrupt-record", file.readText(Charsets.UTF_8))
        } finally {
            root.deleteRecursively()
        }
    }

}
