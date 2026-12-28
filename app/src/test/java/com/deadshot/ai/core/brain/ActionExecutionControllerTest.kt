package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionExecutionControllerTest {
    private fun task(kind: ActionKind) = BrainTask(
        id = "action-test-001",
        instruction = "test action",
        skillId = "test_action_skill",
        actionKind = kind
    )

    @Test fun dryRunNeverDispatchesTheAction() = runBlocking {
        val controller = ActionExecutionController()
        var dispatched = false
        val result = controller.execute(task(ActionKind.OPEN_APP), ActionExecutionMode.DRY_RUN, false) {
            dispatched = true
            BrainTaskResult("action-test-001", TaskStatus.SUCCEEDED, "done")
        }
        assertEquals(TaskStatus.BLOCKED, result.status)
        assertFalse(dispatched)
    }

    @Test fun guideModeNeverDispatchesAndRequestsAssistedExecution() = runBlocking {
        val controller = ActionExecutionController()
        var dispatched = false
        val result = controller.execute(task(ActionKind.OPEN_APP), ActionExecutionMode.GUIDE, false) {
            dispatched = true
            BrainTaskResult("action-test-001", TaskStatus.SUCCEEDED, "done")
        }
        assertEquals(TaskStatus.NEEDS_APPROVAL, result.status)
        assertFalse(dispatched)
    }

    @Test fun backgroundModeBlocksSensitiveActionsEvenWithoutAnApprovalFlag() = runBlocking {
        val controller = ActionExecutionController()
        var dispatched = false
        val result = controller.execute(task(ActionKind.SEND_MESSAGE), ActionExecutionMode.BACKGROUND, true) {
            dispatched = true
            BrainTaskResult("action-test-001", TaskStatus.SUCCEEDED, "sent")
        }
        assertEquals(TaskStatus.NEEDS_APPROVAL, result.status)
        assertFalse(dispatched)
    }


    @Test fun dynamicAdapterReadinessBlocksExecutionBeforeDispatch() = runBlocking {
        var invoked = false
        val skill = object : com.deadshot.ai.core.skills.DeadshotSkill,
            com.deadshot.ai.core.skills.ReadinessAwareDeadshotSkill {
            override val id = "not_ready_skill"
            override val displayName = "Not ready skill"
            override val actionKind = ActionKind.OPEN_APP
            override val executionReadiness = "NEEDS_SETUP"
            override suspend fun execute(task: BrainTask): Result<String> {
                invoked = true
                return Result.success("should not execute")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(skill) }
        val request = BrainTask(
            id = "readiness-001",
            instruction = "test readiness",
            skillId = skill.id,
            actionKind = ActionKind.OPEN_APP
        )
        val result = TaskOrchestrator(registry).execute(request)
        assertEquals(TaskStatus.BLOCKED, result.status)
        assertTrue(result.message.contains("live adapter readiness is NEEDS_SETUP"))
        assertFalse(invoked)
    }

    @Test fun dryRunPerformsHostPreflightWithoutCallingTheSkill() = runBlocking {
        var invoked = false
        val skill = object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "dry_run_skill"
            override val displayName = "Dry run skill"
            override val actionKind = ActionKind.OPEN_APP
            override suspend fun execute(task: BrainTask): Result<String> {
                invoked = true
                return Result.success("opened")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(skill) }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("dry-run-001", "inspect only", skill.id, skill.actionKind),
            mode = ActionExecutionMode.DRY_RUN
        )
        assertEquals(TaskStatus.BLOCKED, result.status)
        assertTrue(result.message.contains("DRY_RUN passed preflight"))
        assertTrue(result.message.contains("Dry run skill"))
        assertTrue(result.message.contains("No skill code"))
        assertFalse(invoked)
    }

    @Test fun guideModeExplainsThePlannedActionWithoutDispatch() = runBlocking {
        var invoked = false
        val skill = object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "guide_mode_skill"
            override val displayName = "Guide mode skill"
            override val actionKind = ActionKind.OPEN_APP
            override suspend fun execute(task: BrainTask): Result<String> {
                invoked = true
                return Result.success("opened")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(skill) }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("guide-001", "explain only", skill.id, skill.actionKind),
            mode = ActionExecutionMode.GUIDE
        )
        assertEquals(TaskStatus.NEEDS_APPROVAL, result.status)
        assertTrue(result.message.contains("GUIDE mode"))
        assertFalse(invoked)
    }

    @Test fun taskOrchestratorUsesTheSelectedDefaultExecutionMode() = runBlocking {
        var invoked = false
        val skill = object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "mode_test_skill"
            override val displayName = "Mode test"
            override val actionKind = ActionKind.OPEN_APP
            override suspend fun execute(task: BrainTask): Result<String> {
                invoked = true
                return Result.success("opened")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(skill) }
        val orchestrator = TaskOrchestrator(registry).apply { defaultMode = ActionExecutionMode.DRY_RUN }
        val result = orchestrator.execute(task(ActionKind.OPEN_APP))
        assertEquals(TaskStatus.BLOCKED, result.status)
        assertFalse(invoked)
    }

    @Test fun ownerInterruptCancelsAnActiveSkillExecution() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val skill = object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "interrupt_test_skill"
            override val displayName = "Interrupt test"
            override val actionKind = ActionKind.OPEN_APP
            override suspend fun execute(task: BrainTask): Result<String> {
                entered.complete(Unit)
                delay(60_000L)
                return Result.success("should not complete")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(skill) }
        val orchestrator = TaskOrchestrator(registry)
        val job = launch { orchestrator.execute(task(ActionKind.OPEN_APP)) }
        entered.await()
        assertTrue(orchestrator.cancelActiveExecution())
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test fun assistedModeExecutesSensitiveActionOnlyAfterOwnerApproval() = runBlocking {
        val controller = ActionExecutionController()
        var dispatched = false
        val result = controller.execute(task(ActionKind.SEND_MESSAGE), ActionExecutionMode.ASSISTED, true) {
            dispatched = true
            BrainTaskResult("action-test-001", TaskStatus.SUCCEEDED, "sent")
        }
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertTrue(dispatched)
        assertEquals(TaskStatus.SUCCEEDED, controller.snapshot.value.lastResultStatus)
    }
}
