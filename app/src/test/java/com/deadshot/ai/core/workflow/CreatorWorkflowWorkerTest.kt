package com.deadshot.ai.core.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CreatorWorkflowWorkerTest {
    @Test
    fun activeWorkflowBecomesResumableAfterInterruption() {
        assertEquals("PAUSED_INTERRUPTED", creatorWorkflowStatusAfterInterruption("RUNNING"))
        assertEquals("PAUSED_INTERRUPTED", creatorWorkflowStatusAfterInterruption("READY"))
    }

    @Test
    fun existingPauseReasonsArePreserved() {
        assertEquals("PAUSED_RESOURCE_LOW_BATTERY", creatorWorkflowStatusAfterInterruption("PAUSED_RESOURCE_LOW_BATTERY"))
        assertEquals("PAUSED_FOR_APPROVAL", creatorWorkflowStatusAfterInterruption("PAUSED_FOR_APPROVAL"))
    }

    @Test
    fun terminalResultsAreNotOverwritten() {
        listOf("COMPLETED", "COMPLETED_WITH_TEXT_ONLY_STEPS", "BLOCKED", "FAILED", "CANCELLED")
            .forEach { assertNull(creatorWorkflowStatusAfterInterruption(it)) }
    }
}
