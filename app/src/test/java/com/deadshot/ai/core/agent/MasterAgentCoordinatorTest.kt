package com.deadshot.ai.core.agent

import com.deadshot.ai.core.brain.BrainTaskResult
import com.deadshot.ai.core.brain.TaskStatus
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
    fun retryableSkillFailureIsPropagatedToTheDurableWorker() {
        val retryable = BrainTaskResult("task", TaskStatus.FAILED, "socket timeout", safeRetryLimit = 2)
        val terminal = BrainTaskResult("task", TaskStatus.FAILED, "invalid input", safeRetryLimit = 1)

        val retrySignal = retryableAgentSkillFailure("N1", "research_verification", retryable)
        assertEquals(true, retrySignal is java.io.IOException)
        assertEquals(null, retryableAgentSkillFailure("N1", "research_verification", terminal))
    }

    @Test
    fun retryableMasterBrainTransportFailureIsPropagatedButValidationIsTerminal() {
        val io = IllegalStateException("provider request", java.io.IOException("connection reset"))
        val invalid = IllegalArgumentException("unsupported prompt")
        assertEquals(true, retryableAgentModelFailure("N2", io) is java.io.IOException)
        assertEquals(null, retryableAgentModelFailure("N2", invalid))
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

    @Test
    fun mixedVerifiedAndFailedSkillsAreReportedAsPartial() {
        val reports = listOf(
            JSONObject().put("skill_id", "video_editor")
                .put("execution", "REGISTERED_SKILL_ADAPTER").put("status", "SUCCEEDED"),
            JSONObject().put("skill_id", "sound_designer")
                .put("execution", "REGISTERED_SKILL_ADAPTER").put("status", "FAILED")
        )

        assertEquals("PARTIAL", aggregateAgentSkillStatus(reports))
    }

    @Test
    fun allVerifiedSkillsAreReportedAsSucceeded() {
        val reports = listOf(
            JSONObject().put("skill_id", "video_editor")
                .put("execution", "REGISTERED_SKILL_ADAPTER").put("status", "SUCCEEDED"),
            JSONObject().put("skill_id", "sound_designer")
                .put("execution", "REGISTERED_SKILL_ADAPTER").put("status", "SUCCEEDED")
        )

        assertEquals("SUCCEEDED", aggregateAgentSkillStatus(reports))
    }

    @Test
    fun modelAssistedOnlyWorkIsNotPromotedToVerifiedSuccess() {
        val reports = listOf(
            JSONObject().put("skill_id", "scriptwriter")
                .put("execution", "MODEL_ASSISTED_ANALYSIS_ONLY").put("status", "ANALYSIS_ONLY")
        )

        assertEquals("ANALYSIS_ONLY", aggregateAgentSkillStatus(reports))
    }

    @Test
    fun publicBoardRequestsDoNotReusePersonalContext() {
        assertEquals(true, isPublicBoardRequest(BoardMode.NORMAL, "Research public history using public sources."))
        assertEquals(false, isPublicBoardRequest(BoardMode.NORMAL, "Research my account activity."))
        assertEquals(false, isPublicBoardRequest(BoardMode.DARK, "Research public sources."))
    }

    @Test
    fun researchSkillSensitivityIsConservativeAndDarkRemainsConfidential() {
        assertEquals(
            com.deadshot.ai.core.brain.DataSensitivity.PUBLIC,
            boardTaskSensitivity(BoardMode.NORMAL, "research_verification", "Research public history using public sources.")
        )
        assertEquals(
            com.deadshot.ai.core.brain.DataSensitivity.PERSONAL,
            boardTaskSensitivity(BoardMode.NORMAL, "research_verification", "Research my account activity.")
        )
        assertEquals(
            com.deadshot.ai.core.brain.DataSensitivity.CONFIDENTIAL,
            boardTaskSensitivity(BoardMode.NORMAL, "research_verification", "Research this API key and password.")
        )
        assertEquals(
            com.deadshot.ai.core.brain.DataSensitivity.CONFIDENTIAL,
            boardTaskSensitivity(BoardMode.DARK, "research_verification", "Research public sources.")
        )
    }


    @Test
    fun interruptedWorkPausesUnlessOwnerControlIsCancel() {
        assertEquals("PAUSED", backgroundTaskStatusAfterInterruption("RUN"))
        assertEquals("PAUSED", backgroundTaskStatusAfterInterruption("PAUSE"))
        assertEquals("CANCELLED", backgroundTaskStatusAfterInterruption("CANCEL"))
    }

}
