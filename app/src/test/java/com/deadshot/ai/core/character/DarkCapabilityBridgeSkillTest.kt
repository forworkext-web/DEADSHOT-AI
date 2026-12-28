package com.deadshot.ai.core.character

import com.deadshot.ai.core.brain.BrainTask
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkCapabilityBridgeSkillTest {
    @Test
    fun darkBoardScopeAllowsBridgeEvenWhenCharacterPresentationIsNormal() = runBlocking {
        val skill = DarkCapabilityBridgeSkill(
            activeMode = { CharacterMode.NORMAL },
            delegate = { _, _ -> "dark-board authorized receipt" }
        )
        val result = skill.execute(
            BrainTask(
                id = "dark-board-scope-test",
                instruction = "CAPABILITY: REPOSITORY_AUDIT\nTARGET: owner/project",
                skillId = skill.id,
                boardMode = "DARK"
            )
        ).getOrThrow()
        assertTrue(result.contains("dark-board authorized receipt"))
    }

    @Test
    fun normalBoardScopeBlocksBridgeEvenWhenCharacterPresentationIsDark() = runBlocking {
        val skill = DarkCapabilityBridgeSkill(
            activeMode = { CharacterMode.DARK },
            delegate = { _, _ -> error("Normal Board must not invoke Dark capability.") }
        )
        val result = skill.execute(
            BrainTask(
                id = "normal-board-scope-test",
                instruction = "CAPABILITY: REPOSITORY_AUDIT\nTARGET: owner/project",
                skillId = skill.id,
                boardMode = "NORMAL"
            )
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun repositoryAuditDelegatesOnlyToExistingReadOnlyAdapterInDarkMode() = runBlocking {
        var delegatedId = ""
        var delegatedInstruction = ""
        val skill = DarkCapabilityBridgeSkill(
            activeMode = { CharacterMode.DARK },
            delegate = { id, instruction ->
                delegatedId = id
                delegatedInstruction = instruction
                "verified read-only audit receipt"
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "dark-bridge-test",
                instruction = "CAPABILITY: REPOSITORY_AUDIT\nTARGET: owner/project",
                skillId = skill.id
            )
        ).getOrThrow()

        assertEquals("github_repository_intelligence", delegatedId)
        assertEquals("owner/project", delegatedInstruction)
        assertTrue(result.contains("verified read-only audit receipt"))
    }

    @Test
    fun bridgeFailsClosedOutsideDarkMode() = runBlocking {
        val skill = DarkCapabilityBridgeSkill(
            activeMode = { CharacterMode.NORMAL },
            delegate = { _, _ -> error("must not delegate") }
        )
        val result = skill.execute(
            BrainTask(
                id = "dark-bridge-block-test",
                instruction = "CAPABILITY: CYBER_DEPENDENCY_AUDIT",
                skillId = skill.id
            )
        )
        assertTrue(result.isFailure)
    }
    @Test
    fun securityModuleRunsOfflineAnalyzerWithoutDelegatingExternalTools() = runBlocking {
        var delegated = false
        val skill = DarkCapabilityBridgeSkill(
            activeMode = { CharacterMode.DARK },
            delegate = { _, _ ->
                delegated = true
                error("offline module must not delegate")
            }
        )
        val result = skill.execute(
            BrainTask(
                id = "dark-module-test",
                instruction = listOf("CAPABILITY: SECURITY_MODULE", "MODULE_ID: android-security-hacking", "INPUT: android:exported='true'").joinToString("\n"),
                skillId = skill.id
            )
        ).getOrThrow()

        assertTrue(result.contains("ANDROID-001"))
        assertTrue(result.contains("LIMITATIONS:"))
        assertEquals(false, delegated)
    }


    @Test
    fun batchSecurityModuleRunsAllNineteenAnalyzersOffline() = runBlocking {
        val skill = DarkCapabilityBridgeSkill(
            activeMode = { CharacterMode.DARK },
            delegate = { _, _ -> error("Batch static analysis must not call a delegate or network.") }
        )
        val result = skill.execute(
            BrainTask(
                id = "security-module-batch",
                skillId = skill.id,
                instruction = listOf(
                    "CAPABILITY: SECURITY_MODULE_BATCH",
                    "INPUT: security=none",
                    "secure_boot=false"
                ).joinToString("\n")
            )
        ).getOrThrow()
        assertTrue(result.contains("MODULES_RUN: 19"))
        assertTrue(result.contains("hardware-firmware-security"))
        assertTrue(result.contains("BATCH_LIMITATIONS:"))
    }

}
