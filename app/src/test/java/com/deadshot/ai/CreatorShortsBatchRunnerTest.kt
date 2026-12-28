package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.workflow.CreatorShortsBatchRunner
import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorShortsBatchRunnerTest {
    private fun runner(failWorkflowId: String? = null): CreatorShortsBatchRunner {
        val profiles = ProfessionalSkillCatalog.runtimeProfiles().map {
            it.copy(readiness = SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED)
        }
        val registry = SkillRegistry()
        profiles.forEach { profile ->
            registry.register(object : DeadshotSkill {
                override val id: String = profile.id
                override val displayName: String = profile.displayName
                override suspend fun execute(task: BrainTask): Result<String> =
                    if (failWorkflowId != null && task.id.startsWith("$failWorkflowId.")) {
                        Result.failure(IllegalStateException("simulated per-Short failure"))
                    } else {
                        Result.success("Executed ${profile.id} for ${task.id}")
                    }
            })
        }
        return CreatorShortsBatchRunner(
            WorkflowOrchestrator(TaskOrchestrator(registry), registry, profiles)
        )
    }

    private fun batch() = CreatorWorkflowPlanFactory.createThreeShortsBatch(
        "creator-batch01",
        "Venus atmosphere",
        listOf("Extreme surface heat", "The runaway greenhouse", "Why clouds are acidic")
    )

    @Test
    fun runsThreeIndependentShortWorkflowsAndReportsCompleteOnlyAfterAllThree() = runBlocking {
        val saved = mutableListOf<String>()
        val result = runner().execute(batch(), onShortFinished = { saved += it.workflowId })
        assertEquals(3, result.shorts.size)
        assertEquals(3, result.completedShortCount)
        assertTrue(result.isFullyComplete)
        assertEquals(result.shorts.map { it.workflowId }, saved)
        assertTrue(result.shorts.all { it.status == WorkflowStatus.COMPLETED })
    }

    @Test
    fun oneFailedShortDoesNotEraseOtherCompletedShorts() = runBlocking {
        val failedId = "creator-batch01-short-2"
        val result = runner(failedId).execute(batch())
        assertEquals(3, result.shorts.size)
        assertEquals(2, result.completedShortCount)
        assertFalse(result.isFullyComplete)
        assertEquals(WorkflowStatus.COMPLETED, result.shorts[0].status)
        assertEquals(WorkflowStatus.FAILED, result.shorts[1].status)
        assertEquals(WorkflowStatus.COMPLETED, result.shorts[2].status)
    }
}
