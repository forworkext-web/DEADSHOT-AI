package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskOrchestratorTest {
    private fun task() = BrainTask(
        id = "task-test",
        instruction = "perform a safe local operation",
        skillId = "test_skill",
        actionKind = ActionKind.CREATE_LOCAL_DRAFT,
        boardMode = "NORMAL"
    )

    @Test
    fun transientIoFailureIsMarkedRetryable() = kotlinx.coroutines.runBlocking {
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill {
                override val id = "test_skill"
                override val displayName = "Test skill"
                override suspend fun execute(task: BrainTask): Result<String> =
                    Result.failure(IllegalStateException("transport wrapper", IOException("socket timeout")))
            })
        }

        val result = TaskOrchestrator(registry).execute(task(), ownerApproved = true)

        assertTrue(result.status == TaskStatus.FAILED)
        assertTrue(result.retryable)
    }

    @Test
    fun validationFailureIsNotMarkedRetryable() = kotlinx.coroutines.runBlocking {
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill {
                override val id = "test_skill"
                override val displayName = "Test skill"
                override suspend fun execute(task: BrainTask): Result<String> =
                    Result.failure(IllegalArgumentException("invalid input"))
            })
        }

        val result = TaskOrchestrator(registry).execute(task(), ownerApproved = true)

        assertTrue(result.status == TaskStatus.FAILED)
        assertFalse(result.retryable)
    }
}
