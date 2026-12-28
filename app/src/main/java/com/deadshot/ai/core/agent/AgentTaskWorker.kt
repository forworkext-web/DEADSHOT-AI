package com.deadshot.ai.core.agent

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.DeadshotRuntime
import java.io.IOException
import kotlinx.coroutines.CancellationException

internal fun Throwable.hasTransientIoCause(): Boolean =
    generateSequence(this) { it.cause }.take(16).any { it is IOException }

/**
 * Durable task runner. WorkManager persists this work across meeting closure and app restarts.
 * The worker reloads the already-selected local model only when a task needs it.
 */
class AgentTaskWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val mode = runCatching {
            BoardMode.valueOf(inputData.getString(KEY_BOARD_MODE) ?: "")
        }.getOrElse { return Result.failure(workDataOf(KEY_ERROR to "Invalid board mode.")) }
        val objective = inputData.getString(KEY_OBJECTIVE).orEmpty()
        val agentIds = inputData.getString(KEY_AGENT_IDS).orEmpty()
            .split(",").map(String::trim).filter(String::isNotBlank).toSet()
        if (objective.isBlank()) return Result.failure(workDataOf(KEY_ERROR to "Task objective is empty."))

        return try {
            val runtime = DeadshotRuntime(applicationContext)
            // Dark Board evidence adapters are deterministic and local; they do not require a model.
            // Normal Board may lazily restore the already-selected Qwen model after process death.
            val coordinator = runtime.masterAgentCoordinator
            if (coordinator.shouldLoadModelForTask(taskId) &&
                runtime.backgroundResourceMonitor.decision() == com.deadshot.ai.core.workflow.BackgroundResourceDecision.RUN &&
                !runtime.localModel.isQwen3Loaded &&
                runtime.localModel.selectedModel != null
            ) {
                runtime.localModel.loadSelectedModel()
            }
            val report = coordinator.executeBackgroundTask(
                taskId = taskId,
                mode = mode,
                agentIds = agentIds,
                objective = objective
            )
            ProactiveAssistantScheduler.requestEvaluation(
                applicationContext,
                "agent-task-completed:$taskId"
            )
            Result.success(workDataOf(KEY_REPORT to report))
        } catch (cancelled: CancellationException) {
            // WorkManager cancellation is an owner/system control signal, not a task failure.
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message ?: error::class.java.simpleName
            if (error.hasTransientIoCause() && runAttemptCount < MAX_RETRIES) {
                runCatching {
                    DeadshotRuntime(applicationContext).masterAgentCoordinator
                        .markBackgroundTaskRetrying(taskId, mode, objective, reason, runAttemptCount + 1)
                }
                Result.retry()
            } else {
                runCatching {
                    DeadshotRuntime(applicationContext).masterAgentCoordinator
                        .markBackgroundTaskFailed(taskId, mode, objective, reason)
                }
                Result.failure(workDataOf(KEY_ERROR to reason.take(1_500)))
            }
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_BOARD_MODE = "board_mode"
        const val KEY_AGENT_IDS = "agent_ids"
        const val KEY_OBJECTIVE = "objective"
        const val KEY_REPORT = "report"
        const val KEY_ERROR = "error"
        private const val MAX_RETRIES = 2
    }
}
