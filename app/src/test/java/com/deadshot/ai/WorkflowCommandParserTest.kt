package com.deadshot.ai

import com.deadshot.ai.core.workflow.WorkflowCommandParser
import org.junit.Assert.*
import org.junit.Test

class WorkflowCommandParserTest {
    @Test fun explicitWorkflowCommandExtractsNaturalLanguageRequest() {
        val parsed = WorkflowCommandParser.parse("  /workflow research my new topic, write a script, and create a storyboard  ")
        assertTrue(parsed.isExplicitCommand)
        assertNull(parsed.error)
        assertEquals("research my new topic, write a script, and create a storyboard", parsed.request)
    }

    @Test fun ordinaryChatIsNotMistakenForACommand() {
        assertFalse(WorkflowCommandParser.parse("Please explain workflow orchestration").isExplicitCommand)
        assertFalse(WorkflowCommandParser.parse("/workflowx run something").isExplicitCommand)
    }

    @Test fun emptyAndOversizedCommandsAreRejected() {
        val empty = WorkflowCommandParser.parse("/workflow")
        assertTrue(empty.isExplicitCommand)
        assertNotNull(empty.error)
        val large = WorkflowCommandParser.parse("/workflow " + "x".repeat(4_001))
        assertTrue(large.isExplicitCommand)
        assertNotNull(large.error)
    }
}
