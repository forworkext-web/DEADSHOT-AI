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
    fun enqueue(
        context: Context,
        projectId: String,
        requiresNetwork: Boolean,
        requiresUnmeteredNetwork: Boolean = false
    ): UUID {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Project ID is invalid." }
        require(!requiresUnmeteredNetwork || requiresNetwork) {
            "Unmetered network requires network connectivity."
        }
        val networkType = when {
            requiresUnmeteredNetwork -> NetworkType.UNMETERED
            requiresNetwork -> NetworkType.CONNECTED
            else -> NetworkType.NOT_REQUIRED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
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

/** Detects an explicit user Wi-Fi-only instruction without forcing all network work onto Wi-Fi. */
object BackgroundNetworkPolicy {
    private val unmeteredOnlyPattern = Regex(
        """(?i)(?:\bwi[\s-]?fi\b.{0,20}\bonly\b|\bonly\b.{0,20}\bwi[\s-]?fi\b|\bunmetered\b)"""
    )

    fun requiresUnmeteredNetwork(instruction: String): Boolean =
        unmeteredOnlyPattern.containsMatchIn(instruction)
}
