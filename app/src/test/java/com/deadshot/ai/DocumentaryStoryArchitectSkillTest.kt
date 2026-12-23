package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DocumentaryStoryArchitectSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DocumentaryStoryArchitectSkillTest {
    private val profile = ProfessionalSkillCatalog.runtimeProfiles()
        .single { it.id == "documentary_story_architect" }

    private fun validResponse(): String {
        val chapters = JSONArray()
        repeat(3) { index ->
            chapters.put(JSONObject()
                .put("id", "chapter_0${index + 1}")
                .put("title", "Chapter ${index + 1}")
                .put("purpose", "Advance the central question.")
                .put("beats", JSONArray(listOf("Introduce the mystery.", "Reveal a new complication.")))
                .put("evidenceNeeded", JSONArray(listOf("Find primary-source evidence for this chapter.")))
                .put("transition", "Lead into the next question."))
        }
        return JSONObject()
            .put("artifactType", "documentary_story_arc")
            .put("topic", "How Venus became so hot")
            .put("coreQuestion", "Why is Venus hotter than Mercury?")
            .put("audiencePromise", "Explain the planetary processes clearly.")
            .put("openingHook", "A nearby world hides a surprising climate.")
            .put("chapters", chapters)
            .put("closingPayoff", "Resolve the opening question with sourced evidence.")
            .put("openQuestions", JSONArray(listOf("Which early climate models best explain the transition?")))
            .toString()
    }

    private fun task() = BrainTask(
        id = "story-arc-test",
        instruction = "Create a story arc about Venus for a general English-speaking audience.",
        skillId = profile.id,
        actionKind = ActionKind.CREATE_LOCAL_DRAFT
    )

    @Test
    fun createsStructuredDraftWithHostControlledVerificationStatus() = runBlocking {
        val skill = DocumentaryStoryArchitectSkill(profile) {
            Result.success(ModelResponse(validResponse(), "test-provider"))
        }

        val output = skill.execute(task()).getOrThrow()
        val json = JSONObject(output.substringAfter("\n"))

        assertTrue(output.startsWith("[STRUCTURED STORY ARC DRAFT"))
        assertEquals("documentary_story_arc", json.getString("artifactType"))
        assertEquals(1, json.getInt("schemaVersion"))
        assertEquals("DRAFT_UNVERIFIED", json.getString("reviewStatus"))
        assertEquals("NOT_PERFORMED", json.getString("researchStatus"))
        assertEquals(3, json.getJSONArray("chapters").length())
        assertTrue(json.getJSONArray("limitations").length() >= 3)
    }

    @Test
    fun rejectsInsufficientChaptersRatherThanPassingMalformedPlan() = runBlocking {
        val invalid = JSONObject(validResponse())
            .put("chapters", JSONArray().put(JSONObject().put("id", "only-one")))
        val skill = DocumentaryStoryArchitectSkill(profile) {
            Result.success(ModelResponse(invalid.toString(), "test-provider"))
        }

        val result = skill.execute(task())
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("between 3 and 10 chapters"))
    }

    @Test
    fun rejectsMissingEvidenceNeedsForAnyChapter() = runBlocking {
        val invalid = JSONObject(validResponse())
        val chapters = invalid.getJSONArray("chapters")
        chapters.getJSONObject(0).put("evidenceNeeded", JSONArray())
        val skill = DocumentaryStoryArchitectSkill(profile) {
            Result.success(ModelResponse(invalid.toString(), "test-provider"))
        }

        val result = skill.execute(task())
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("evidenceNeeded"))
    }
}
