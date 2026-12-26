package com.deadshot.ai.core.character

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterAgentCouncilSkillTest {
    @Test
    fun normalAndDarkUseDifferentRoleCatalogues() {
        assertEquals("chief_reasoning", CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).first().id)
        assertEquals("dark_commander", CharacterAgentCatalog.rolesFor(CharacterMode.DARK).first().id)
        assertTrue(CharacterAgentCatalog.rolesFor(CharacterMode.DARK).any { it.id == "cyber_intelligence" })
        assertTrue(CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).any { it.id == "fact_checker" })
    }

    @Test
    fun councilRejectsNonQwenProviderResponses() = runBlocking {
        val skill = CharacterAgentCouncilSkill(
            generate = {
                Result.success(ModelResponse("Should be rejected", "google-gemini-interactions"))
            },
            activeMode = { CharacterMode.NORMAL }
        )
        val result = skill.execute(
            BrainTask(
                id = "agent-council-nonlocal-test",
                instruction = "Review a coding issue.",
                skillId = skill.id
            )
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("local Qwen3 Master Brain"))
    }

    @Test
    fun councilRunsBoundedSequentialLocalOnlyAgentReviewsAndSynthesis() = runBlocking {
        val requests = mutableListOf<ModelRequest>()
        val skill = CharacterAgentCouncilSkill(
            generate = { request ->
                requests += request
                Result.success(ModelResponse("Finding " + requests.size, "local-qwen3-1.7b"))
            },
            activeMode = { CharacterMode.DARK }
        )
        val result = skill.execute(
            BrainTask(
                id = "agent-council-test-01",
                instruction = "Review this Android security and performance issue.",
                skillId = skill.id
            )
        ).getOrThrow()
        assertEquals(4, requests.size)
        assertTrue(requests.all { it.providerMode == ProviderMode.LOCAL_ONLY })
        assertTrue(result.contains("# DARK Agent Council"))
        assertTrue(result.contains("## Council synthesis"))
        assertTrue(result.contains("STATUS: MODEL_REVIEW_ONLY"))
        assertTrue(result.contains("EVIDENCE: none independently collected"))
        assertTrue(result.contains("ASSUMPTIONS: model-generated"))
        assertTrue(result.contains("UNCERTAINTIES: unresolved"))
        assertTrue(result.contains("RISKS: model-identified only"))
        assertTrue(result.contains("## Execution receipt"))
        assertTrue(result.contains("tool_receipts: none"))
        assertTrue(result.contains("shared local Qwen3 model role-conditioned review"))
    }
}
