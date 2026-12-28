package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.ReadinessAwareDeadshotSkill
import com.deadshot.ai.core.skills.SafeRetryDeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.SkillBoardPermissionPolicy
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
class TaskOrchestrator(
    private val skills: SkillRegistry,
    val metrics: ExecutionMetricsRecorder = ExecutionMetricsRecorder()
) {
    @Volatile var defaultMode: ActionExecutionMode = ActionExecutionMode.ASSISTED
    private val actionController = ActionExecutionController(metrics)
    val executionSnapshot get() = actionController.snapshot

    fun cancelActiveExecution(): Boolean = actionController.cancelActive()

    suspend fun execute(
        task: BrainTask,
        ownerApproved: Boolean = false,
        mode: ActionExecutionMode = defaultMode
    ): BrainTaskResult {
        if (mode == ActionExecutionMode.DRY_RUN || mode == ActionExecutionMode.GUIDE) {
            return inspectWithoutDispatch(task, mode)
        }
        return actionController.execute(task, mode, ownerApproved) {
            executeValidated(task, ownerApproved)
        }
    }

    private fun inspectWithoutDispatch(task: BrainTask, mode: ActionExecutionMode): BrainTaskResult {
        if (task.id.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task ID is empty.")
        if (task.instruction.isBlank() || task.instruction.length > MAX_INSTRUCTION_CHARS) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction is empty or exceeds the supported size limit.")
        }
        val skill = skills.find(task.skillId)
            ?: return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Requested skill is not registered.")
        readinessBlockReason(skill)?.let {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, it)
        }
        task.boardMode?.let { board ->
            if (!SkillBoardPermissionPolicy.isAllowed(board, task.skillId)) {
                return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Skill ${task.skillId} is not permitted on the ${board} Board.")
            }
        }
        val skillApproval = try {
            (skill as? ApprovalAwareDeadshotSkill)?.requiresOwnerApproval(task) ?: false
        } catch (error: Exception) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Skill preflight failed closed: ${error.message ?: "invalid request"}.")
        }
        val risk = ActionRiskPolicy.decision(task.actionKind)
        val approvalNeeded = task.requiresApproval || risk.required || skillApproval
        val detail = buildString {
            append("Skill: ${skill.displayName}. Action: ${task.actionKind}. ")
            append("Risk policy: ${risk.reason}. ")
            append(if (approvalNeeded) "Owner approval would be required. " else "No additional approval is indicated by the current host policy. ")
            append("No skill code, device action or external write was executed.")
        }
        return if (mode == ActionExecutionMode.DRY_RUN) {
            BrainTaskResult(task.id, TaskStatus.BLOCKED, "DRY_RUN passed preflight. $detail")
        } else {
            BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "GUIDE mode. $detail")
        }
    }

    private fun readinessBlockReason(skill: com.deadshot.ai.core.skills.DeadshotSkill): String? {
        val readiness = try {
            (skill as? ReadinessAwareDeadshotSkill)?.executionReadiness
        } catch (error: Exception) {
            return "Skill readiness could not be evaluated safely: ${error.message ?: "unknown error"}."
        } ?: return null
        val blocked = setOf(
            "SPECIFIED_ONLY", "DISABLED", "ENGINE_INTEGRATION_IN_PROGRESS",
            "NEEDS_PROVIDER", "NEEDS_SETUP", "BLOCKED", "NOT_READY"
        )
        return readiness.takeIf { it.uppercase() in blocked }?.let {
            "Skill execution is blocked because its live adapter readiness is $it."
        }
    }

    private suspend fun executeValidated(task: BrainTask, ownerApproved: Boolean): BrainTaskResult {
        if (task.id.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task ID is empty.")
        if (task.instruction.isBlank()) return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction is empty.")
        if (task.instruction.length > MAX_INSTRUCTION_CHARS) {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Task instruction exceeds the supported size limit.")
        }

        val skill = skills.find(task.skillId)
            ?: return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Requested skill is not registered.")
        readinessBlockReason(skill)?.let {
            return BrainTaskResult(task.id, TaskStatus.BLOCKED, it)
        }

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
                    val proof = ExecutionProofChecker.issue(task.id, task.skillId, output)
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
