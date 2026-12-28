package com.deadshot.ai.core.skills

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.DeadshotRuntime
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.agent.BoardMode
import com.deadshot.ai.core.skills.SkillBoardPermissionPolicy
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * Durable gateway from WorkManager to the exact same registered SkillRegistry used by chat.
 * Only scalar task data is persisted; no API keys, OAuth tokens, or raw media are placed in WorkManager input.
 */
class SkillExecutionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID)?.takeIf(String::isNotBlank)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Task ID is missing."))
        val skillId = inputData.getString(KEY_SKILL_ID)?.takeIf(String::isNotBlank)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Skill ID is missing."))
        val instruction = inputData.getString(KEY_INSTRUCTION).orEmpty()
        if (instruction.isBlank() || instruction.toByteArray(Charsets.UTF_8).size > MAX_INSTRUCTION_BYTES) {
            return Result.failure(workDataOf(KEY_ERROR to "Instruction is empty or exceeds the 7,000-byte UTF-8 limit."))
        }
        val actionKind = runCatching {
            ActionKind.valueOf(inputData.getString(KEY_ACTION_KIND) ?: ActionKind.UNKNOWN.name)
        }.getOrElse { return Result.failure(workDataOf(KEY_ERROR to "Unknown action kind.")) }
        val sensitivity = runCatching {
            DataSensitivity.valueOf(inputData.getString(KEY_SENSITIVITY) ?: DataSensitivity.PERSONAL.name)
        }.getOrElse { return Result.failure(workDataOf(KEY_ERROR to "Unknown data sensitivity.")) }
        val boardMode = runCatching {
            BoardMode.valueOf(inputData.getString(KEY_BOARD_MODE) ?: BoardMode.NORMAL.name)
        }.getOrElse { return Result.failure(workDataOf(KEY_ERROR to "Unknown board mode.")) }
        val permitted = SkillBoardPermissionPolicy.isAllowed(boardMode.name, skillId)
        if (!permitted) {
            return Result.failure(workDataOf(KEY_ERROR to "Skill '$skillId' is not permitted on the $boardMode board."))
        }
        val ownerApproved = inputData.getBoolean(KEY_OWNER_APPROVED, false)
        val requiresApproval = inputData.getBoolean(KEY_REQUIRES_APPROVAL, false)

        return try {
            val runtime = DeadshotRuntime(applicationContext)
            val result = runtime.taskOrchestrator.execute(
                BrainTask(
                    id = taskId,
                    instruction = instruction,
                    skillId = skillId,
                    actionKind = actionKind,
                    requiresApproval = requiresApproval,
                    sensitivity = sensitivity,
                    boardMode = boardMode.name
                ),
                ownerApproved = ownerApproved
            )
            if (result.status.name == "FAILED" && result.retryable && runAttemptCount < MAX_IO_RETRIES) {
                return Result.retry()
            }
            val output = workDataOf(
                KEY_TASK_ID to result.taskId,
                KEY_STATUS to result.status.name,
                KEY_REPORT to result.message.take(MAX_OUTPUT_CHARS)
            )
            // The WorkManager request completed successfully even when the skill's
            // domain result is BLOCKED, NEEDS_APPROVAL or FAILED; consumers inspect KEY_STATUS.
            Result.success(output)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (transient: IOException) {
            if (runAttemptCount < MAX_IO_RETRIES) {
                Result.retry()
            } else {
                Result.failure(workDataOf(KEY_TASK_ID to taskId, KEY_STATUS to "FAILED",
                    KEY_ERROR to (transient.message ?: transient.javaClass.simpleName).take(1_500)))
            }
        } catch (error: Exception) {
            Result.failure(workDataOf(KEY_TASK_ID to taskId, KEY_STATUS to "FAILED", KEY_ERROR to (error.message ?: error.javaClass.simpleName).take(1_500)))
        }
    }

    companion object {
        const val KEY_TASK_ID = "skill_task_id"
        const val KEY_SKILL_ID = "skill_id"
        const val KEY_INSTRUCTION = "skill_instruction"
        const val KEY_ACTION_KIND = "skill_action_kind"
        const val KEY_SENSITIVITY = "skill_sensitivity"
        const val KEY_REQUIRES_APPROVAL = "skill_requires_approval"
        const val KEY_OWNER_APPROVED = "skill_owner_approved"
        const val KEY_BOARD_MODE = "skill_board_mode"
        const val KEY_STATUS = "skill_status"
        const val KEY_REPORT = "skill_report"
        const val KEY_ERROR = "skill_error"
        private const val MAX_INSTRUCTION_BYTES = 7_000
        private const val MAX_IO_RETRIES = 3
        private const val MAX_OUTPUT_CHARS = 8_000
    }
}
