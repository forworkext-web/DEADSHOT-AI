package com.deadshot.ai.core.brain

import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainSkillToolDispatchTest {
    private class EchoSkill(override val id: String = "test_echo_skill") : DeadshotSkill {
        override val displayName: String = "Echo Skill"
        override suspend fun execute(task: BrainTask): Result<String> =
            Result.success("echo:${task.instruction}")
    }

    @Test fun onlyRegisteredToolsAreAdvertisedAndInvokable() = runBlocking {
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())
        val tools = brain.availableCallableTools()

        assertEquals(listOf("test_echo_skill"), tools.map { it.skillId })
        val result = brain.executeSkillToolCall("test_echo_skill", "draft a test")
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals("echo:draft a test", result.message)
    }

    @Test fun unknownSkillsAreBlocked() = runBlocking {
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        val result = brain.executeSkillToolCall("unregistered_skill", "run")
        assertEquals(TaskStatus.BLOCKED, result.status)
    }

    @Test fun publicNetworkSkillsRejectPersonalOrConfidentialData() = runBlocking {
        val registry = SkillRegistry().apply {
            register(EchoSkill("github_repository_intelligence"))
        }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        val personal = brain.executeSkillToolCall(
            "github_repository_intelligence", "inspect example/repo", DataSensitivity.PERSONAL
        )
        val confidential = brain.executeSkillToolCall(
            "github_repository_intelligence", "inspect example/repo", DataSensitivity.CONFIDENTIAL
        )
        assertEquals(TaskStatus.BLOCKED, personal.status)
        assertEquals(TaskStatus.BLOCKED, confidential.status)
    }

    @Test fun taskInstructionIsRequiredAndBounded() = runBlocking {
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        assertEquals(TaskStatus.BLOCKED, brain.executeSkillToolCall("test_echo_skill", " ").status)
        assertEquals(TaskStatus.BLOCKED, brain.executeSkillToolCall("test_echo_skill", "x".repeat(12_001)).status)
    }
}