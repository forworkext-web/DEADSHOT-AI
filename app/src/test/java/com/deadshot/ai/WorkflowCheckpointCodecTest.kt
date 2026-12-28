package com.deadshot.ai

import com.deadshot.ai.core.brain.ActionVerification
import com.deadshot.ai.core.brain.BrainTaskResult
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.WorkflowCheckpointCodec
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStepResult
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowCheckpointCodecTest {
    private val plan = WorkflowPlan(
        "creator-resume01",
        "Resume-safe documentary",
        listOf(
            WorkflowStepSpec("research", "research", "Prepare source ledger"),
            WorkflowStepSpec("script", "script", "Write script", listOf("research"), ActionKind.CREATE_LOCAL_DRAFT)
        )
    )

    @Test
    fun roundTripsValidatedPlanAndSuccessfulDependencyOutput() {
        val completed = WorkflowStepResult(
            "research",
            "research",
            WorkflowStepStatus.SUCCEEDED,
            "Verified source ledger output"
        )
        val encoded = WorkflowCheckpointCodec.encode(plan, listOf(completed))
        val decoded = WorkflowCheckpointCodec.decode(encoded, setOf("research", "script"))
        assertEquals(plan, decoded.plan)
        assertEquals(listOf(completed), decoded.completedSteps)
    }

    @Test
    fun boundsAllTwentyCompletedStepOutputsWithinCheckpointLimit() {
        val maximumPlan = WorkflowPlan(
            "creator-max-checkpoint",
            "Maximum-size checkpoint",
            (0 until 20).map { index ->
                WorkflowStepSpec("step-$index", "research", "Complete step $index")
            }
        )
        val maximumResults = maximumPlan.steps.map { step ->
            WorkflowStepResult(
                step.id,
                step.skillId,
                WorkflowStepStatus.SUCCEEDED,
                "x".repeat(4_000)
            )
        }

        val encoded = WorkflowCheckpointCodec.encode(maximumPlan, maximumResults)
        assertTrue(encoded.length <= 48_000)
        val decoded = WorkflowCheckpointCodec.decode(encoded, setOf("research"))
        assertEquals(20, decoded.completedSteps.size)
        assertTrue(decoded.completedSteps.all { it.message.length <= 1_000 })
    }

    @Test
    fun refusesToCheckpointSensitiveStepWithoutVerifiedHostReceipt() {
        val sensitivePlan = plan.copy(
            steps = listOf(WorkflowStepSpec(
                "publish", "publisher", "Publish content", actionKind = ActionKind.PUBLISH_CONTENT
            ))
        )
        val unverified = WorkflowStepResult(
            "publish", "publisher", WorkflowStepStatus.SUCCEEDED, "server returned"
        )
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowCheckpointCodec.encode(sensitivePlan, listOf(unverified))
        }
    }

    @Test
    fun roundTripsVerifiedProofReceiptForSensitiveStep() {
        val sensitivePlan = plan.copy(
            steps = listOf(WorkflowStepSpec(
                "publish", "publisher", "Publish content", actionKind = ActionKind.PUBLISH_CONTENT
            ))
        )
        val taskId = "${sensitivePlan.id}.publish"
        val verified = WorkflowStepResult(
            "publish",
            "publisher",
            WorkflowStepStatus.SUCCEEDED,
            "Published and independently verified",
            BrainTaskResult(
                taskId,
                TaskStatus.SUCCEEDED,
                "Published and independently verified",
                verification = ActionVerification.VERIFIED,
                proofReference = "youtube-state:1234567890abcdef",
                verifiedBy = "com.deadshot.ai.CreatorVerifier"
            )
        )
        val decoded = WorkflowCheckpointCodec.decode(
            WorkflowCheckpointCodec.encode(sensitivePlan, listOf(verified)),
            setOf("publisher")
        )
        assertEquals(ActionVerification.VERIFIED, decoded.completedSteps.single().taskResult?.verification)
        assertEquals(taskId, decoded.completedSteps.single().taskResult?.taskId)
        assertEquals("youtube-state:1234567890abcdef", decoded.completedSteps.single().taskResult?.proofReference)
        assertEquals("com.deadshot.ai.CreatorVerifier", decoded.completedSteps.single().taskResult?.verifiedBy)
    }

    @Test
    fun rejectsFailedStepMarkedAsCompleted() {
        val failed = WorkflowStepResult("research", "research", WorkflowStepStatus.FAILED, "not done")
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowCheckpointCodec.encode(plan, listOf(failed))
        }
    }

    @Test
    fun rejectsUnknownSpecialistInStoredPlan() {
        val encoded = WorkflowCheckpointCodec.encode(
            plan.copy(steps = listOf(WorkflowStepSpec("research", "research", "Prepare source ledger"))),
            emptyList()
        )
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowCheckpointCodec.decode(encoded, emptySet())
        }
    }

    @Test
    fun rejectsACompletedStepWhenItsDependencyIsNotCompleted() {
        val encoded = WorkflowCheckpointCodec.encode(
            plan,
            emptyList()
        )
        val tampered = encoded.replace(
            "\"completed_steps\":[]",
            "\"completed_steps\":[{\"id\":\"script\",\"skill_id\":\"script\",\"message\":\"script output\"}]"
        )
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowCheckpointCodec.decode(tampered, setOf("research", "script"))
        }
    }
}
