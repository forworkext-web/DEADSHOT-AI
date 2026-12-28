package com.deadshot.ai

import com.deadshot.ai.core.brain.ActionVerification
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ActionKindAwareDeadshotSkill
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.DeferredExecutionAwareSkill
import com.deadshot.ai.core.skills.ProofAwareDeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.SafeRetryDeadshotSkill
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
    fun unverifiedSensitiveActionIsNotReportedAsSuccessful() = runBlocking {
        val registry = registry { Result.success("sent") }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-2", "Send a message", "test", ActionKind.SEND_MESSAGE),
            ownerApproved = true
        )
        assertEquals(TaskStatus.BLOCKED, result.status)
        assertEquals(ActionVerification.UNVERIFIED, result.verification)
        assertEquals(true, result.message.contains("Do not replay it automatically"))
    }

    @Test
    fun hostProofAllowsVerifiedSensitiveActionToSucceed() = runBlocking {
        val registry = SkillRegistry().apply {
            register(object : ProofAwareDeadshotSkill {
                override val id = "test"
                override val displayName = "Verified test skill"
                override suspend fun execute(task: BrainTask): Result<String> = Result.success("sent")
                override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? =
                    if (output == "sent") SkillExecutionProof(task.id, "test-proof:12345678", javaClass.name) else null
            })
        }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-verified", "Send a message", "test", ActionKind.SEND_MESSAGE),
            ownerApproved = true
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(ActionVerification.VERIFIED, result.verification)
        assertEquals("test-proof:12345678", result.proofReference)
        assertTrue(result.verifiedBy?.startsWith("com.deadshot.ai.TaskOrchestratorTest") == true)
        assertEquals("sent", result.message)
    }

    @Test
    fun durableExternalWorkRemainsQueuedUntilTheHostReportsCompletion() = runBlocking {
        val deferred = object : DeadshotSkill, ActionKindAwareDeadshotSkill,
            ApprovalAwareDeadshotSkill, DeferredExecutionAwareSkill {
            override val id = "upload"
            override val displayName = "Private upload"
            override fun actionKindFor(task: BrainTask) = ActionKind.PUBLISH_CONTENT
            override fun requiresOwnerApproval(task: BrainTask) = true
            override suspend fun execute(task: BrainTask): Result<String> =
                Result.success("[UPLOAD QUEUED] Work ID: 12345678")
            override suspend fun executeWithOwnerApproval(
                task: BrainTask,
                ownerApproved: Boolean
            ): Result<String> = if (ownerApproved) execute(task)
                else Result.failure(IllegalStateException("fresh approval required"))
            override fun isDeferredExecution(task: BrainTask, output: String): Boolean =
                output.startsWith("[UPLOAD QUEUED]") && output.contains("Work ID:")
        }
        val registry = SkillRegistry().apply { register(deferred) }
        val task = BrainTask("upload-task01", "queue job", "upload")
        assertEquals(TaskStatus.NEEDS_APPROVAL, TaskOrchestrator(registry).execute(task).status)

        val result = TaskOrchestrator(registry).execute(task, ownerApproved = true)
        assertEquals(TaskStatus.QUEUED, result.status)
        assertEquals(ActionVerification.UNVERIFIED, result.verification)
        assertTrue(result.message.contains("[UPLOAD QUEUED]"))
    }

    @Test
    fun ambiguousSideEffectFailureNeverReceivesAutomaticRetryBudget() = runBlocking {
        val registry = SkillRegistry().apply {
            register(object : SafeRetryDeadshotSkill {
                override val id = "test"
                override val displayName = "Retryable test skill"
                override val maxAutomaticAttempts = 3
                override fun isRetryableFailure(error: Throwable): Boolean = true
                override suspend fun execute(task: BrainTask): Result<String> =
                    Result.failure(IllegalStateException("network timeout after dispatch"))
            })
        }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-ambiguous", "Send one message", "test", ActionKind.SEND_MESSAGE),
            ownerApproved = true
        )
        assertEquals(TaskStatus.FAILED, result.status)
        assertEquals(1, result.safeRetryLimit)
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

    private fun registry(action: suspend () -> Result<String>): SkillRegistry = SkillRegistry().apply {
        register(object : DeadshotSkill {
            override val id = "test"
            override val displayName = "Test skill"
            override suspend fun execute(task: BrainTask): Result<String> = action()
        })
    }
}
