package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRisk
import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.CancellationException

/** Typed non-success result returned by a skill which has a host-defined execution status. */
class SkillExecutionStatusException(
    val taskStatus: TaskStatus,
    message: String
) : IllegalStateException(message)

/**
 * Fail-closed executor for explicitly proposed tasks.
 * It does not invent permissions or execute unregistered skills.
 */
class TaskOrchestrator(private val skills: SkillRegistry) {
    suspend fun execute(task: BrainTask, ownerApproved: Boolean = false): BrainTaskResult {
        if (task.id.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task ID is empty.")
        if (task.instruction.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction is empty.")
        if (task.instruction.length > MAX_INSTRUCTION_CHARS) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction exceeds the supported size limit.")
        }

        val skill = skills.find(task.skillId)
            ?: return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Requested skill is not registered.")

        val skillApprovalRequired = try {
            (skill as? ApprovalAwareDeadshotSkill)?.requiresOwnerApproval(task) ?: false
        } catch (error: Exception) {
            return BrainTaskResult(
                task.id, TaskStatus.BLOCKED,
                "The skill's host approval policy could not be evaluated safely: ${error.message ?: "invalid task"}"
            )
        }
        val riskDecision = ActionRiskPolicy.decision(task.actionKind)
        val approvalRequired = task.requiresApproval || riskDecision.required || skillApprovalRequired
        if (approvalRequired && !ownerApproved) {
            val reason = when {
                riskDecision.required -> riskDecision.reason
                task.requiresApproval -> "The host marked this exact task for owner review."
                else -> "The selected skill's host policy requires approval for this specific operation."
            }
            return approvalNeeded(task, skill, riskDecision.risk, reason)
        }

        return try {
            val execution = if (skill is ApprovalAwareDeadshotSkill) {
                skill.executeWithOwnerApproval(task, ownerApproved)
            } else {
                skill.execute(task)
            }
            execution.exceptionOrNull()?.let { error ->
                if (error is CancellationException) throw error
            }
            execution.fold(
                onSuccess = { BrainTaskResult(task.id, TaskStatus.SUCCEEDED, it) },
                onFailure = { error ->
                    val status = (error as? SkillExecutionStatusException)?.taskStatus ?: TaskStatus.FAILED
                    if (status == TaskStatus.NEEDS_APPROVAL) {
                        approvalNeeded(task, skill, riskDecision.risk, error.message ?: "Further owner approval is required.")
                    } else {
                        BrainTaskResult(task.id, status, error.message ?: "Skill execution failed.")
                    }
                }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val status = (error as? SkillExecutionStatusException)?.taskStatus ?: TaskStatus.FAILED
            if (status == TaskStatus.NEEDS_APPROVAL) {
                approvalNeeded(task, skill, riskDecision.risk, error.message ?: "Further owner approval is required.")
            } else {
                BrainTaskResult(task.id, status, error.message ?: "Unexpected skill error.")
            }
        }
    }

    private fun approvalNeeded(
        task: BrainTask,
        skill: DeadshotSkill,
        policyRisk: ActionRisk,
        reason: String
    ): BrainTaskResult {
        val displayRisk = if (policyRisk == ActionRisk.ROUTINE_REVERSIBLE) ActionRisk.UNKNOWN else policyRisk
        return BrainTaskResult(
            taskId = task.id,
            status = TaskStatus.NEEDS_APPROVAL,
            message = reason,
            pendingApproval = PendingSkillApproval(
                id = task.id,
                skillId = task.skillId,
                skillName = skill.displayName,
                instruction = task.instruction,
                actionKind = task.actionKind,
                risk = displayRisk,
                reason = reason,
                sensitivity = task.sensitivity
            )
        )
    }

    private companion object {
        const val MAX_INSTRUCTION_CHARS = 16_000
    }
}
