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

/** Unique, network-constrained durable queue for one owner-approved private upload job. */
object BackgroundYouTubeUploadScheduler {
    private const val PREFIX = "deadshot-youtube-private-upload"

    fun enqueue(context: Context, jobId: String): UUID {
        require(jobId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "YouTube job ID is invalid." }
        val request = OneTimeWorkRequestBuilder<YouTubePrivateUploadWorker>()
            .setInputData(YouTubePrivateUploadWorker.input(jobId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("$PREFIX-$jobId", ExistingWorkPolicy.KEEP, request)
        return request.id
    }

    const val TAG = "deadshot-youtube-private-upload"
}
