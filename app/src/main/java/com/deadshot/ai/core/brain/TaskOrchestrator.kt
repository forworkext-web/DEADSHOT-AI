package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionRiskPolicy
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

        // Never let a planner-supplied low-risk label downgrade the skill's own
        // declared risk. Use the more restrictive classification from both sources.
        val effectiveTask = task.copy(
            actionKind = moreRestrictiveActionKind(task.actionKind, skill.actionKind)
        )

        effectiveTask.boardMode?.let { board ->
            if (!SkillBoardPermissionPolicy.isAllowed(board, effectiveTask.skillId)) {
                return BrainTaskResult(task.id, TaskStatus.BLOCKED, "Skill ${task.skillId} is not permitted on the ${board} Board.")
            }
        }

        val skillApprovalRequired = try {
            (skill as? ApprovalAwareDeadshotSkill)?.requiresOwnerApproval(effectiveTask) ?: false
        } catch (error: Exception) {
            return BrainTaskResult(
                task.id, TaskStatus.BLOCKED,
                "The skill's host approval policy could not be evaluated safely: ${error.message ?: "invalid task"}"
            )
        }
        val approvalRequired = task.requiresApproval ||
            ActionRiskPolicy.decision(effectiveTask.actionKind).required ||
            skillApprovalRequired
        if (approvalRequired && !ownerApproved) {
            return BrainTaskResult(task.id, TaskStatus.NEEDS_APPROVAL, "Owner approval is required before execution.")
        }

        val dispatchRequestedAt = System.nanoTime()
        return actionController.execute(effectiveTask.id, effectiveTask.actionKind) {
            ExecutionTelemetry.record(
                ExecutionClockStage.DISPATCH,
                ((System.nanoTime() - dispatchRequestedAt) / 1_000_000L).coerceAtLeast(0L)
            )
            try {
                val execution = if (skill is ApprovalAwareDeadshotSkill) {
                    skill.executeWithOwnerApproval(effectiveTask, ownerApproved)
                } else {
                    skill.execute(effectiveTask)
                }
                execution.exceptionOrNull()?.let { error ->
                    if (error is CancellationException) throw error
                }
                execution.fold(
                    onSuccess = { output ->
                        val verification = ActionProofVerifier.verify(effectiveTask, skill, output)
                        if (verification == ActionVerification.UNVERIFIED) {
                            BrainTaskResult(
                                task.id,
                                TaskStatus.FAILED,
                                "The skill returned output, but the host could not verify the requested action. Treat the result as unconfirmed; do not report success.\\n$output",
                                verification = verification
                            )
                        } else {
                            BrainTaskResult(
                                task.id,
                                TaskStatus.SUCCEEDED,
                                output,
                                verification = verification
                            )
                        }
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
    }

    private fun moreRestrictiveActionKind(taskKind: com.deadshot.ai.core.domain.ActionKind, skillKind: com.deadshot.ai.core.domain.ActionKind): com.deadshot.ai.core.domain.ActionKind {
        fun rank(kind: com.deadshot.ai.core.domain.ActionKind): Int =
            when (ActionRiskPolicy.classify(kind)) {
                com.deadshot.ai.core.domain.ActionRisk.ROUTINE_REVERSIBLE -> 0
                com.deadshot.ai.core.domain.ActionRisk.SENSITIVE_EXTERNAL -> 1
                com.deadshot.ai.core.domain.ActionRisk.DESTRUCTIVE_OR_IRREVERSIBLE -> 2
                com.deadshot.ai.core.domain.ActionRisk.UNKNOWN -> 3
            }
        return if (rank(taskKind) >= rank(skillKind)) taskKind else skillKind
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
