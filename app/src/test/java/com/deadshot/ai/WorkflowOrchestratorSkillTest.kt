package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.WorkflowOrchestratorSkill
import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowOrchestratorSkillTest {
    @Test
    fun masterBrainWorkflowToolExecutesOnlyRegisteredRequiredSpecialists() = runBlocking {
        val topic = "How the Sundarbans protect coastal communities"
        val profileMemory = "English educational documentaries for global learners."
        val expectedPlan = CreatorWorkflowPlanFactory.create(
            "test-workflow01", "Research & Script", topic
        )
        val called = mutableListOf<BrainTask>()
        val registry = SkillRegistry()
        expectedPlan.steps.map { it.skillId }.distinct().forEach { skillId ->
            registry.register(object : DeadshotSkill {
                override val id = skillId
                override val displayName = skillId
                override val actionKind = ActionKind.CREATE_LOCAL_DRAFT
                override suspend fun execute(task: BrainTask): Result<String> {
                    called += task
                    return Result.success("Executed $skillId")
                }
            })
        }

        val profiles = ProfessionalSkillCatalog.runtimeProfiles()
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, profiles)
        val skill = WorkflowOrchestratorSkill(
            profiles.single { it.id == "workflow_orchestrator" },
            runner
        )
        val result = skill.execute(
            BrainTask(
                id = "qwen-workflow-test01",
                instruction = """
                    FORMAT: Research & Script
                    TOPIC: $topic
                    CHANNEL_ID: the_cosmic_lens
                    CHANNEL_NAME: The Cosmic Lens
                    CHANNEL_PROFILE_MEMORY: $profileMemory
                """.trimIndent(),
                skillId = "workflow_orchestrator",
                actionKind = ActionKind.CREATE_LOCAL_DRAFT,
                requiresApproval = false,
                sensitivity = DataSensitivity.PUBLIC
            )
        ).getOrThrow()

        assertEquals(expectedPlan.steps.size, called.size)
        assertEquals(expectedPlan.steps.map { it.skillId }, called.map { it.skillId })
        assertTrue(called.all { it.instruction.contains("OWNER-SELECTED TOPIC: $topic") })
        assertTrue(called.all { it.instruction.contains("CHANNEL_PROFILE_MEMORY: $profileMemory") })
        assertTrue(result.contains("WORKFLOW_STATUS: ${WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS}"))
        assertTrue(result.contains("Only registered local adapters were invoked"))
    }

    @Test
    fun missingTopicAndUnsupportedBatchFormatFailClosed() = runBlocking {
        val profiles = ProfessionalSkillCatalog.runtimeProfiles()
        val registry = SkillRegistry()
        val skill = WorkflowOrchestratorSkill(
            profiles.single { it.id == "workflow_orchestrator" },
            WorkflowOrchestrator(TaskOrchestrator(registry), registry, profiles)
        )
        val missingTopic = skill.execute(
            BrainTask(
                id = "qwen-workflow-test02",
                instruction = "FORMAT: Research & Script",
                skillId = "workflow_orchestrator"
            )
        )
        assertTrue(missingTopic.isFailure)

        val wrongFormat = skill.execute(
            BrainTask(
                id = "qwen-workflow-test03",
                instruction = "FORMAT: Three YouTube Shorts\nTOPIC: oceans",
                skillId = "workflow_orchestrator"
            )
        )
        assertTrue(wrongFormat.isFailure)
    }
}
