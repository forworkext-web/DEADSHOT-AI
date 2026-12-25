package com.deadshot.ai.core.research

import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CreatorResearchEvidenceIntakeTest {
    @Test fun exactSourceExcerptsShareClaimIdAndRetainProvisionalDirection() {
        val project = Files.createTempDirectory("deadshot-evidence-intake").toFile()
        try {
            val firstExcerpt = "A retrieved abstract excerpt supporting the bounded factual claim."
            val secondExcerpt = "A different retrieved abstract excerpt that directly contradicts the claim."
            val report = PublicResearchReport(
                query = "bounded factual topic",
                sources = listOf(
                    PublicResearchSource(
                        "Crossref", "Study supporting", "", "", "2024", "",
                        "https://crossref.example.org/record/1", "Prefix $firstExcerpt suffix"
                    ),
                    PublicResearchSource(
                        "Europe PMC", "Study contradicting", "", "", "2023", "",
                        "https://europepmc.example.net/record/2", "Prefix $secondExcerpt suffix"
                    )
                ),
                providersSucceeded = listOf("Crossref", "Europe PMC"),
                providerWarnings = emptyList()
            )
            val payload = JSONObject().put(
                "claims",
                JSONArray().put(
                    JSONObject()
                        .put("claimText", "A bounded factual claim.")
                        .put(
                            "sources",
                            JSONArray()
                                .put(JSONObject().put("sourceIndex", 1).put("direction", "SUPPORTS").put("supportingExcerpt", firstExcerpt))
                                .put(JSONObject().put("sourceIndex", 2).put("direction", "CONTRADICTS").put("supportingExcerpt", secondExcerpt))
                        )
                )
            )
            val result = CreatorResearchEvidenceIntake(
                CreatorResearchEvidenceLedger(project)
            ).savePending(report, payload)
            assertEquals(2, result.records.size)
            assertEquals(0, result.rejectedClaims)
            assertEquals(result.records[0].claimId, result.records[1].claimId)
            assertTrue(result.records.first { it.sourceTitle == "Study supporting" }.supportsClaim)
            assertFalse(result.records.first { it.sourceTitle == "Study contradicting" }.supportsClaim)
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun unknownEvidenceDirectionIsRejectedInsteadOfTrustedAsSupporting() {
        val project = Files.createTempDirectory("deadshot-evidence-direction").toFile()
        try {
            val excerpt = "A retrieved source excerpt with enough exact supporting text."
            val report = PublicResearchReport(
                "topic",
                listOf(
                    PublicResearchSource(
                        "Crossref", "Source", "", "", "2024", "",
                        "https://crossref.example.org/record", excerpt
                    )
                ),
                listOf("Crossref"),
                emptyList()
            )
            val payload = JSONObject().put(
                "claims",
                JSONArray().put(
                    JSONObject().put("claimText", "A factual claim.").put(
                        "sources",
                        JSONArray().put(
                            JSONObject().put("sourceIndex", 1)
                                .put("direction", "MAYBE")
                                .put("supportingExcerpt", excerpt)
                        )
                    )
                )
            )
            val result = CreatorResearchEvidenceIntake(CreatorResearchEvidenceLedger(project))
                .savePending(report, payload)
            assertTrue(result.records.isEmpty())
            assertTrue(result.rejectedClaims > 0)
        } finally {
            project.deleteRecursively()
        }
    }

    @Test fun inventedOrNonMatchingSourceExcerptIsRejected() {
        val project = Files.createTempDirectory("deadshot-evidence-reject").toFile()
        try {
            val report = PublicResearchReport(
                "topic",
                listOf(
                    PublicResearchSource(
                        "Crossref", "Source", "", "", "2024", "",
                        "https://crossref.example.org/record", "The actual retrieved abstract excerpt is different."
                    )
                ),
                listOf("Crossref"),
                emptyList()
            )
            val payload = JSONObject().put(
                "claims",
                JSONArray().put(
                    JSONObject().put("claimText", "A factual claim.")
                        .put("sourceIndex", 1)
                        .put("supportingExcerpt", "A model-invented excerpt that does not exist in source.")
                )
            )
            val result = CreatorResearchEvidenceIntake(CreatorResearchEvidenceLedger(project)).savePending(report, payload)
            assertTrue(result.records.isEmpty())
            assertTrue(result.rejectedClaims > 0)
        } finally {
            project.deleteRecursively()
        }
    }
}
