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
    fun boardScopeOverridesCharacterPresentationMode() {
        assertEquals(CharacterMode.NORMAL, characterModeForBoard("NORMAL", CharacterMode.DARK))
        assertEquals(CharacterMode.DARK, characterModeForBoard("DARK", CharacterMode.NORMAL))
        assertEquals(CharacterMode.DARK, characterModeForBoard(null, CharacterMode.DARK))
    }

    @Test
    fun normalAndDarkUseDifferentRoleCatalogues() {
        assertEquals("chief_reasoning", CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).first().id)
        assertEquals("dark_commander", CharacterAgentCatalog.rolesFor(CharacterMode.DARK).first().id)
        assertTrue(CharacterAgentCatalog.rolesFor(CharacterMode.DARK).any { it.id == "cyber_intelligence" })
        assertTrue(CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).any { it.id == "fact_checker" })
        assertTrue(CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).any { it.id == "evidence_collector" })
        assertTrue(CharacterAgentCatalog.rolesFor(CharacterMode.DARK).any { it.id == "independent_tester" })
        assertEquals(22, CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).size)
        assertEquals(25, CharacterAgentCatalog.rolesFor(CharacterMode.DARK).size)
        val sharedRoleIds = setOf(
            "debate_moderator", "opposing_analyst", "evidence_collector", "consensus_builder",
            "hallucination_auditor", "requirement_auditor", "resource_manager",
            "mission_archivist", "outcome_predictor", "independent_tester"
        )
        assertEquals(
            sharedRoleIds,
            CharacterAgentCatalog.rolesFor(CharacterMode.NORMAL).map { it.id }.toSet().intersect(sharedRoleIds)
        )
        assertEquals(
            sharedRoleIds,
            CharacterAgentCatalog.rolesFor(CharacterMode.DARK).map { it.id }.toSet().intersect(sharedRoleIds)
        )
        assertTrue(
            CharacterAgentCatalog.selectFor(CharacterMode.DARK, "collect evidence and sources", limit = 4)
                .any { it.id == "evidence_collector" }
        )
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
    fun darkCouncilExecutesOnlyExplicitAllowlistedCapabilityAndCarriesReceipt() = runBlocking {
        var toolCalls = 0
        val skill = CharacterAgentCouncilSkill(
            generate = { request ->
                Result.success(ModelResponse("Finding " + request.prompt.length, "local-qwen3-1.7b"))
            },
            activeMode = { CharacterMode.DARK },
            executeDarkCapability = { instruction, _ ->
                toolCalls++
                assertTrue(instruction.contains("CAPABILITY: TERMINAL_DIAGNOSTICS"))
                listOf("HOST_TOOL_RECEIPT", "SKILL_ID: dark_capability_bridge", "STATUS: SUCCEEDED", "RESULT: read-only diagnostics").joinToString("\n")
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "agent-council-host-tool-test",
                instruction = "CAPABILITY: TERMINAL_DIAGNOSTICS",
                skillId = skill.id
            )
        ).getOrThrow()
        assertEquals(1, toolCalls)
        assertTrue(result.contains("SKILL_ID: dark_capability_bridge"))
        assertTrue(result.contains("STATUS: SUCCEEDED"))
        assertTrue(result.contains("read-only diagnostics"))
        assertTrue(result.contains("verification: the host tool was invoked"))
    }

    @Test
    fun blockedHostToolReceiptIsPreservedWithoutPromotionToSuccess() = runBlocking {
        val skill = CharacterAgentCouncilSkill(
            generate = { Result.success(ModelResponse("Finding", "local-qwen3-1.7b")) },
            activeMode = { CharacterMode.DARK },
            executeDarkCapability = { _, _ ->
                "HOST_TOOL_RECEIPT\nSKILL_ID: dark_capability_bridge\nSTATUS: BLOCKED\nRESULT: host approval required"
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "agent-council-blocked-tool-test",
                instruction = "CAPABILITY: ENGINEERING_STATUS\nTARGET: 0123456789abcdef0123456789abcdef01234567",
                skillId = skill.id
            )
        ).getOrThrow()
        assertTrue(result.contains("STATUS: BLOCKED"))
        assertTrue(result.contains("host approval required"))
        assertTrue(result.contains("tool_receipts: HOST_TOOL_RECEIPT"))
        assertTrue(result.contains("status: MODEL_REVIEW_ONLY"))
    }

    @Test
    fun darkCapabilityRequestFailsClosedWithoutConfiguredHostExecutor() = runBlocking {
        val skill = CharacterAgentCouncilSkill(
            generate = { Result.success(ModelResponse("Should not run", "local-qwen3-1.7b")) },
            activeMode = { CharacterMode.DARK }
        )
        val result = skill.execute(
            BrainTask(
                id = "dark-agent-no-host-executor-test",
                instruction = "CAPABILITY: TERMINAL_DIAGNOSTICS",
                skillId = skill.id
            )
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("executor is not configured"))
    }

    @Test
    fun normalCouncilNeverExecutesDarkCapabilities() = runBlocking {
        var toolCalls = 0
        val skill = CharacterAgentCouncilSkill(
            generate = { Result.success(ModelResponse("Finding", "local-qwen3-1.7b")) },
            activeMode = { CharacterMode.NORMAL },
            executeDarkCapability = { _, _ ->
                toolCalls++
                "should never execute"
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "normal-agent-no-dark-tool-test",
                instruction = "CAPABILITY: TERMINAL_DIAGNOSTICS",
                skillId = skill.id
            )
        ).getOrThrow()
        assertEquals(0, toolCalls)
        assertTrue(result.contains("tool_receipts: none"))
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
        assertTrue(requests.first().prompt.contains("DARK CHARACTER — DEFENSIVE SECURITY DOSSIER CONTEXT"))
        assertTrue(requests.first().prompt.contains("Advanced SQL Injection"))
        assertTrue(requests.first().prompt.contains("BOLA"))
        assertTrue(requests.first().prompt.contains("Wireshark"))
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
    @Test
    fun securityModuleCapabilityIsDispatchedOnlyInDarkMode() = runBlocking {
        var toolCalls = 0
        val skill = CharacterAgentCouncilSkill(
            generate = { Result.success(ModelResponse("Finding", "local-qwen3-1.7b")) },
            activeMode = { CharacterMode.DARK },
            executeDarkCapability = { instruction, _ ->
                toolCalls++
                assertTrue(instruction.contains("CAPABILITY: SECURITY_MODULE"))
                listOf("HOST_TOOL_RECEIPT", "SKILL_ID: dark_capability_bridge", "STATUS: SUCCEEDED", "RESULT: offline module analysis").joinToString("\n")
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "dark-security-module-dispatch",
                instruction = listOf("CAPABILITY: SECURITY_MODULE", "MODULE_ID: secure-code-review", "INPUT: api_key='not-a-real-secret'").joinToString("\n"),
                skillId = skill.id
            )
        ).getOrThrow()
        assertEquals(1, toolCalls)
        assertTrue(result.contains("offline module analysis"))
    }

}
