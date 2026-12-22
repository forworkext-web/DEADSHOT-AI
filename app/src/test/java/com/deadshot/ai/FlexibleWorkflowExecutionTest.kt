package com.deadshot.ai

import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStatus
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlexibleWorkflowExecutionTest {
    @Test
    fun dynamicallyComposedHundredStepWorkflowExecutesWithoutPresetTemplateLimit() = runBlocking {
        val registry = SkillRegistry()
        var executions = 0
        registry.register(object : DeadshotSkill {
            override val id = "counter_engine"
            override val displayName = "Counter Engine"
            override suspend fun execute(task: com.deadshot.ai.core.brain.BrainTask): Result<String> {
                executions++
                return Result.success("step executed: ${task.id}")
            }
        })
        val steps = (0 until 100).map { index ->
            WorkflowStepSpec(
                id = "step-${index.toString().padStart(3, '0')}",
                skillId = "counter_engine",
                instruction = "Execute dynamically requested step $index.",
                dependsOn = if (index == 0) emptyList() else listOf("step-${(index - 1).toString().padStart(3, '0')}"),
                actionKind = ActionKind.CREATE_LOCAL_DRAFT
            )
        }
        val workflow = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val plan = WorkflowPlan("dynamic-100", "User-composed workflow", steps)

        val preflight = workflow.simulate(plan)
        assertTrue(preflight.validPlan)
        assertTrue(preflight.canStart)
        val result = workflow.execute(plan)

        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertEquals(100, result.steps.size)
        assertEquals(100, executions)
    }

    @Test
    fun accountSpecialistCatalogReflectsRealReadAndApprovalGatedWriteCapabilities() {
        val profile = requireNotNull(ProfessionalSkillCatalog.find("youtube_account_specialist"))
        assertTrue(profile.requiredEngines.contains("youtube_data_api_read"))
        assertTrue(profile.requiredEngines.contains("youtube_data_api_write"))
        assertTrue(profile.requiredEngines.contains("exact_task_and_payload_approval"))
        assertTrue(profile.qualityGates.any { it.id == "mutation_approval" })
        assertTrue(profile.qualityGates.any { it.id == "upload_publish_boundary" })
        assertTrue(profile.qualityGates.none { it.id == "read_only_boundary" })
    }
}
