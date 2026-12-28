package com.deadshot.ai.core.skills

import android.content.Context
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.BackgroundWorkflowScheduler
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import java.time.DayOfWeek
import java.util.Locale
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface EventScheduleGateway {
    fun scheduleOnce(projectId: String, runAtEpochMillis: Long, requiresNetwork: Boolean, unmetered: Boolean): String
    fun scheduleDaily(projectId: String, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String
    fun scheduleWeekly(projectId: String, day: DayOfWeek, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String
    fun cancel(projectId: String)
    /** Exact host read-back of the WorkManager request returned by enqueue. */
    fun hasScheduledRequest(projectId: String, requestId: String): Boolean
    /** Completes only when no ENQUEUED, RUNNING or BLOCKED project work remains. */
    fun cancelAndVerify(projectId: String): Boolean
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
    override fun hasScheduledRequest(projectId: String, requestId: String): Boolean =
        BackgroundWorkflowScheduler.hasScheduledWorkRequest(appContext, projectId, requestId)
    override fun cancelAndVerify(projectId: String): Boolean =
        BackgroundWorkflowScheduler.cancelAndVerify(appContext, projectId)
}

class UniversalEventSchedulerSkill(
    private val projectLookup: (String) -> CreatorProjectRecord?,
    private val scheduler: EventScheduleGateway
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ReadinessAwareDeadshotSkill,
    ActionKindAwareDeadshotSkill, ProofAwareDeadshotSkill {
    override val id = "universal_event_scheduler"
    override val displayName = "Universal Event Scheduler"
    override val actionKind = ActionKind.UNKNOWN
    override val executionReadiness = "AVAILABLE · WORKMANAGER_BACKED · NOT_EXACT_ALARM"
    override val description = "Schedule or cancel an existing encrypted DEADSHOT workflow. Use ACTION: SCHEDULE_ONCE with PROJECT_ID and future RUN_AT_EPOCH_MILLIS; ACTION: SCHEDULE_DAILY with PROJECT_ID, HOUR, MINUTE; ACTION: SCHEDULE_WEEKLY with PROJECT_ID, DAY_OF_WEEK (MONDAY..SUNDAY), HOUR, MINUTE; or ACTION: CANCEL with PROJECT_ID. Optional REQUIRES_NETWORK and REQUIRES_UNMETERED_NETWORK are true/false (unmetered requires network). Every schedule change requires explicit owner approval. The project must be active and contain a saved resumable workflow checkpoint. Android WorkManager timing is best-effort, not an exact alarm."

    override fun actionKindFor(task: BrainTask): ActionKind {
        require(task.skillId == id) { "Task skill ID does not match the event scheduler." }
        return when (requiredField(task.instruction, "ACTION").uppercase(Locale.ROOT)) {
            "SCHEDULE_ONCE", "SCHEDULE_DAILY", "SCHEDULE_WEEKLY", "CANCEL" -> ActionKind.UNKNOWN
            else -> throw IllegalArgumentException("Unsupported event scheduler action.")
        }
    }

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        val action = runCatching { requiredField(task.instruction, "ACTION").uppercase(Locale.ROOT) }.getOrNull()
            ?: return null
        val projectId = runCatching { requiredField(task.instruction, "PROJECT_ID") }.getOrNull()
            ?: return null
        val verified = when (action) {
            "SCHEDULE_ONCE", "SCHEDULE_DAILY", "SCHEDULE_WEEKLY" -> {
                if (!output.startsWith("[BACKGROUND SCHEDULE VERIFIED]")) return null
                val requestId = Regex("(?im)^WORKMANAGER REQUEST:[ \\t]*([0-9a-f-]{36})[ \\t]*$")
                    .find(output)?.groupValues?.get(1) ?: return null
                if (!output.contains("PERSISTED READ-BACK: true")) return null
                "request:$requestId"
            }
            "CANCEL" -> {
                if (!output.startsWith("[BACKGROUND SCHEDULE CANCELLATION VERIFIED]") ||
                    !output.contains("NO ACTIVE PROJECT WORK: true")
                ) return null
                "cancelled"
            }
            else -> return null
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$projectId\\u0000$action\\u0000$verified".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SkillExecutionProof(task.id, "event-schedule:$digest", javaClass.name)
    }

    override fun requiresOwnerApproval(task: BrainTask): Boolean {
        require(task.skillId == id) { "Task skill ID does not match the event scheduler." }
        return true
    }

    override suspend fun execute(task: BrainTask): Result<String> = executeWithOwnerApproval(task, false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (!ownerApproved) {
            return Result.failure(SkillExecutionStatusException(
                TaskStatus.NEEDS_APPROVAL,
                "Owner approval is required before creating or cancelling a background schedule."
            ))
        }
        return withContext(Dispatchers.IO) {
            try {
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
                        val requestId = scheduler.scheduleOnce(projectId, runAt, network, unmetered)
                        check(scheduler.hasScheduledRequest(projectId, requestId)) {
                            "WorkManager did not confirm the exact one-time schedule request."
                        }
                        "[BACKGROUND SCHEDULE VERIFIED]\\nProject: $projectId\\nCadence: ONCE\\n" +
                            "WORKMANAGER REQUEST: $requestId\\nPERSISTED READ-BACK: true"
                    }
                    "SCHEDULE_DAILY" -> {
                        requireSchedulableProject(projectId)
                        val hour = integerField(task.instruction, "HOUR", 0..23)
                        val minute = integerField(task.instruction, "MINUTE", 0..59)
                        val requestId = scheduler.scheduleDaily(projectId, hour, minute, network, unmetered)
                        check(scheduler.hasScheduledRequest(projectId, requestId)) {
                            "WorkManager did not confirm the exact daily schedule request."
                        }
                        "[BACKGROUND SCHEDULE VERIFIED]\\nProject: $projectId\\nCadence: DAILY\\n" +
                            "WORKMANAGER REQUEST: $requestId\\nPERSISTED READ-BACK: true"
                    }
                    "SCHEDULE_WEEKLY" -> {
                        requireSchedulableProject(projectId)
                        val day = runCatching {
                            DayOfWeek.valueOf(requiredField(task.instruction, "DAY_OF_WEEK").uppercase(Locale.ROOT))
                        }.getOrElse { throw IllegalArgumentException("DAY_OF_WEEK must be MONDAY through SUNDAY.") }
                        val hour = integerField(task.instruction, "HOUR", 0..23)
                        val minute = integerField(task.instruction, "MINUTE", 0..59)
                        val requestId = scheduler.scheduleWeekly(projectId, day, hour, minute, network, unmetered)
                        check(scheduler.hasScheduledRequest(projectId, requestId)) {
                            "WorkManager did not confirm the exact weekly schedule request."
                        }
                        "[BACKGROUND SCHEDULE VERIFIED]\\nProject: $projectId\\nCadence: WEEKLY\\n" +
                            "WORKMANAGER REQUEST: $requestId\\nPERSISTED READ-BACK: true"
                    }
                    "CANCEL" -> {
                        scheduler.cancel(projectId)
                        check(scheduler.cancelAndVerify(projectId)) {
                            "WorkManager still reports active project work after cancellation."
                        }
                        "[BACKGROUND SCHEDULE CANCELLATION VERIFIED]\\nProject: $projectId\\n" +
                            "NO ACTIVE PROJECT WORK: true"
                    }
                    else -> throw IllegalArgumentException("Unsupported scheduler action: $action.")
                }
                Result.success(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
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
