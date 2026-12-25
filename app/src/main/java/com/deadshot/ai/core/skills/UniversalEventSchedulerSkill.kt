package com.deadshot.ai.core.skills

import android.content.Context
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.BackgroundWorkflowScheduler
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import java.time.DayOfWeek
import java.util.Locale

interface EventScheduleGateway {
    fun scheduleOnce(projectId: String, runAtEpochMillis: Long, requiresNetwork: Boolean, unmetered: Boolean): String
    fun scheduleDaily(projectId: String, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String
    fun scheduleWeekly(projectId: String, day: DayOfWeek, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String
    fun cancel(projectId: String)
}

internal class WorkManagerEventScheduleGateway(context: Context) : EventScheduleGateway {
    private val appContext = context.applicationContext
    override fun scheduleOnce(projectId: String, runAtEpochMillis: Long, requiresNetwork: Boolean, unmetered: Boolean): String =
        BackgroundWorkflowScheduler.enqueueAt(appContext, projectId, runAtEpochMillis, requiresNetwork, unmetered).toString()
    override fun scheduleDaily(projectId: String, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String =
        BackgroundWorkflowScheduler.enqueueDaily(appContext, projectId, hour, minute, requiresNetwork, unmetered).toString()
    override fun scheduleWeekly(projectId: String, day: DayOfWeek, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String =
        BackgroundWorkflowScheduler.enqueueWeekly(appContext, projectId, day, hour, minute, requiresNetwork, unmetered).toString()
    override fun cancel(projectId: String) { BackgroundWorkflowScheduler.cancel(appContext, projectId) }
}

class UniversalEventSchedulerSkill(
    private val projectLookup: (String) -> CreatorProjectRecord?,
    private val scheduler: EventScheduleGateway
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ReadinessAwareDeadshotSkill {
    override val id = "universal_event_scheduler"
    override val displayName = "Universal Event Scheduler"
    override val actionKind = ActionKind.EDIT_LOCAL_DRAFT
    override val executionReadiness = "AVAILABLE · WORKMANAGER_BACKED · NOT_EXACT_ALARM"
    override val description = "Schedule or cancel an existing encrypted DEADSHOT workflow. Use ACTION: SCHEDULE_ONCE with PROJECT_ID and future RUN_AT_EPOCH_MILLIS; ACTION: SCHEDULE_DAILY with PROJECT_ID, HOUR, MINUTE; ACTION: SCHEDULE_WEEKLY with PROJECT_ID, DAY_OF_WEEK (MONDAY..SUNDAY), HOUR, MINUTE; or ACTION: CANCEL with PROJECT_ID. Optional REQUIRES_NETWORK and REQUIRES_UNMETERED_NETWORK are true/false (unmetered requires network). Every schedule change requires explicit owner approval. The project must be active and contain a saved resumable workflow checkpoint. Android WorkManager timing is best-effort, not an exact alarm."

    override fun requiresOwnerApproval(task: BrainTask): Boolean {
        require(task.skillId == id) { "Task skill ID does not match the event scheduler." }
        return true
    }

    override suspend fun execute(task: BrainTask): Result<String> = executeWithOwnerApproval(task, false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (!ownerApproved) return Result.failure(SkillExecutionStatusException(TaskStatus.NEEDS_APPROVAL, "Owner approval is required before creating or cancelling a background schedule."))
        return try {
            require(task.skillId == id) { "Task skill ID does not match the event scheduler." }
            val action = requiredField(task.instruction, "ACTION").uppercase(Locale.ROOT)
            val projectId = requiredField(task.instruction, "PROJECT_ID")
            require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Project ID is invalid." }
            val network = booleanField(task.instruction, "REQUIRES_NETWORK", false)
            val unmetered = booleanField(task.instruction, "REQUIRES_UNMETERED_NETWORK", false)
            require(!unmetered || network) { "Unmetered network scheduling also requires REQUIRES_NETWORK: true." }
            val result = when (action) {
                "SCHEDULE_ONCE" -> {
                    requireSchedulableProject(projectId)
                    val runAt = requiredField(task.instruction, "RUN_AT_EPOCH_MILLIS").toLongOrNull()
                        ?: throw IllegalArgumentException("RUN_AT_EPOCH_MILLIS must be a Unix timestamp in milliseconds.")
                    "One-time workflow scheduled; request=" + scheduler.scheduleOnce(projectId, runAt, network, unmetered)
                }
                "SCHEDULE_DAILY" -> {
                    requireSchedulableProject(projectId)
                    val hour = integerField(task.instruction, "HOUR", 0..23)
                    val minute = integerField(task.instruction, "MINUTE", 0..59)
                    "Daily workflow schedule accepted; request=" + scheduler.scheduleDaily(projectId, hour, minute, network, unmetered)
                }
                "SCHEDULE_WEEKLY" -> {
                    requireSchedulableProject(projectId)
                    val day = runCatching { DayOfWeek.valueOf(requiredField(task.instruction, "DAY_OF_WEEK").uppercase(Locale.ROOT)) }
                        .getOrElse { throw IllegalArgumentException("DAY_OF_WEEK must be MONDAY through SUNDAY.") }
                    val hour = integerField(task.instruction, "HOUR", 0..23)
                    val minute = integerField(task.instruction, "MINUTE", 0..59)
                    "Weekly workflow schedule accepted; request=" + scheduler.scheduleWeekly(projectId, day, hour, minute, network, unmetered)
                }
                "CANCEL" -> {
                    scheduler.cancel(projectId)
                    "Cancellation requested for project $projectId. WorkManager completes cancellation asynchronously."
                }
                else -> throw IllegalArgumentException("Unsupported scheduler action: $action.")
            }
            Result.success(result)
        } catch (error: Exception) { Result.failure(error) }
    }

    private fun requireSchedulableProject(projectId: String): CreatorProjectRecord {
        val project = projectLookup(projectId) ?: throw IllegalArgumentException("The requested creator project does not exist.")
        require(!project.archived && project.deletedAtEpochMs == null) { "Archived or deleted projects cannot receive new background schedules." }
        require(!project.workflowStateJson.isNullOrBlank()) { "The project has no saved resumable workflow checkpoint to schedule." }
        return project
    }

    private fun requiredField(instruction: String, key: String): String =
        field(instruction, key)?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("$key is required.")

    private fun field(instruction: String, key: String): String? =
        Regex("(?im)^\\s*" + Regex.escape(key) + "\\s*:\\s*(.*?)\\s*$").find(instruction)?.groupValues?.getOrNull(1)?.trim()

    private fun booleanField(instruction: String, key: String, default: Boolean): Boolean {
        val raw = field(instruction, key) ?: return default
        return when (raw.lowercase(Locale.ROOT)) {
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException("$key must be true or false.")
        }
    }

    private fun integerField(instruction: String, key: String, range: IntRange): Int {
        val value = requiredField(instruction, key).toIntOrNull() ?: throw IllegalArgumentException("$key must be an integer.")
        require(value in range) { "$key must be between " + range.first + " and " + range.last + "." }
        return value
    }
}
