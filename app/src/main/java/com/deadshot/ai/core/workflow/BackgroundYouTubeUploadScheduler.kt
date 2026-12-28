package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.TimeUnit

/** Unique, network-constrained durable queue for one owner-approved private upload job. */
object BackgroundYouTubeUploadScheduler {
    private const val PREFIX = "deadshot-youtube-private-upload"

    suspend fun enqueue(context: Context, jobId: String): UUID = withContext(Dispatchers.IO) {
        require(jobId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "YouTube job ID is invalid." }
        val uniqueName = "$PREFIX-$jobId"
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
        val manager = WorkManager.getInstance(context.applicationContext)
        runInterruptible {
            manager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request).result.get()
            val active = manager.getWorkInfosForUniqueWork(uniqueName).get()
                .firstOrNull { info ->
                    info.state == androidx.work.WorkInfo.State.ENQUEUED ||
                        info.state == androidx.work.WorkInfo.State.RUNNING ||
                        info.state == androidx.work.WorkInfo.State.BLOCKED
                }
            // KEEP may preserve an older active request instead of the new request ID.
            active?.id ?: request.id
        }
    }

    const val TAG = "deadshot-youtube-private-upload"
}
