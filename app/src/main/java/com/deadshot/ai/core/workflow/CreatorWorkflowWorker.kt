package com.deadshot.ai.core.workflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.deadshot.ai.DeadshotRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Resumes a creator workflow from encrypted project history after process death.
 * WorkManager stores only a project ID; no scripts, media, tokens or credentials
 * are copied into WorkManager's plaintext input Data.
 */

/** Preserve resumable checkpoints on worker interruption without overwriting terminal results. */
internal fun creatorWorkflowStatusAfterInterruption(currentStatus: String): String? = when {
    currentStatus in setOf("COMPLETED", "COMPLETED_WITH_TEXT_ONLY_STEPS", "COMPLETED_WITH_LIMITATIONS", "BLOCKED", "FAILED", "CANCELLED") -> null
    currentStatus.startsWith("PAUSED") -> currentStatus
    else -> "PAUSED_INTERRUPTED"
}

class CreatorWorkflowWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        if (!projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) return Result.failure()

        val history = CreatorProjectHistoryStore(
            File(applicationContext.filesDir, "creator-history"),
            AndroidKeystoreCreatorProjectDataProtector()
        )
        val resourceMonitor = AndroidBackgroundResourceMonitor(applicationContext)
        return try {
            setForeground(foregroundInfo("Preparing workflow…", 0, true))
            val project = withContext(Dispatchers.IO) {
                history.get(projectId) ?: throw IOException("Encrypted creator project was not found.")
            }
            val encoded = project.workflowStateJson
                ?: throw IllegalStateException("The creator project has no resumable workflow checkpoint.")
            val runtime = DeadshotRuntime(applicationContext)
            val checkpoint = WorkflowCheckpointCodec.decode(
                encoded,
                runtime.brain.workflowOrchestrator.knownSkillIds()
            )
            val recurring = inputData.getBoolean(KEY_RECURRING, false)
            // A new periodic execution starts the saved plan from the beginning.
            // WorkManager keeps runAttemptCount > 0 while retrying this same run,
            // so a resource/network retry retains its latest encrypted checkpoint.
            val completed = if (recurring && runAttemptCount == 0) {
                withContext(Dispatchers.IO) {
                    history.save(project.copy(
                        status = "SCHEDULED_RUN",
                        workflowStateJson = WorkflowCheckpointCodec.encode(checkpoint.plan, emptyList())
                    ))
                }
                mutableListOf()
            } else {
                checkpoint.completedSteps.toMutableList()
            }
            val total = checkpoint.plan.steps.size.coerceAtLeast(1)

            deferAndRetryWhenResourcesAreInsufficient(
                monitor = resourceMonitor,
                history = history,
                projectId = projectId,
                plan = checkpoint.plan,
                completed = completed
            )

            val result = runtime.brain.workflowOrchestrator.execute(
                plan = checkpoint.plan,
                sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PERSONAL,
                resumeResults = completed
            ) { step ->
                // Check before a step starts, not after it succeeds: a result that
                // has already been produced must be checkpointed before any pause.
                if (step.status == WorkflowStepStatus.RUNNING) {
                    deferAndRetryWhenResourcesAreInsufficient(
                        monitor = resourceMonitor,
                        history = history,
                        projectId = projectId,
                        plan = checkpoint.plan,
                        completed = completed
                    )
                }
                val label = step.status.name.replace('_', ' ')
                setForeground(foregroundInfo("${step.stepId}: $label", completed.size * 100 / total, true))
                if (step.status != WorkflowStepStatus.RUNNING) {
                    if (step.status == WorkflowStepStatus.SUCCEEDED) {
                        completed.removeAll { it.stepId == step.stepId }
                        completed += step.copy(message = step.message.take(1_000))
                    }
                    val checkpointJson = WorkflowCheckpointCodec.encode(checkpoint.plan, completed)
                    val projectStatus = when (step.status) {
                        WorkflowStepStatus.NEEDS_APPROVAL, WorkflowStepStatus.PENDING -> "PAUSED_FOR_APPROVAL"
                        WorkflowStepStatus.FAILED -> "FAILED"
                        WorkflowStepStatus.BLOCKED -> "BLOCKED"
                        else -> "RUNNING"
                    }
                    withContext(Dispatchers.IO) {
                        val current = history.get(projectId)
                            ?: throw IOException("Creator project disappeared while the worker was running.")
                        history.save(
                            current.copy(
                                status = projectStatus,
                                content = (current.content + "\n" + "WORKFLOW ${step.stepId} · $label · ${step.message}").takeLast(60_000),
                                workflowStateJson = checkpointJson
                            )
                        )
                    }
                    setProgress(
                        Data.Builder()
                            .putInt("completed_steps", completed.size)
                            .putInt("total_steps", total)
                            .putString("current_step", step.stepId)
                            .putString("status", label)
                            .build()
                    )
                }
            }

            val summary = result.summary()
            withContext(Dispatchers.IO) {
                val current = history.get(projectId)
                    ?: throw IOException("Creator project disappeared before final status was saved.")
                history.save(
                    current.copy(
                        status = result.status.name,
                        content = (current.content + "\n\n" + summary).takeLast(60_000),
                        workflowStateJson = WorkflowCheckpointCodec.encode(checkpoint.plan, completed)
                    )
                )
            }
            setForeground(foregroundInfo("Workflow completed", 100, false))
            when (result.status) {
                WorkflowStatus.COMPLETED,
                WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS,
                WorkflowStatus.PAUSED_FOR_APPROVAL -> Result.success()
                WorkflowStatus.COMPLETED_WITH_LIMITATIONS,
                WorkflowStatus.BLOCKED,
                WorkflowStatus.FAILED -> Result.failure()
            }
        } catch (cancelled: CancellationException) {
            // Preserve the last encrypted checkpoint; a WorkManager stop must not leave RUNNING state.
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    history.get(projectId)?.let { current ->
                        creatorWorkflowStatusAfterInterruption(current.status)?.let { nextStatus ->
                            history.save(current.copy(
                                status = nextStatus,
                                content = (current.content + "\nWorkflow interrupted; the last verified checkpoint was retained.").takeLast(60_000)
                            ))
                        }
                    }
                }
            }
            throw cancelled
        } catch (deferred: ResourceDeferredException) {
            Result.retry()
        } catch (error: IOException) {
            if (runAttemptCount < MAX_RETRIES) Result.retry()
            else Result.failure()
        } catch (error: Exception) {
            Result.failure()
        }
    }

    private suspend fun deferAndRetryWhenResourcesAreInsufficient(
        monitor: AndroidBackgroundResourceMonitor,
        history: CreatorProjectHistoryStore,
        projectId: String,
        plan: WorkflowPlan,
        completed: List<WorkflowStepResult>
    ) {
        val decision = monitor.decision()
        if (decision == BackgroundResourceDecision.RUN) return
        val checkpointJson = WorkflowCheckpointCodec.encode(plan, completed)
        withContext(Dispatchers.IO) {
            val current = history.get(projectId)
                ?: throw IOException("Creator project disappeared while pausing for device resources.")
            history.save(
                current.copy(
                    status = "PAUSED_RESOURCE_${decision.name}",
                    content = (
                        current.content +
                            "\nBackground work paused: ${decision.name}. The saved checkpoint will resume when conditions improve."
                        ).takeLast(60_000),
                    workflowStateJson = checkpointJson
                )
            )
        }
        throw ResourceDeferredException(decision)
    }

    private fun foregroundInfo(message: String, progress: Int, ongoing: Boolean): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "DEADSHOT background work", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("DEADSHOT AI · Background workflow")
            .setContentText(message)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .build()
        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    companion object {
        private const val KEY_PROJECT_ID = "project_id"
        private const val KEY_RECURRING = "recurring"
        private const val CHANNEL_ID = "deadshot-background-work"
        private const val NOTIFICATION_ID = 7319
        private const val MAX_RETRIES = 5

        fun input(projectId: String, recurring: Boolean = false): Data = Data.Builder()
            .putString(KEY_PROJECT_ID, projectId)
            .putBoolean(KEY_RECURRING, recurring)
            .build()
    }
}

private class ResourceDeferredException(val decision: BackgroundResourceDecision) :
    Exception("Background workflow deferred: ${decision.name}")
