package com.deadshot.ai.core.workflow

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Unique, network-constrained durable queue for one owner-approved private upload job. */
object BackgroundYouTubeUploadScheduler {
    private val enqueueMutex = Mutex()
    private const val PREFIX = "deadshot-youtube-private-upload"

    /**
     * Returns the existing unfinished work ID on repeated requests. This keeps the receipt
     * tied to the actual durable worker rather than the ID of a discarded KEEP request.
     */
    suspend fun enqueue(context: Context, jobId: String): UUID = withContext(Dispatchers.IO) {
        enqueueMutex.withLock {
            require(jobId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "YouTube job ID is invalid." }
            val uniqueName = "$PREFIX-$jobId"
            val manager = WorkManager.getInstance(context.applicationContext)
            val existing = manager.getWorkInfosForUniqueWork(uniqueName).get()
                .firstOrNull { info ->
                    info.state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)
                }
            if (existing != null) return@withLock existing.id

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
            // Wait for WorkManager's database operation so the QUEUED receipt is not
            // returned before the unique request is durably accepted.
            manager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request).result.get()
            val persisted = manager.getWorkInfosForUniqueWork(uniqueName).get()
            val actual = persisted.firstOrNull { it.id == request.id }
                ?: persisted.firstOrNull { it.state in setOf(
                    WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED
                ) }
                ?: throw IllegalStateException("WorkManager did not persist the YouTube upload request.")
            actual.id
        }
    }

    const val TAG = "deadshot-youtube-private-upload"
}
