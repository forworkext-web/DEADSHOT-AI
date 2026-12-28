package com.deadshot.ai.core.agent

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.DeadshotRuntime
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal fun Throwable.hasTransientIoCause(): Boolean =
    generateSequence(this) { it.cause }.take(16).any { it is IOException }

/** WorkManager receives only opaque identifiers; private task objectives stay in encrypted app state. */
internal fun buildAgentTaskInputData(taskId: String, mode: BoardMode, agentIds: List<String>): Data {
    require(taskId.matches(Regex("task-[a-f0-9]{14}"))) { "Agent task ID is invalid." }
    require(agentIds.isNotEmpty() && agentIds.all { it.matches(Regex("[A-Z][0-9]")) }) {
        "Agent assignment is invalid."
    }
    return workDataOf(
        AgentTaskWorker.KEY_TASK_ID to taskId,
        AgentTaskWorker.KEY_BOARD_MODE to mode.name,
        AgentTaskWorker.KEY_AGENT_IDS to agentIds.joinToString(",")
    )
}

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
        }.getOrElse { return Result.failure(workDataOf(KEY_ERROR to "INVALID_BOARD_MODE")) }
        val agentIds = inputData.getString(KEY_AGENT_IDS).orEmpty()
            .split(",").map(String::trim).filter(String::isNotBlank).toSet()
        if (agentIds.isEmpty()) return Result.failure(workDataOf(KEY_ERROR to "AGENT_ASSIGNMENT_EMPTY"))

        var coordinator: MasterAgentCoordinator? = null
        return try {
            val runtime = DeadshotRuntime(applicationContext)
            val taskCoordinator = runtime.masterAgentCoordinator
            coordinator = taskCoordinator
            if (taskCoordinator.backgroundTaskObjective(taskId).isNullOrBlank()) {
                return Result.failure(workDataOf(KEY_ERROR to "TASK_STATE_MISSING"))
            }
            // Dark Board evidence adapters are deterministic and local; they do not require a model.
            // Normal Board may lazily restore the already-selected Qwen model after process death.
            if (taskCoordinator.shouldLoadModelForTask(taskId) &&
                runtime.backgroundResourceMonitor.decision() == com.deadshot.ai.core.workflow.BackgroundResourceDecision.RUN &&
                !runtime.localModel.isQwen3Loaded &&
                runtime.localModel.selectedModel != null
            ) {
                runtime.localModel.loadSelectedModel()
            }
            taskCoordinator.executeBackgroundTask(
                taskId = taskId,
                mode = mode,
                agentIds = agentIds
            )
            ProactiveAssistantScheduler.requestEvaluation(
                applicationContext,
                "agent-task-completed:$taskId"
            )
            // Detailed output is already persisted in encrypted Board task history.
            Result.success()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                coordinator?.let { activeCoordinator ->
                    runCatching {
                        activeCoordinator.markBackgroundTaskInterrupted(
                            taskId = taskId,
                            mode = mode,
                            reason = cancelled.message ?: "WorkManager interrupted this task."
                        )
                    }
                }
            }
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message ?: error::class.java.simpleName
            val recoveryCoordinator = coordinator ?: runCatching {
                DeadshotRuntime(applicationContext).masterAgentCoordinator
            }.getOrNull()
            if (error.hasTransientIoCause() && runAttemptCount < MAX_RETRIES) {
                runCatching {
                    recoveryCoordinator?.markBackgroundTaskRetrying(taskId, mode, reason, runAttemptCount + 1)
                }
                Result.retry()
            } else {
                runCatching {
                    recoveryCoordinator?.markBackgroundTaskFailed(taskId, mode, reason)
                }
                // Detailed failure reason is stored in encrypted Board task state.
                Result.failure(workDataOf(KEY_ERROR to "TASK_FAILED"))
            }
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_BOARD_MODE = "board_mode"
        const val KEY_AGENT_IDS = "agent_ids"
        /** Legacy key retained for already-enqueued work; new requests never write it. */
        @Deprecated("Objectives are read from encrypted Board task state.")
        const val KEY_OBJECTIVE = "objective"
        const val KEY_REPORT = "report"
        const val KEY_ERROR = "error"
        private const val MAX_RETRIES = 2
    }
}
