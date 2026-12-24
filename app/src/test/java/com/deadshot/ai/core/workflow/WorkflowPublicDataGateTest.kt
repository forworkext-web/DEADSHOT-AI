package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProfessionalSkillProfile
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkflowPublicDataGateTest {
    private class EchoSkill(override val id: String) : DeadshotSkill {
        override val displayName: String = id
        override suspend fun execute(task: BrainTask): Result<String> = Result.success("completed:${task.instruction}")
    }

    private fun orchestrator(skillId: String): WorkflowOrchestrator {
        val registry = SkillRegistry().apply { register(EchoSkill(skillId)) }
        val profile = ProfessionalSkillProfile(
            id = skillId,
            displayName = skillId,
            mission = "Test public connector gate",
            requiredEngines = emptyList(),
            expectedOutputs = emptyList(),
            qualityGates = emptyList(),
            readiness = SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED
        )
        return WorkflowOrchestrator(TaskOrchestrator(registry), registry, listOf(profile))
    }

    private fun plan(skillId: String, instruction: String = "Inspect only the supplied public subject.") = WorkflowPlan(
        id = "privacy-test",
        title = "Privacy gate test",
        steps = listOf(
            WorkflowStepSpec(
                id = "source",
                skillId = skillId,
                instruction = instruction,
                actionKind = ActionKind.CREATE_LOCAL_DRAFT
            )
        )
    )

    @Test fun publicResearchConnectorRejectsPersonalAndConfidentialWorkflowData() = runBlocking {
        val runner = orchestrator("research_verification")
        val personal = runner.execute(plan("research_verification"), sensitivity = DataSensitivity.PERSONAL)
        val confidential = runner.execute(plan("research_verification"), sensitivity = DataSensitivity.CONFIDENTIAL)

        assertEquals(WorkflowStepStatus.BLOCKED, personal.steps.single().status)
        assertEquals(WorkflowStepStatus.BLOCKED, confidential.steps.single().status)
    }

    @Test fun publicGitHubConnectorRejectsPersonalWorkflowData() = runBlocking {
        val runner = orchestrator("github_repository_intelligence")
        val result = runner.execute(
            plan("github_repository_intelligence"),
            sensitivity = DataSensitivity.PERSONAL
        )
        assertEquals(WorkflowStepStatus.BLOCKED, result.steps.single().status)
    }

    @Test fun publicResearchConnectorCanRunForExplicitPublicWorkflowData() = runBlocking {
        val runner = orchestrator("research_verification")
        val result = runner.execute(
            plan(
                "research_verification",
                instruction = "Research public sources for the supplied topic and attach source metadata."
            ),
            sensitivity = DataSensitivity.PUBLIC
        )
        assertEquals(WorkflowStepStatus.SUCCEEDED, result.steps.single().status)
    }
}