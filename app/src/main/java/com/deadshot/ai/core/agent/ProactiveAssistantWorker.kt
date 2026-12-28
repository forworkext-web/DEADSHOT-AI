package com.deadshot.ai.core.agent

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.deadshot.ai.DeadshotRuntime
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.DeviceHealthSnapshot
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ProactiveIntelligenceEngine
import com.deadshot.ai.core.memory.EncryptedMemoryStore
import com.deadshot.ai.core.workflow.BackgroundResourceDecision
import com.deadshot.ai.core.device.DeadshotAccessibilityService
import kotlinx.coroutines.CancellationException
import com.deadshot.ai.core.brain.runCatchingCancellable

/** Periodic device/Board evaluator that writes bounded suggestions to encrypted memory only. */
class ProactiveAssistantWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            val runtime = DeadshotRuntime(applicationContext)
            val resource = runtime.backgroundResourceMonitor.snapshot()
            val boardSummary = runtime.masterAgentCoordinator.proactiveSummary()
            val trigger = inputData.getString(KEY_TRIGGER).orEmpty()
            val insights = ProactiveIntelligenceEngine.evaluate(
                DeviceHealthSnapshot(
                    masterBrainReady = runtime.brain.health().localModelReady,
                    accessibilityConnected = DeadshotAccessibilityService.isConnected(applicationContext),
                    batteryPercent = resource.batteryPercent,
                    availableMemoryBytes = resource.availableMemoryBytes,
                    lowMemory = resource.systemReportsLowMemory,
                    pendingBoardTasks = runtime.masterAgentCoordinator.pendingTaskCount(),
                    retryingBoardTasks = runtime.masterAgentCoordinator.retryingTaskCount(),
                    activeBoardMode = runtime.masterAgentCoordinator.activeMeetingBoardName()
                )
            )
            val snapshot = buildString {
                appendLine("DEADSHOT PROACTIVE ASSISTANT")
                if (trigger.isNotBlank()) appendLine("Event trigger: $trigger")
                if (insights.isNotEmpty()) appendLine(ProactiveIntelligenceEngine.toPromptContext(insights))
                if (boardSummary.isNotBlank()) appendLine(boardSummary)
                if (insights.isEmpty() && boardSummary.isBlank()) {
                    appendLine("Device and Board status are healthy. No urgent intervention is recommended.")
                }
                append("Recommendation only. No action was executed.")
            }.take(MAX_SNAPSHOT_CHARS)

            val generated = if (
                runtime.backgroundResourceMonitor.decision() == BackgroundResourceDecision.RUN &&
                runtime.brain.modelRouter.hasReadyProvider()
            ) runCatchingCancellable {
                runtime.brain.generateTextOnly(
                    ModelRequest(
                        prompt = """
                            You are DEADSHOT's proactive operations assistant.
                            Review the aggregate device and Board status below.
                            Suggest at most three concrete, low-risk next steps for the owner.
                            Do not claim that an action ran. Do not publish, send, purchase, change accounts,
                            grant permissions or delete data. If no action is needed, say so.
                            STATUS:
                            $snapshot
                        """.trimIndent(),
                        sensitivity = DataSensitivity.PERSONAL
                    )
                ).getOrThrow().text.trim().take(MAX_SUGGESTION_CHARS)
            }.getOrNull() else null

            val finalText = generated?.takeIf { it.isNotBlank() } ?: snapshot
            val memory = EncryptedMemoryStore(applicationContext)
            val latest = memory.list().firstOrNull { it.category == CATEGORY }
            if (latest?.text != finalText) memory.save(finalText, category = CATEGORY)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val CATEGORY = "proactive_assistant"
        const val KEY_TRIGGER = "trigger"
        private const val MAX_SNAPSHOT_CHARS = 3_800
        private const val MAX_SUGGESTION_CHARS = 3_000
    }
}
