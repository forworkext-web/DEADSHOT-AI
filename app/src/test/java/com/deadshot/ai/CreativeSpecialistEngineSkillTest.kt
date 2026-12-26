package com.deadshot.ai

import com.deadshot.ai.core.audio.CreatorNarrationScriptExtractor
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.CreativeSpecialistEngineSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreativeSpecialistEngineSkillTest {
    @Test
    fun storyArchitectRequiresAllProductionSectionsAndPreservesSensitivity() = runBlocking {
        var captured: ModelRequest? = null
        val profile = ProfessionalSkillCatalog.find("documentary_story_architect")!!
        val engine = CreativeSpecialistEngineSkill(profile) { request ->
            captured = request
            Result.success(ModelResponse(
                """
                [CENTRAL QUESTION]
                What changed, and why does it matter?
                [AUDIENCE PROMISE]
                Explain the mechanism with evidence.
                [STORY ARC]
                Context, tension, discovery, resolution.
                [CHAPTER MAP]
                1. Context; 2. Mechanism; 3. Consequence.
                [RETENTION AND PAYOFF]
                Each chapter resolves one question and opens the next.
                [EVIDENCE SAFETY]
                Mark unsupported claims for research review.
                """.trimIndent(),
                "qwen3-1.7b"
            ))
        }
        val output = engine.execute(BrainTask(
            id = "story-001",
            instruction = "Build a story from the supplied research notes.",
            skillId = profile.id,
            actionKind = ActionKind.CREATE_LOCAL_DRAFT,
            sensitivity = DataSensitivity.PUBLIC
        )).getOrThrow()

        assertEquals(DataSensitivity.PUBLIC, captured?.sensitivity)
        assertTrue(captured?.prompt?.contains("OUTPUT CONTRACT") == true)
        assertTrue(output.contains("[CREATIVE PRODUCTION ARTEFACT"))
        assertTrue(output.contains("[EVIDENCE SAFETY]"))
        assertTrue(output.contains("not independent research verification"))
    }

    @Test
    fun scriptwriterReturnsOnlyValidatedNarrationMarkers() = runBlocking {
        val profile = ProfessionalSkillCatalog.find("documentary_scriptwriter")!!
        val narration = (1..90).joinToString(" ") { "evidence" }
        val engine = CreativeSpecialistEngineSkill(profile) {
            Result.success(ModelResponse(
                "${CreatorNarrationScriptExtractor.START_MARKER}\n$narration\n${CreatorNarrationScriptExtractor.END_MARKER}",
                "qwen3-1.7b"
            ))
        }
        val output = engine.execute(BrainTask("script-001", "Write a narration script.", profile.id)).getOrThrow()
        assertTrue(output.contains(CreatorNarrationScriptExtractor.START_MARKER))
        assertTrue(output.contains(CreatorNarrationScriptExtractor.END_MARKER))
        assertTrue(output.contains(narration))
        assertTrue(!output.contains("MODEL-ASSISTED TEXT ARTEFACT"))
    }

    @Test
    fun missingStoryboardSectionFailsClosed() = runBlocking {
        val profile = ProfessionalSkillCatalog.find("cinematic_storyboard_director")!!
        val engine = CreativeSpecialistEngineSkill(profile) {
            Result.success(ModelResponse("[SHOT LIST]\nA close-up of the subject.", "qwen3-1.7b"))
        }
        val result = engine.execute(BrainTask("storyboard-001", "Create shots.", profile.id))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("missing required sections") == true)
    }

    @Test
    fun cancellationPropagates() = runBlocking {
        val profile = ProfessionalSkillCatalog.find("motion_graphics_typography")!!
        val engine = CreativeSpecialistEngineSkill(profile) {
            throw CancellationException("cancelled")
        }
        try {
            engine.execute(BrainTask("motion-001", "Create motion cues.", profile.id))
            throw AssertionError("Cancellation should propagate.")
        } catch (cancelled: CancellationException) {
            assertEquals("cancelled", cancelled.message)
        }
    }
}
