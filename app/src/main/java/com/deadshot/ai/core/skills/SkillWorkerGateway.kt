package com.deadshot.ai.core.skills

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.agent.BoardMode
import com.deadshot.ai.core.agent.isNormalBoardSkillAllowed
import com.deadshot.ai.core.agent.isDarkBoardSkillAllowed
import com.deadshot.ai.core.skills.SkillBoardPermissionPolicy
import com.deadshot.ai.core.brain.DataSensitivity
import java.util.concurrent.TimeUnit

/** Enqueues real registered-skill execution using the app's shared runtime registry. */
class SkillWorkerGateway(context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    fun enqueue(
        taskId: String,
        skillId: String,
        instruction: String,
        actionKind: ActionKind = ActionKind.CREATE_LOCAL_DRAFT,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        requiresApproval: Boolean = false,
        ownerApproved: Boolean = false,
        boardMode: BoardMode = BoardMode.NORMAL
    ): java.util.UUID {
        require(taskId.matches(Regex("[A-Za-z0-9._-]{4,80}"))) { "Task ID must be 4–80 safe characters." }
        require(skillId.matches(Regex("[a-zA-Z0-9._-]{2,100}"))) { "Skill ID is invalid." }
        require(instruction.isNotBlank() && instruction.toByteArray(Charsets.UTF_8).size <= MAX_INSTRUCTION_BYTES) { "Instruction must be non-empty and at most 7,000 UTF-8 bytes; WorkManager Data has a 10 KB serialized limit." }
        require(actionKind != ActionKind.UNKNOWN || requiresApproval) {
            "Unknown actions must explicitly require owner approval."
        }
        // A caller cannot accidentally turn approval into a prompt-injection-controlled flag.
        require(!ownerApproved || requiresApproval) { "Approval can only be attached to a task that explicitly requires it." }
        require(SkillBoardPermissionPolicy.isAllowed(boardMode.name, skillId)) {
            "Skill '$skillId' is not permitted on the $boardMode board."
        }

        val data = Data.Builder()
            .putString(SkillExecutionWorker.KEY_TASK_ID, taskId)
            .putString(SkillExecutionWorker.KEY_SKILL_ID, skillId)
            .putString(SkillExecutionWorker.KEY_INSTRUCTION, instruction)
            .putString(SkillExecutionWorker.KEY_ACTION_KIND, actionKind.name)
            .putString(SkillExecutionWorker.KEY_SENSITIVITY, sensitivity.name)
            .putBoolean(SkillExecutionWorker.KEY_REQUIRES_APPROVAL, requiresApproval)
            .putBoolean(SkillExecutionWorker.KEY_OWNER_APPROVED, ownerApproved)
            .putString(SkillExecutionWorker.KEY_BOARD_MODE, boardMode.name)
            .build()
        val request = OneTimeWorkRequestBuilder<SkillExecutionWorker>()
            .setInputData(data)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("deadshot-skill-execution")
            .addTag("deadshot-skill-$skillId")
            .build()
        workManager.enqueueUniqueWork("deadshot-skill-$taskId", ExistingWorkPolicy.KEEP, request)
        return request.id
    }

    fun cancel(taskId: String) {
        require(taskId.matches(Regex("[A-Za-z0-9._-]{4,80}")))
        workManager.cancelUniqueWork("deadshot-skill-$taskId")
    }

    private companion object {
        const val MAX_INSTRUCTION_BYTES = 7_000
    }
}
