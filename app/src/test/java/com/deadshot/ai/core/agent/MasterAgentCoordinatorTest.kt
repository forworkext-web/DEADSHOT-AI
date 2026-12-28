package com.deadshot.ai.core.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MasterAgentCoordinatorTest {
    @Test
    fun validSubsetOfBoardAgentsIsAccepted() {
        validateAgentAssignment(setOf("N1", "N2", "N3"), setOf("N1", "N3"))
    }

    @Test
    fun emptyAgentAssignmentIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            validateAgentAssignment(setOf("N1", "N2", "N3"), emptySet())
        }
    }

    @Test
    fun crossBoardOrUnknownAgentIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            validateAgentAssignment(setOf("N1", "N2", "N3"), setOf("D1"))
        }
    }

    @Test
    fun runtimeRetryTelemetryIsNotCountedAsAgentContribution() {
        val reports = listOf(
            JSONObject().put("agent_id", "N1").put("output", "research complete"),
            JSONObject().put("agent_id", "SYSTEM").put("status", "RETRYING"),
            JSONObject().put("agent_id", "N2").put("output", "production complete")
        )

        val contributions = agentContributionReports(reports)

        assertEquals(listOf("N1", "N2"), contributions.map { it.getString("agent_id") })
    }
}
