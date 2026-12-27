package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRisk
import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerApprovedUiInteractionApprovalTest {
    @Test
    fun genericUiInteractionIsAlwaysSensitiveAndRequiresOwnerApproval() = runBlocking {
        val decision = ActionRiskPolicy.decision(ActionKind.INTERACT_WITH_UI)
        assertTrue(decision.required)
        assertEquals(ActionRisk.SENSITIVE_EXTERNAL, decision.risk)

        var executed = false
        val skill = object : ApprovalAwareDeadshotSkill {
            override val id = "owner_approved_ui_interaction"
            override val displayName = "Owner-approved Screen Interaction"
            override val actionKind = ActionKind.INTERACT_WITH_UI

            override fun requiresOwnerApproval(task: BrainTask): Boolean = true
            override suspend fun execute(task: BrainTask): Result<String> =
                Result.failure(SecurityException("Unapproved execution must never run."))

            override suspend fun executeWithOwnerApproval(
                task: BrainTask,
                ownerApproved: Boolean
            ): Result<String> {
                executed = ownerApproved
                return if (ownerApproved) Result.success("verified") else Result.failure(SecurityException("approval required"))
            }
        }
        val registry = SkillRegistry().apply { register(skill) }
        val orchestrator = TaskOrchestrator(registry)
        val task = BrainTask(
            id = "ui-approval-test",
            instruction = "tap exact visible text: Settings",
            skillId = skill.id,
            actionKind = ActionKind.INTERACT_WITH_UI,
            requiresApproval = false
        )

        val pending = orchestrator.execute(task, ownerApproved = false)
        assertEquals(TaskStatus.NEEDS_APPROVAL, pending.status)
        assertFalse(executed)

        val approved = orchestrator.execute(task, ownerApproved = true)
        assertEquals(TaskStatus.SUCCEEDED, approved.status)
        assertTrue(executed)
    }
}
