package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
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
