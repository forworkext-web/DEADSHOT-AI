package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Persistent task scheduler for Creator workflows.
 *
 * WorkManager survives ordinary app process death and device restarts. Android
 * still controls the actual execution window; schedules are not exact alarms.
 * WorkManager inputs contain only an opaque project ID and a recurring flag.
 */
object BackgroundWorkflowScheduler {
    const val WORK_TAG = "deadshot-creator-workflow"
    private const val UNIQUE_PREFIX = "deadshot-creator-workflow"

    fun enqueue(
        context: Context,
        projectId: String,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean = false
    ): UUID = enqueueOneTime(
        context, projectId, delayMillis = 0L,
        requiresNetwork = requiresNetwork,
        requiresUnmeteredNetwork = requiresUnmeteredNetwork
    )

    /** Schedules one checkpointed workflow to run after the requested wall-clock time. */
    fun enqueueAt(
        context: Context,
        projectId: String,
        runAtEpochMillis: Long,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean = false
    ): UUID {
        val delay = runAtEpochMillis - System.currentTimeMillis()
        require(delay > 0L) { "Scheduled run time must be in the future." }
        require(delay <= TimeUnit.DAYS.toMillis(365)) { "A task cannot be scheduled more than one year ahead." }
        return enqueueOneTime(
            context, projectId, delay,
            requiresNetwork, requiresUnmeteredNetwork
        )
    }

    /** Re-runs the saved workflow once per local calendar day at the chosen time. */
    fun enqueueDaily(
        context: Context,
        projectId: String,
        hour: Int,
        minute: Int,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean = false
    ): UUID {
        validateProjectAndNetwork(projectId, requiresNetwork, requiresUnmeteredNetwork)
        val delay = BackgroundScheduleTiming.dailyDelayMillis(System.currentTimeMillis(), hour, minute)
        val request = PeriodicWorkRequestBuilder<CreatorWorkflowWorker>(24, TimeUnit.HOURS)
            .setInputData(CreatorWorkflowWorker.input(projectId, recurring = true))
            .setConstraints(constraints(requiresNetwork, requiresUnmeteredNetwork))
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(WORK_TAG)
            .addTag(projectTag(projectId))
            .addTag("deadshot-schedule-daily")
            .build()
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.enqueueUniquePeriodicWork(
            "$UNIQUE_PREFIX:$projectId:daily",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        ).result.get()
        check(hasScheduledWorkRequest(context, projectId, request.id.toString())) {
            "WorkManager did not persist the daily Creator schedule."
        }
        return request.id
    }

    /** Re-runs the saved workflow every seven days, aligned to the next chosen local weekday/time. */
    fun enqueueWeekly(
        context: Context,
        projectId: String,
        dayOfWeek: DayOfWeek,
        hour: Int,
        minute: Int,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean = false
    ): UUID {
        validateProjectAndNetwork(projectId, requiresNetwork, requiresUnmeteredNetwork)
        val delay = BackgroundScheduleTiming.weeklyDelayMillis(
            System.currentTimeMillis(), dayOfWeek, hour, minute
        )
        val request = PeriodicWorkRequestBuilder<CreatorWorkflowWorker>(7, TimeUnit.DAYS)
            .setInputData(CreatorWorkflowWorker.input(projectId, recurring = true))
            .setConstraints(constraints(requiresNetwork, requiresUnmeteredNetwork))
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(WORK_TAG)
            .addTag(projectTag(projectId))
            .addTag("deadshot-schedule-weekly")
            .addTag("deadshot-weekday-${dayOfWeek.value}")
            .build()
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.enqueueUniquePeriodicWork(
            "$UNIQUE_PREFIX:$projectId:weekly",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        ).result.get()
        check(hasScheduledWorkRequest(context, projectId, request.id.toString())) {
            "WorkManager did not persist the weekly Creator schedule."
        }
        return request.id
    }

    /** Cancels every one-time or recurring job associated with this saved project. */
    fun cancel(context: Context, projectId: String) {
        cancelAndVerify(context, projectId)
    }

    /** Waits for WorkManager's cancellation transaction and confirms no active work remains. */
    fun cancelAndVerify(context: Context, projectId: String): Boolean {
        requireProjectId(projectId)
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.cancelAllWorkByTag(projectTag(projectId)).result.get()
        return manager.getWorkInfosByTag(projectTag(projectId)).get().none { info ->
            info.state in ACTIVE_STATES
        }
    }

    /** Exact read-back for the WorkRequest returned by an enqueue operation. */
    fun hasScheduledWorkRequest(context: Context, projectId: String, workId: String): Boolean {
        requireProjectId(projectId)
        val parsedId = runCatching { UUID.fromString(workId) }.getOrNull() ?: return false
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTag(projectTag(projectId)).get()
            .any { info -> info.id == parsedId && info.state != WorkInfo.State.CANCELLED }
    }

    private val ACTIVE_STATES = setOf(
        WorkInfo.State.ENQUEUED,
        WorkInfo.State.RUNNING,
        WorkInfo.State.BLOCKED
    )

    private fun enqueueOneTime(
        context: Context,
        projectId: String,
        delayMillis: Long,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean
    ): UUID {
        validateProjectAndNetwork(projectId, requiresNetwork, requiresUnmeteredNetwork)
        val request = OneTimeWorkRequestBuilder<CreatorWorkflowWorker>()
            .setInputData(CreatorWorkflowWorker.input(projectId))
            .setConstraints(constraints(requiresNetwork, requiresUnmeteredNetwork))
            .setInitialDelay(delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(WORK_TAG)
            .addTag(projectTag(projectId))
            .build()
        val manager = WorkManager.getInstance(context.applicationContext)
        val uniqueName = "$UNIQUE_PREFIX:$projectId:once"
        val existing = manager.getWorkInfosForUniqueWork(uniqueName).get()
            .firstOrNull { it.state in ACTIVE_STATES }
        if (existing != null) return existing.id
        manager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request).result.get()
        val persisted = manager.getWorkInfosForUniqueWork(uniqueName).get()
            .firstOrNull { it.id == request.id }
            ?: throw IllegalStateException("WorkManager did not persist the one-time Creator schedule.")
        return persisted.id
    }

    private fun constraints(requiresNetwork: Boolean, requiresUnmeteredNetwork: Boolean): Constraints {
        val networkType = when {
            requiresUnmeteredNetwork -> NetworkType.UNMETERED
            requiresNetwork -> NetworkType.CONNECTED
            else -> NetworkType.NOT_REQUIRED
        }
        return Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .build()
    }

    private fun validateProjectAndNetwork(
        projectId: String,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean
    ) {
        requireProjectId(projectId)
        require(!requiresUnmeteredNetwork || requiresNetwork) {
            "Unmetered network requires network connectivity."
        }
    }

    private fun requireProjectId(projectId: String) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Project ID is invalid." }
    }

    private fun projectTag(projectId: String) = "$UNIQUE_PREFIX:project:$projectId"
}

/** Pure local-time calculations, separated so daily/weekly cadence is unit-testable. */
object BackgroundScheduleTiming {
    fun dailyDelayMillis(nowEpochMillis: Long, hour: Int, minute: Int): Long {
        require(hour in 0..23 && minute in 0..59) { "Schedule time is invalid." }
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(nowEpochMillis).atZone(zone)
        var next = now.toLocalDate().atTime(hour, minute).atZone(zone)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next).toMillis().coerceAtLeast(0L)
    }

    fun weeklyDelayMillis(
        nowEpochMillis: Long,
        dayOfWeek: DayOfWeek,
        hour: Int,
        minute: Int
    ): Long {
        require(hour in 0..23 && minute in 0..59) { "Schedule time is invalid." }
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(nowEpochMillis).atZone(zone)
        val daysUntil = (dayOfWeek.value - now.dayOfWeek.value + 7) % 7
        var next = now.toLocalDate().plusDays(daysUntil.toLong())
            .atTime(hour, minute).atZone(zone)
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        return Duration.between(now, next).toMillis().coerceAtLeast(0L)
    }
}

/** Detects an explicit user Wi-Fi-only instruction without forcing all network work onto Wi-Fi. */
object BackgroundNetworkPolicy {
    private val unmeteredOnlyPattern = Regex(
        """(?i)(?:\bwi[\s-]?fi\b.{0,20}\bonly\b|\bonly\b.{0,20}\bwi[\s-]?fi\b|\bunmetered\b)"""
    )

    fun requiresUnmeteredNetwork(instruction: String): Boolean =
        unmeteredOnlyPattern.containsMatchIn(instruction)
}
