package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.CancellationException

/**
 * Fail-closed executor. Only the host's explicit approval input can create a
 * short-lived receipt, and that receipt is bound to the exact task instruction.
 */
class TaskOrchestrator(
    private val skills: SkillRegistry,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun execute(task: BrainTask, ownerApproved: Boolean = false): BrainTaskResult {
        if (task.id.isBlank()) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task ID is empty.")
        }
        if (task.instruction.isBlank()) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction is empty.")
        }
        if (task.instruction.length > MAX_INSTRUCTION_CHARS) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction exceeds the supported size limit.")
        }

        val skill = skills.find(task.skillId)
            ?: return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Requested skill is not registered.")

        // The skill-specific gate is host code, not a model-provided claim.
        val specialistApprovalRequired = runCatching {
            skill.requiresOwnerApproval(task)
        }.getOrDefault(true)
        val approvalRequired = task.requiresApproval ||
            ActionRiskPolicy.decision(task.actionKind).required ||
            specialistApprovalRequired

        if (approvalRequired && !ownerApproved) {
            return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "Owner approval is required before execution.")
        }

        // Never trust a receipt supplied in a task object: mint one only from this
        // explicit host approval event and bind it to the exact instruction bytes.
        val executionTask = if (approvalRequired) {
            val approvedAt = now()
            task.copy(
                ownerApproval = TaskOwnerApprovalReceipt(
                    instructionSha256 = TaskOwnerApprovalReceipt.sha256(task.instruction),
                    approvedAtEpochMillis = approvedAt,
                    expiresAtEpochMillis = approvedAt + TaskOwnerApprovalReceipt.MAX_AGE_MILLIS,
                    ownerConfirmed = ownerApproved
                )
            )
        } else {
            task.copy(ownerApproval = null)
        }

        return try {
            val execution = skill.execute(executionTask)
            execution.exceptionOrNull()?.let { error ->
                if (error is CancellationException) throw error
            }
            execution.fold(
                onSuccess = { BrainTaskResult(task.id, TaskStatus.SUCCEEDED, it) },
                onFailure = { BrainTaskResult(task.id, TaskStatus.FAILED, it.message ?: "Skill execution failed.") }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            BrainTaskResult(task.id, TaskStatus.FAILED, error.message ?: "Unexpected skill error.")
        }
    }

    private companion object {
        const val MAX_INSTRUCTION_CHARS = 16_000
    }
}
