package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.DeadshotRuntime
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * WorkManager runner for an encrypted three-Short batch journal.
 * WorkManager input contains only the opaque batch ID; scripts, plans and outputs stay encrypted
 * in app-private storage and successful step checkpoints are committed after each step.
 */
class CreatorShortsBatchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val batchId = inputData.getString(KEY_BATCH_ID)?.takeIf(String::isNotBlank)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Shorts batch ID is missing."))
        if (!batchId.matches(Regex("[A-Za-z0-9._-]{4,48}"))) {
            return Result.failure(workDataOf(KEY_ERROR to "Shorts batch ID is invalid."))
        }

        return try {
            val runtime = DeadshotRuntime(applicationContext)
            val journal = journal()
            val checkpoint = journal.load(batchId, runtime.workflowOrchestrator.knownSkillIds())
                ?: return Result.failure(workDataOf(KEY_ERROR to "Encrypted Shorts batch journal was not found."))
            val completed = checkpoint.resumeResultsByWorkflow
                .mapValues { it.value.toMutableList() }
                .toMutableMap()

            val execution = runtime.shortsBatchRunner.execute(
                batch = checkpoint.batch,
                resumeResultsByWorkflow = checkpoint.resumeResultsByWorkflow,
                stopAfterRetryableFailure = true,
                onStep = { workflowId, step ->
                    if (step.status == WorkflowStepStatus.SUCCEEDED &&
                        !step.message.startsWith("MODEL-ASSISTED TEXT OUTPUT ONLY")) {
                        // Text-only success is not a completed production artifact. Keep it
                        // rerunnable so a later build with a real engine does not skip the stage.
                        val saved = completed.getOrPut(workflowId) { mutableListOf() }
                        if (saved.none { it.stepId == step.stepId }) saved += step
                        journal.save(checkpoint.batch, completed)
                    }
                    setProgress(workDataOf(
                        KEY_ACTIVE_WORKFLOW to workflowId,
                        KEY_ACTIVE_STEP to step.stepId,
                        KEY_STEP_STATUS to step.status.name
                    ))
                },
                onShortFinished = {
                    journal.save(checkpoint.batch, completed)
                }
            )

            val retryableFailure = execution.shorts.any { short ->
                short.steps.any { it.taskResult?.retryable == true }
            }
            if (retryableFailure) {
                if (runAttemptCount < MAX_IO_RETRIES) return Result.retry()
                return Result.failure(workDataOf(
                    KEY_BATCH_ID to batchId,
                    KEY_BATCH_STATUS to "FAILED",
                    KEY_REPORT to execution.shorts.joinToString("\n") { it.summary() }.take(MAX_REPORT_CHARS),
                    KEY_ERROR to "Transient I/O retries were exhausted. The encrypted successful-step checkpoint is retained."
                ))
            }

            if (execution.isFullyComplete) {
                journal.delete(batchId)
                return Result.success(workDataOf(
                    KEY_BATCH_ID to batchId,
                    KEY_BATCH_STATUS to "COMPLETED",
                    KEY_COMPLETED_SHORTS to execution.completedShortCount,
                    KEY_REPORT to execution.shorts.joinToString("\n") { it.summary() }.take(MAX_REPORT_CHARS)
                ))
            }

            // Approval-pending, blocked, failed or text-only stages are surfaced to the host.
            // The journal remains available for explicit approval/recovery; no final media claim is made.
            Result.success(workDataOf(
                KEY_BATCH_ID to batchId,
                KEY_BATCH_STATUS to execution.shorts.joinToString(",") { it.status.name },
                KEY_COMPLETED_SHORTS to execution.completedShortCount,
                KEY_REPORT to execution.shorts.joinToString("\n") { it.summary() }.take(MAX_REPORT_CHARS)
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (transient: IOException) {
            if (runAttemptCount < MAX_IO_RETRIES) Result.retry()
            else Result.failure(workDataOf(KEY_BATCH_ID to batchId, KEY_ERROR to
                (transient.message ?: "Shorts batch I/O failed.").take(1_500)))
        } catch (error: Exception) {
            Result.failure(workDataOf(KEY_BATCH_ID to batchId, KEY_ERROR to
                (error.message ?: error.javaClass.simpleName).take(1_500)))
        }
    }

    private fun journal() = CreatorShortsBatchJournal(
        File(applicationContext.filesDir, "creator-shorts-batches"),
        AndroidKeystoreCreatorProjectDataProtector(KEYSTORE_ALIAS)
    )

    companion object {
        const val KEY_BATCH_ID = "creator_shorts_batch_id"
        const val KEY_BATCH_STATUS = "creator_shorts_batch_status"
        const val KEY_COMPLETED_SHORTS = "creator_shorts_completed_count"
        const val KEY_REPORT = "creator_shorts_batch_report"
        const val KEY_ERROR = "creator_shorts_batch_error"
        const val KEY_ACTIVE_WORKFLOW = "creator_shorts_active_workflow"
        const val KEY_ACTIVE_STEP = "creator_shorts_active_step"
        const val KEY_STEP_STATUS = "creator_shorts_step_status"
        private const val MAX_IO_RETRIES = 3
        private const val MAX_REPORT_CHARS = 5_000
        private const val KEYSTORE_ALIAS = CreatorShortsBatchJournal.KEYSTORE_ALIAS

        fun enqueue(context: Context, batchId: String): UUID {
            require(batchId.matches(Regex("[A-Za-z0-9._-]{4,48}"))) { "Shorts batch ID is invalid." }
            val request = OneTimeWorkRequestBuilder<CreatorShortsBatchWorker>()
                .setInputData(workDataOf(KEY_BATCH_ID to batchId))
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "deadshot-shorts-batch:$batchId",
                ExistingWorkPolicy.KEEP,
                request
            )
            return request.id
        }
    }
}
