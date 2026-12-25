package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import com.deadshot.ai.core.research.OpenScholarlyResearchRepository
import com.deadshot.ai.core.skills.OpenScholarlyResearchSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OpenScholarlyResearchSkillTest {
    @Test
    fun researchSkillUsesLiveSourceRecordsForPublicOwnerTopic() {
        runBlocking {
        var capturedPrompt = ""
        val profile = ProfessionalSkillCatalog.find("research_verification")!!
        val repo = OpenScholarlyResearchRepository(getJson = { url ->
            if (url.startsWith("https://api.crossref.org/")) {
                JSONObject("""{"message":{"items":[{"DOI":"10.1000/test","title":["Research title"],"published":{"date-parts":[[2024]]},"abstract":"Venus has an atmosphere composed mostly of carbon dioxide."}]}}""")
            } else if (url.startsWith("https://www.ebi.ac.uk/europepmc/")) {
                JSONObject("""{"resultList":{"result":[]}}""")
            } else {
                JSONObject("""{"articles":[{"title":"Independent general web report","url":"https://example.org/report","domain":"example.org","seendate":"20261225000000"}]}""")
            }
        }, getArticleText = { _, _ -> "A general web article contains a separate factual report with exact text for later review." })
        val projectsRoot = Files.createTempDirectory("deadshot-research-skill-").toFile()
        val skill = OpenScholarlyResearchSkill(profile, repo, projectsRoot) { request ->
            capturedPrompt = request.prompt
            assertEquals(DataSensitivity.PUBLIC, request.sensitivity)
            Result.success(
                ModelResponse(
                    """{"summary":"Venus has a dense atmosphere.","claims":[{"claimText":"Venus has an atmosphere composed mostly of carbon dioxide.","sourceIndex":1,"supportingExcerpt":"Venus has an atmosphere composed mostly of carbon dioxide."}]}""",
                    "test-provider"
                )
            )
        }

        val result = skill.execute(
            BrainTask(
                id = "public.research",
                instruction = "WORKFLOW: venusproject01\nBuild a traceable research ledger.\nOWNER-SELECTED TOPIC: Venus atmosphere",
                skillId = profile.id,
                sensitivity = DataSensitivity.PUBLIC
            )
        ).getOrThrow()

        assertTrue(capturedPrompt.contains("Research title"))
        assertTrue(capturedPrompt.contains("Independent general web report"))
        assertTrue(capturedPrompt.contains("GDELT general-web index"))
        assertTrue(capturedPrompt.contains("general web article contains a separate factual report"))
        assertTrue(capturedPrompt.contains("General-web article text was retrieved"))
        assertTrue(result.contains("https://doi.org/10.1000/test"))
        assertTrue(result.contains("GENERAL-WEB DISCOVERY"))
        assertTrue(result.contains("PENDING_EVIDENCE_CLAIM_IDS: clm_"))
        val ledger = CreatorResearchEvidenceLedger(File(projectsRoot, "venusproject01"))
        val saved = ledger.listRecords().single()
        assertEquals(CreatorClaimReviewStatus.PENDING, saved.status)
        assertTrue(ledger.verifiedClaimIds().isEmpty())
        projectsRoot.deleteRecursively()
        }
    }

    @Test
    fun derivedShortResearchStepReusesSourceLedgerWithoutCallingNetworkOrModel() = runBlocking {
        val projectsRoot = Files.createTempDirectory("deadshot-research-relay-").toFile()
        try {
            val source = CreatorResearchEvidenceLedger(File(projectsRoot, "source_doc_01"))
            source.savePending(
                "claim_derived_01", "A verified-later claim.", "Source one",
                "https://one.example.org/article", "First exact source excerpt with enough characters."
            )
            source.savePending(
                "claim_derived_01", "A verified-later claim.", "Source two",
                "https://two.example.net/article", "Second exact source excerpt with enough characters."
            )
            val profile = ProfessionalSkillCatalog.find("research_verification")!!
            var networkCalled = false
            var modelCalled = false
            val skill = OpenScholarlyResearchSkill(
                profile,
                OpenScholarlyResearchRepository(
                    getJson = { networkCalled = true; throw AssertionError("Relay must not call network.") },
                    getArticleText = { _, _ -> networkCalled = true; throw AssertionError("Relay must not fetch article text.") }
                ),
                projectsRoot
            ) {
                modelCalled = true
                Result.failure(AssertionError("Relay must not call the model."))
            }
            val result = skill.execute(BrainTask(
                id = "short.research.relay",
                instruction = "WORKFLOW: derived_short01\\nREUSE_PROJECT_LEDGER_FROM: source_doc_01\\nOWNER-SELECTED TOPIC: Venus atmosphere",
                skillId = profile.id,
                sensitivity = DataSensitivity.PUBLIC
            )).getOrThrow()

            assertTrue(!networkCalled)
            assertTrue(!modelCalled)
            assertTrue(result.contains("PENDING_EVIDENCE_CLAIM_IDS: claim_derived_01"))
            assertEquals(2, CreatorResearchEvidenceLedger(File(projectsRoot, "derived_short01")).listRecords().size)
        } finally {
            projectsRoot.deleteRecursively()
        }
    }

    @Test
    fun privateResearchFailsClosedWithoutCallingModel() {
        runBlocking {
        var modelCalled = false
        val profile = ProfessionalSkillCatalog.find("research_verification")!!
        val projectsRoot = Files.createTempDirectory("deadshot-private-research-").toFile()
        val skill = OpenScholarlyResearchSkill(
            profile,
            OpenScholarlyResearchRepository(getJson = { JSONObject() }, getArticleText = { _, _ -> "" }),
            projectsRoot
        ) {
            modelCalled = true
            Result.success(ModelResponse("should not run", "test-provider"))
        }

        val result = skill.execute(
            BrainTask("private.research", "OWNER-SELECTED TOPIC: private medical topic",
                profile.id, sensitivity = DataSensitivity.PERSONAL)
        )

        assertTrue(result.isFailure)
        assertTrue(!modelCalled)
        projectsRoot.deleteRecursively()
        }
    }
}
