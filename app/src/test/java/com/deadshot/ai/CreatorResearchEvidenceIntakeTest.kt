package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import com.deadshot.ai.core.research.CreatorResearchEvidenceIntake
import com.deadshot.ai.core.research.PublicResearchReport
import com.deadshot.ai.core.research.PublicResearchSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CreatorResearchEvidenceIntakeTest {
    private fun report(abstract: String = ABSTRACT) = PublicResearchReport(
        query = "Venus atmosphere",
        sources = listOf(
            PublicResearchSource(
                provider = "Crossref",
                title = "Atmospheric properties of Venus",
                authors = "Example Author",
                publication = "Planetary Science",
                year = "2024",
                doi = "10.1234/example.2024",
                url = "https://doi.org/10.1234/example.2024",
                abstractText = abstract
            )
        ),
        providersSucceeded = listOf("Crossref"),
        providerWarnings = emptyList()
    )

    private fun payload(excerpt: String = EXCERPT) = JSONObject().put(
        "claims",
        JSONArray().put(
            JSONObject()
                .put("claimText", "Venus has a dense carbon-dioxide atmosphere.")
                .put("sourceIndex", 1)
                .put("supportingExcerpt", excerpt)
                // These fields are intentionally ignored; metadata must come from the host source record.
                .put("sourceUrl", "https://attacker.example/fake")
                .put("sourceTitle", "Fake title")
                .put("status", "VERIFIED")
        )
    )

    @Test
    fun exactProviderExcerptCreatesPendingRecordWithHostMetadata() {
        val root = Files.createTempDirectory("deadshot-evidence-").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val result = CreatorResearchEvidenceIntake(ledger).savePending(report(), payload())
            assertEquals(1, result.records.size)
            assertEquals(0, result.rejectedClaims)
            val saved = result.records.single()
            assertEquals(CreatorClaimReviewStatus.PENDING, saved.status)
            assertNull(saved.reviewedBy)
            assertNull(saved.reviewedAtEpochMillis)
            assertEquals("Atmospheric properties of Venus", saved.sourceTitle)
            assertEquals("https://doi.org/10.1234/example.2024", saved.sourceUrl)
            assertEquals("2024", saved.publishedDate)
            assertEquals(EXCERPT, saved.supportingExcerpt)
            assertTrue(saved.claimId.startsWith("clm_"))
            assertTrue(ledger.verifiedClaimIds().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun modelCannotCreateEvidenceFromAnInventedExcerptOrSourceIndex() {
        val root = Files.createTempDirectory("deadshot-evidence-").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val bad = JSONObject().put(
                "claims",
                JSONArray()
                    .put(JSONObject().put("claimText", "Unsupported claim").put("sourceIndex", 1).put("supportingExcerpt", "A fabricated quote that does not appear in the source abstract."))
                    .put(JSONObject().put("claimText", "Out of range source").put("sourceIndex", 9).put("supportingExcerpt", EXCERPT))
            )
            val result = CreatorResearchEvidenceIntake(ledger).savePending(report(), bad)
            assertTrue(result.records.isEmpty())
            assertEquals(2, result.rejectedClaims)
            assertTrue(ledger.listRecords().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun repeatedIntakeDoesNotResetOwnerVerifiedMultiSourceEvidence() {
        val root = Files.createTempDirectory("deadshot-evidence-").toFile()
        try {
            val ledger = CreatorResearchEvidenceLedger(root)
            val intake = CreatorResearchEvidenceIntake(ledger)
            val secondExcerpt = "Venus surface pressure is far above Earth's normal atmospheric pressure."
            val multiSourceReport = report().copy(
                sources = report().sources + PublicResearchSource(
                    provider = "Europe PMC",
                    title = "Venus atmospheric measurements",
                    authors = "Second Author",
                    publication = "Planetary Research",
                    year = "2023",
                    doi = "",
                    url = "https://europepmc.example.net/record/venus",
                    abstractText = secondExcerpt
                ),
                providersSucceeded = listOf("Crossref", "Europe PMC")
            )
            val multiSourcePayload = JSONObject().put(
                "claims",
                JSONArray().put(
                    JSONObject().put("claimText", "Venus has a dense carbon-dioxide atmosphere.").put(
                        "sources",
                        JSONArray()
                            .put(JSONObject().put("sourceIndex", 1).put("direction", "SUPPORTS").put("supportingExcerpt", EXCERPT))
                            .put(JSONObject().put("sourceIndex", 2).put("direction", "SUPPORTS").put("supportingExcerpt", secondExcerpt))
                    )
                )
            )
            val first = intake.savePending(multiSourceReport, multiSourcePayload).records
            assertEquals(2, first.size)
            first.forEach { record ->
                ledger.review(record.evidenceRecordId, CreatorClaimReviewStatus.VERIFIED, "owner", 1_800_000_000_000L)
            }
            val repeated = intake.savePending(multiSourceReport, multiSourcePayload).records
            assertEquals(2, repeated.size)
            assertTrue(repeated.all { it.status == CreatorClaimReviewStatus.VERIFIED && it.reviewedBy == "owner" })
            assertEquals(setOf(first.first().claimId), ledger.verifiedClaimIds())
        } finally {
            root.deleteRecursively()
        }
    }

    private companion object {
        const val ABSTRACT = "Venus has an atmosphere composed mostly of carbon dioxide, with surface pressure far above Earth's."
        const val EXCERPT = "Venus has an atmosphere composed mostly of carbon dioxide"
    }
}
