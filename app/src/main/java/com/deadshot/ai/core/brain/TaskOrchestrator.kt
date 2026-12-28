package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.SafeRetryDeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.SkillBoardPermissionPolicy
import kotlinx.coroutines.CancellationException
import com.deadshot.ai.core.workflow.ExecutionClock
import com.deadshot.ai.core.workflow.ExecutionMetricsStore

/** Typed non-success result returned by a skill which has a host-defined execution status. */
class SkillExecutionStatusException(
    val taskStatus: TaskStatus,
    message: String
) : IllegalStateException(message)

/**
 * Fail-closed executor for explicitly proposed tasks.
 * It does not invent permissions or execute unregistered skills.
 */
class TaskOrchestrator(
    private val skills: SkillRegistry,
    private val actionExecutionController: ActionExecutionController = ActionExecutionController()
) {
    suspend fun execute(task: BrainTask, ownerApproved: Boolean = false): BrainTaskResult =
        actionExecutionController.execute(task, ownerApproved) {
            executeValidated(task, ownerApproved)
        }

    fun cancelActiveExecution(): Boolean = actionExecutionController.cancelActiveExecution()
    fun pauseActiveExecution(): Boolean = actionExecutionController.pauseActiveExecution()
    fun resumeActiveExecution(): Boolean = actionExecutionController.resumeActiveExecution()
    val executionSnapshot get() = actionExecutionController.snapshot

    private suspend fun executeValidated(task: BrainTask, ownerApproved: Boolean): BrainTaskResult {
        if (task.id.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task ID is empty.")
        if (task.instruction.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction is empty.")
        if (task.instruction.length > MAX_INSTRUCTION_CHARS) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction exceeds the supported size limit.")
        }

        val skill = skills.find(task.skillId)
            ?: return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Requested skill is not registered.")

        task.boardMode?.let { board ->
            if (!SkillBoardPermissionPolicy.isAllowed(board, task.skillId)) {
                return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Skill ${task.skillId} is not permitted on the ${board} Board.")
            }
        }

        val skillApprovalRequired = try {
            (skill as? ApprovalAwareDeadshotSkill)?.requiresOwnerApproval(task) ?: false
        } catch (error: Exception) {
            return BrainTaskResult(
                task.id, TaskStatus.BLOCKED,
                "The skill's host approval policy could not be evaluated safely: ${error.message ?: "invalid task"}"
            )
        }
        val approvalRequired = task.requiresApproval ||
            ActionRiskPolicy.decision(task.actionKind).required ||
            skillApprovalRequired
        if (approvalRequired && !ownerApproved) {
            return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "Owner approval is required before execution.")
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
                onSuccess = { output ->
                    val feedbackStartedAt = System.nanoTime()
                    val proof = ActionProofChecker.verify(task, skill, output)
                        ?: run {
                            ExecutionMetricsStore.record(
                                ExecutionClock.FEEDBACK,
                                (System.nanoTime() - feedbackStartedAt) / 1_000_000L,
                                false
                            )
                            return@fold BrainTaskResult(
                                task.id, TaskStatus.FAILED,
                                "The skill returned an empty, oversized or unverifiable execution receipt."
                            )
                        }
                    ExecutionMetricsStore.record(
                        ExecutionClock.FEEDBACK,
                        (System.nanoTime() - feedbackStartedAt) / 1_000_000L,
                        true
                    )
                    BrainTaskResult(task.id, TaskStatus.SUCCEEDED, output, executionProof = proof)
                },
                onFailure = { error ->
                    val status = (error as? SkillExecutionStatusException)?.taskStatus ?: TaskStatus.FAILED
                    BrainTaskResult(
                        taskId = task.id,
                        status = status,
                        message = error.message ?: "Skill execution failed.",
                        safeRetryLimit = safeRetryLimit(skill, error, status)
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
                safeRetryLimit = safeRetryLimit(skill, error, status)
            )
        }
    }

    private fun safeRetryLimit(
        skill: com.deadshot.ai.core.skills.DeadshotSkill,
        error: Throwable,
        status: TaskStatus
    ): Int {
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
