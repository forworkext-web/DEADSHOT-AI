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
        assertEquals(TaskStatus.FAILED, result.status)
        assertTrue(result.message.contains("could not verify"))
        assertEquals(com.deadshot.ai.core.brain.ActionVerification.UNVERIFIED, result.verification)
    }

    @Test
    fun hostVerifiedReceiptAllowsSensitiveActionSuccess() = runBlocking {
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill,
                com.deadshot.ai.core.skills.ProofAwareDeadshotSkill {
                override val id = "verified-test"
                override val displayName = "Verified test skill"
                override suspend fun execute(task: BrainTask): Result<String> = Result.success("sent")
                override fun executionProof(
                    task: BrainTask,
                    output: String
                ): com.deadshot.ai.core.brain.SkillExecutionProof =
                    com.deadshot.ai.core.brain.SkillExecutionProof(
                        taskId = task.id,
                        evidenceReference = "test-proof:12345678",
                        verifiedBy = javaClass.name
                    )
            })
        }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-verified", "Send a message", "verified-test", ActionKind.SEND_MESSAGE),
            ownerApproved = true
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(com.deadshot.ai.core.brain.ActionVerification.VERIFIED, result.verification)
    }

    @Test
    fun everySensitiveAndUnknownActionRequiresHostProof() = runBlocking {
        val riskyKinds = listOf(
            ActionKind.CHANGE_ACCOUNT_SECURITY,
            ActionKind.SHARE_PRIVATE_DATA,
            ActionKind.GRANT_PERMISSION,
            ActionKind.INSTALL_CODE_OR_APP,
            ActionKind.UNKNOWN
        )
        riskyKinds.forEachIndexed { index, kind ->
            val result = TaskOrchestrator(registry { Result.success("action returned") }).execute(
                BrainTask("proof-risk-$index", "Perform sensitive action", "test", kind),
                ownerApproved = true
            )
            assertEquals("$kind must not succeed without host proof", TaskStatus.FAILED, result.status)
            assertEquals(
                com.deadshot.ai.core.brain.ActionVerification.UNVERIFIED,
                result.verification
            )
        }
    }

    @Test
    fun skillDeclaredRiskCannotBeDowngradedByTaskClassification() = runBlocking {
        var executed = false
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill {
                override val id = "unknown-risk-skill"
                override val displayName = "Unknown risk skill"
                override val actionKind = ActionKind.UNKNOWN
                override suspend fun execute(task: BrainTask): Result<String> {
                    executed = true
                    return Result.success("remote action returned")
                }
            })
        }
        val task = BrainTask(
            "mismatched-risk",
            "Call a remote tool",
            "unknown-risk-skill",
            ActionKind.READ_CONNECTED_ACCOUNT
        )
        val approval = TaskOrchestrator(registry).execute(task)
        assertEquals(TaskStatus.NEEDS_APPROVAL, approval.status)
        assertFalse(executed)

        val unverified = TaskOrchestrator(registry).execute(task, ownerApproved = true)
        assertEquals(TaskStatus.FAILED, unverified.status)
        assertEquals(
            com.deadshot.ai.core.brain.ActionVerification.UNVERIFIED,
            unverified.verification
        )
    }

    @Test
    fun readOnlyTaskDoesNotRequireSideEffectProof() = runBlocking {
        val registry = registry { Result.success("read complete") }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("task-read", "Read local data", "test", ActionKind.READ_LOCAL_FILE)
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(com.deadshot.ai.core.brain.ActionVerification.NOT_REQUIRED, result.verification)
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
