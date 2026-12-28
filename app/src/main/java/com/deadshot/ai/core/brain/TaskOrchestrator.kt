package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.ActionKindAwareDeadshotSkill
import com.deadshot.ai.core.skills.DeferredExecutionAwareSkill
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.SafeRetryDeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.SkillBoardPermissionPolicy
import kotlinx.coroutines.CancellationException
import com.deadshot.ai.core.telemetry.ExecutionClockStage
import com.deadshot.ai.core.telemetry.ExecutionTelemetry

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
    private val actionController = ActionExecutionController()

    fun cancel(taskId: String): Boolean = actionController.cancel(taskId)
    fun cancelAll(): Int = actionController.cancelAll()
    fun activeActionCount(): Int = actionController.activeTaskCount()

    suspend fun execute(task: BrainTask, ownerApproved: Boolean = false): BrainTaskResult {
        if (task.id.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task ID is empty.")
        if (task.instruction.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction is empty.")
        if (task.instruction.length > MAX_INSTRUCTION_CHARS) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction exceeds the supported size limit.")
        }

        val skill = skills.find(task.skillId)
            ?: return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Requested skill is not registered.")

        val executionTask = try {
            val hostActionKind = (skill as? ActionKindAwareDeadshotSkill)?.actionKindFor(task)
                ?: task.actionKind
            task.copy(actionKind = ActionRiskPolicy.stricter(task.actionKind, hostActionKind))
        } catch (error: Exception) {
            return BrainTaskResult(
                task.id,
                TaskStatus.BLOCKED,
                "The host could not safely classify this action: ${error.message ?: "invalid task"}"
            )
        }

        task.boardMode?.let { board ->
            if (!SkillBoardPermissionPolicy.isAllowed(board, task.skillId)) {
                return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Skill ${task.skillId} is not permitted on the ${board} Board.")
            }
        }

        val skillApprovalRequired = try {
            (skill as? ApprovalAwareDeadshotSkill)?.requiresOwnerApproval(executionTask) ?: false
        } catch (error: Exception) {
            return BrainTaskResult(
                task.id, TaskStatus.BLOCKED,
                "The skill's host approval policy could not be evaluated safely: ${error.message ?: "invalid task"}"
            )
        }
        val approvalRequired = executionTask.requiresApproval ||
            ActionRiskPolicy.decision(executionTask.actionKind).required ||
            skillApprovalRequired
        if (approvalRequired && !ownerApproved) {
            return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "Owner approval is required before execution.")
        }

        val dispatchRequestedAt = System.nanoTime()
        return actionController.execute(executionTask.id, executionTask.actionKind) {
            ExecutionTelemetry.record(
                ExecutionClockStage.DISPATCH,
                ((System.nanoTime() - dispatchRequestedAt) / 1_000_000L).coerceAtLeast(0L)
            )
            try {
                val execution = if (skill is ApprovalAwareDeadshotSkill) {
                    skill.executeWithOwnerApproval(executionTask, ownerApproved)
                } else {
                    skill.execute(executionTask)
                }
                execution.exceptionOrNull()?.let { error ->
                    if (error is CancellationException) throw error
                }
                execution.fold(
                    onSuccess = { output ->
                        if ((skill as? DeferredExecutionAwareSkill)?.isDeferredExecution(executionTask, output) == true) {
                            BrainTaskResult(
                                taskId = task.id,
                                status = TaskStatus.QUEUED,
                                message = output,
                                verification = ActionVerification.UNVERIFIED
                            )
                        } else {
                        val receipt = ActionProofVerifier.verifyWithReceipt(executionTask, skill, output)
                        if (receipt.verification == ActionVerification.UNVERIFIED &&
                            ActionProofVerifier.requiresProof(executionTask.actionKind)
                        ) {
                            BrainTaskResult(
                                task.id,
                                TaskStatus.BLOCKED,
                                output + "\n\nACTION EXECUTED BUT NOT VERIFIED: the adapter returned without a valid host proof. " +
                                    "The action may already have taken effect. Do not replay it automatically; inspect the target state first.",
                                verification = receipt.verification,
                                proofReference = receipt.proofReference,
                                verifiedBy = receipt.verifiedBy
                            )
                        } else {
                            BrainTaskResult(
                                task.id,
                                TaskStatus.SUCCEEDED,
                                output,
                                verification = receipt.verification,
                                proofReference = receipt.proofReference,
                                verifiedBy = receipt.verifiedBy
                            )
                        }
                        }
                    },
                    onFailure = { error ->
                        val status = (error as? SkillExecutionStatusException)?.taskStatus ?: TaskStatus.FAILED
                        BrainTaskResult(
                            taskId = task.id,
                            status = status,
                            message = error.message ?: "Skill execution failed.",
                            safeRetryLimit = safeRetryLimit(skill, error, status, executionTask.actionKind)
                        )
                    }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val status = (error as? SkillExecutionStatusException)?.taskStatus ?: TaskStatus.FAILED
                BrainTaskResult(
                    taskId = task.id,
                    status = status,
                    message = error.message ?: "Unexpected skill error.",
                    safeRetryLimit = safeRetryLimit(skill, error, status, executionTask.actionKind)
                )
            }
        }
    }

    private fun safeRetryLimit(
        skill: com.deadshot.ai.core.skills.DeadshotSkill,
        error: Throwable,
        status: TaskStatus,
        actionKind: com.deadshot.ai.core.domain.ActionKind
    ): Int {
        // A timeout/error cannot prove a non-repeatable action did not already happen.
        // Never automatically replay proof-required UI, remote or destructive actions.
        if (ActionProofVerifier.requiresProof(actionKind)) return 1
        if (status != TaskStatus.FAILED || error is SkillExecutionStatusException ||
            error is CancellationException
        ) return 1
        val retrySkill = skill as? SafeRetryDeadshotSkill ?: return 1
        val declaredLimit = runCatching { retrySkill.maxAutomaticAttempts }.getOrDefault(1)
        if (declaredLimit !in 2..3) return 1
        return if (runCatching { retrySkill.isRetryableFailure(error) }.getOrDefault(false)) {
            declaredLimit
        } else {
            1
        }
    }

    private companion object {
        const val MAX_INSTRUCTION_CHARS = 16_000
    }
}
