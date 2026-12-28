package com.deadshot.ai.core.agent

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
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

    const val INTERVAL_HOURS = 6L
}
