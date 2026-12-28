package com.deadshot.ai.core.agent

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.workDataOf
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Installs one persistent six-hour proactive health/recommendation cycle. */
object ProactiveAssistantScheduler {
    private const val UNIQUE_WORK_NAME = "deadshot-proactive-assistant"

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<ProactiveAssistantWorker>(
            INTERVAL_HOURS,
            TimeUnit.HOURS
        ).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /** Queue an immediate review after meaningful Board/task events, without duplicating a running event pass. */
    fun requestEvaluation(context: Context, trigger: String) {
        val request = OneTimeWorkRequestBuilder<ProactiveAssistantWorker>()
            .setInputData(workDataOf(ProactiveAssistantWorker.KEY_TRIGGER to trigger.take(96)))
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            EVENT_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    private const val EVENT_WORK_NAME = "deadshot-proactive-assistant-event"
    const val INTERVAL_HOURS = 6L
}
