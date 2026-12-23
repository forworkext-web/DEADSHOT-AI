package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Enqueues a persistent creator workflow; WorkManager enforces unique execution. */
object BackgroundWorkflowScheduler {
    fun enqueue(context: Context, projectId: String, requiresNetwork: Boolean): UUID {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Project ID is invalid." }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (requiresNetwork) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED)
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<CreatorWorkflowWorker>()
            .setInputData(CreatorWorkflowWorker.input(projectId))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .addTag("$TAG:$projectId")
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "$TAG:$projectId",
            ExistingWorkPolicy.KEEP,
            request
        )
        return request.id
    }

    fun cancel(context: Context, projectId: String) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Project ID is invalid." }
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("$TAG:$projectId")
    }

    private const val TAG = "deadshot-creator-workflow"
}
