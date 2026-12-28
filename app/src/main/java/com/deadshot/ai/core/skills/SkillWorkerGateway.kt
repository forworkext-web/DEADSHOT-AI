package com.deadshot.ai.core.skills

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Enqueues real registered-skill execution using the app's shared runtime registry. */
class SkillWorkerGateway(context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    fun enqueue(
        taskId: String,
        skillId: String,
        instruction: String,
        actionKind: String = "CREATE_LOCAL_DRAFT",
        sensitivity: String = "PERSONAL",
        requiresApproval: Boolean = false,
        ownerApproved: Boolean = false
    ): java.util.UUID {
        require(taskId.matches(Regex("[A-Za-z0-9._-]{4,80}"))) { "Task ID must be 4–80 safe characters." }
        require(skillId.matches(Regex("[a-zA-Z0-9._-]{2,100}"))) { "Skill ID is invalid." }
        require(instruction.isNotBlank() && instruction.length <= 16_000) { "Instruction must be 1–16,000 characters." }
        require(actionKind in ACTION_KINDS) { "Unsupported action kind." }
        require(sensitivity in SENSITIVITIES) { "Unsupported data sensitivity." }
        // A caller cannot accidentally turn approval into a prompt-injection-controlled flag.
        require(!ownerApproved || requiresApproval) { "Approval can only be attached to a task that explicitly requires it." }

        val data = Data.Builder()
            .putString(SkillExecutionWorker.KEY_TASK_ID, taskId)
            .putString(SkillExecutionWorker.KEY_SKILL_ID, skillId)
            .putString(SkillExecutionWorker.KEY_INSTRUCTION, instruction)
            .putString(SkillExecutionWorker.KEY_ACTION_KIND, actionKind)
            .putString(SkillExecutionWorker.KEY_SENSITIVITY, sensitivity)
            .putBoolean(SkillExecutionWorker.KEY_REQUIRES_APPROVAL, requiresApproval)
            .putBoolean(SkillExecutionWorker.KEY_OWNER_APPROVED, ownerApproved)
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

    companion object {
        private val ACTION_KINDS = setOf(
            "OPEN_APP", "NAVIGATE_UI", "SCROLL_OR_SEARCH", "CREATE_LOCAL_DRAFT",
            "EDIT_LOCAL_DRAFT", "READ_LOCAL_FILE", "SEND_MESSAGE", "PUBLISH_CONTENT",
            "PURCHASE_OR_TRANSFER", "CHANGE_ACCOUNT_SECURITY", "SHARE_PRIVATE_DATA",
            "DELETE_OR_OVERWRITE_DATA", "INSTALL_CODE_OR_APP", "GRANT_PERMISSION", "UNKNOWN"
        )
        private val SENSITIVITIES = setOf("PUBLIC", "PERSONAL", "CONFIDENTIAL")
    }
}
