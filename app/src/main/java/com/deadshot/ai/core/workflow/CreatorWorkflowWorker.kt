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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Resumes a creator workflow from encrypted project history after process death.
 * WorkManager stores only a project ID; no scripts, media, tokens or credentials
 * are copied into WorkManager's plaintext input Data.
 */
class CreatorWorkflowWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID)
            ?: return Result.failure(Data.Builder().putString("reason", "Missing project ID").build())
        if (!projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) return Result.failure()

        val protector = AndroidKeystoreCreatorProjectDataProtector()
        val history = CreatorProjectHistoryStore(
            File(applicationContext.filesDir, "creator-history"),
            protector
        )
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
            var completed = checkpoint.completedSteps.toMutableList()
            val total = checkpoint.plan.steps.size.coerceAtLeast(1)

            val result = runtime.brain.workflowOrchestrator.execute(
                plan = checkpoint.plan,
                sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PERSONAL,
                resumeResults = completed
            ) { step ->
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
            val finalStatus = result.status.name
            withContext(Dispatchers.IO) {
                val current = history.get(projectId)
                    ?: throw IOException("Creator project disappeared before final status was saved.")
                history.save(
                    current.copy(
                        status = finalStatus,
                        content = (current.content + "\n\n" + summary).takeLast(60_000),
                        workflowStateJson = WorkflowCheckpointCodec.encode(checkpoint.plan, completed)
                    )
                )
            }
            setForeground(foregroundInfo(summary.take(140), 100, false))
            when (result.status) {
                WorkflowStatus.COMPLETED,
                WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS,
                WorkflowStatus.PAUSED_FOR_APPROVAL -> Result.success()
                WorkflowStatus.BLOCKED,
                WorkflowStatus.FAILED -> Result.failure(Data.Builder().putString("summary", summary.take(500)).build())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            if (runAttemptCount < MAX_RETRIES) Result.retry()
            else Result.failure(Data.Builder().putString("reason", error.message?.take(400)).build())
        } catch (error: Exception) {
            Result.failure(Data.Builder().putString("reason", error.message?.take(400) ?: error::class.simpleName).build())
        }
    }

    private fun foregroundInfo(message: String, progress: Int, ongoing: Boolean): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "DEADSHOT background work", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
        }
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
        private const val CHANNEL_ID = "deadshot-background-work"
        private const val NOTIFICATION_ID = 7319
        private const val MAX_RETRIES = 5

        fun input(projectId: String): Data = Data.Builder().putString(KEY_PROJECT_ID, projectId).build()
    }
}
