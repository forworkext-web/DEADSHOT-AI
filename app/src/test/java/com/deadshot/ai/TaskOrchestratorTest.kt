package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskOrchestratorTest {
    @Test
    fun sensitiveActionWaitsForExplicitOwnerApproval() = runBlocking {
        var executed = false
        val registry = registry { executed = true; Result.success("done") }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-1", "Send a message", "test", ActionKind.SEND_MESSAGE)
        )
        assertEquals(TaskStatus.NEEDS_APPROVAL, result.status)
        assertFalse(executed)
    }

    @Test
    fun ownerApprovalAllowsRegisteredSensitiveSkill() = runBlocking {
        val registry = registry { Result.success("sent") }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-2", "Send a message", "test", ActionKind.SEND_MESSAGE),
            ownerApproved = true
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals("sent", result.message)
    }

    @Test
    fun unknownSkillIsBlocked() = runBlocking {
        val result = TaskOrchestrator(SkillRegistry()).execute(
            BrainTask("task-3", "Do a task", "missing", ActionKind.CREATE_LOCAL_DRAFT)
        )
        assertEquals(TaskStatus.BLOCKED, result.status)
    }

    @Test
    fun cancellationIsNotConvertedToTaskFailure() = runBlocking {
        val registry = registry { throw CancellationException("cancel requested") }
        try {
            TaskOrchestrator(registry).execute(
                BrainTask("task-4", "Read a local file", "test", ActionKind.READ_LOCAL_FILE)
            )
            throw AssertionError("Cancellation must propagate.")
        } catch (cancelled: CancellationException) {
            assertEquals("cancel requested", cancelled.message)
        }
    }

    @Test
    fun specialistDeclaredApprovalIsRequiredAndReceiptBindsExactInstruction() = runBlocking {
        var received: BrainTask? = null
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill {
                override val id = "account"
                override val displayName = "Account specialist"
                override fun requiresOwnerApproval(task: BrainTask) = true
                override suspend fun execute(task: BrainTask): Result<String> {
                    received = task
                    return Result.success("account action completed")
                }
            })
        }
        val task = BrainTask("account-1", """{"operation":"reply_comment"}""", "account")
        val orchestrator = TaskOrchestrator(registry) { 100L }

        val pending = orchestrator.execute(task)
        assertEquals(TaskStatus.NEEDS_APPROVAL, pending.status)
        assertEquals(null, received)

        val approved = orchestrator.execute(task, ownerApproved = true)
        assertEquals(TaskStatus.SUCCEEDED, approved.status)
        val receipt = received?.ownerApproval
        assertTrue(receipt != null)
        assertTrue(receipt!!.ownerConfirmed)
        assertTrue(receipt.matches(task.instruction, 100L))
        assertFalse(receipt.matches(task.instruction + " altered", 100L))
    }

    private fun registry(action: suspend () -> Result<String>): SkillRegistry = SkillRegistry().apply {
        register(object : DeadshotSkill {
            override val id = "test"
            override val displayName = "Test skill"
            override suspend fun execute(task: BrainTask): Result<String> = action()
        })
    }
}
