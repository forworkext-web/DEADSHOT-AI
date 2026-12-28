package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class ActionExecutionControllerTest {
    @Test fun serializesConcurrentActionsAndClearsActiveState() = runBlocking {
        val controller = ActionExecutionController()
        val order = Collections.synchronizedList(mutableListOf<String>())
        val first = async {
            controller.execute(BrainTask("a", "read", "skill", ActionKind.READ_LOCAL_FILE), false) {
                order += "first-start"
                delay(40)
                order += "first-end"
                BrainTaskResult("a", TaskStatus.SUCCEEDED, "done")
            }
        }
        val second = async {
            controller.execute(BrainTask("b", "read", "skill", ActionKind.READ_LOCAL_FILE), false) {
                order += "second-start"
                BrainTaskResult("b", TaskStatus.SUCCEEDED, "done")
            }
        }
        first.await()
        second.await()
        assertEquals(listOf("first-start", "first-end", "second-start"), order)
        assertNull(controller.snapshot.value.activeTaskId)
    }
    @Test fun unapprovedSensitiveActionIsNotExecuted() = runBlocking {
        val controller = ActionExecutionController()
        var executed = false
        val result = controller.execute(BrainTask("c", "publish", "skill", ActionKind.PUBLISH_CONTENT), false) {
            executed = true
            BrainTaskResult("c", TaskStatus.SUCCEEDED, "done")
        }
        assertEquals(TaskStatus.NEEDS_APPROVAL, result.status)
        assertTrue(!executed)
    }
}
