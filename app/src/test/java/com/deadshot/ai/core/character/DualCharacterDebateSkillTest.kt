package com.deadshot.ai.core.character

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DualCharacterDebateSkillTest {
    @Test
    fun debateRunsFourOrderedLocalOnlyRoundsAndReturnsVerificationNote() = runBlocking {
        val requests = mutableListOf<ModelRequest>()
        val skill = DualCharacterDebateSkill(
            generate = { request ->
                requests.add(request)
                Result.success(ModelResponse("Contribution " + requests.size, "local-qwen3-1.7b"))
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "debate-test-0001",
                instruction = "Improve the DEADSHOT chat experience.",
                skillId = skill.id
            )
        ).getOrThrow()

        assertEquals(4, requests.size)
        assertTrue(requests.all { it.providerMode == ProviderMode.LOCAL_ONLY })
        assertTrue(result.indexOf("NORMAL — INDEPENDENT PROPOSAL") < result.indexOf("DARK — CRITICAL COUNTER-ANALYSIS"))
        assertTrue(result.indexOf("DARK — CRITICAL COUNTER-ANALYSIS") < result.indexOf("NORMAL — RESPONSE AND REFINEMENT"))
        assertTrue(result.contains("not independent multi-model consensus"))
    }

    @Test
    fun debateVoiceIntentRequiresExplicitTwoCharacterAndDebatePhrase() {
        assertEquals(
            "তোমরা দুজন এই পরিকল্পনা নিয়ে Debate করো",
            DualCharacterDebateIntent.extractTopic("তোমরা দুজন এই পরিকল্পনা নিয়ে Debate করো")
        )
        assertEquals(
            "You two discuss together whether this design is sound",
            DualCharacterDebateIntent.extractTopic("You two discuss together whether this design is sound")
        )
        assertEquals(null, DualCharacterDebateIntent.extractTopic("I want to debate this topic"))
        assertEquals(null, DualCharacterDebateIntent.extractTopic("তোমরা দুজন কেমন আছো"))
    }
}
