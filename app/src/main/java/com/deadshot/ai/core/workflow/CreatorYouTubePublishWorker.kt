package com.deadshot.ai.core.workflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deadshot.ai.DeadshotRuntime
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Executes only previously owner-approved YouTube jobs. WorkManager stores the encrypted
 * journal ID and operation name, never OAuth tokens, approval receipts, or media bytes.
 */
class CreatorYouTubePublishWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID)?.takeIf(String::isNotBlank)
            ?: return Result.failure(workDataOf(KEY_ERROR to "YouTube publish job ID is missing."))
        val operation = inputData.getString(KEY_OPERATION)
            ?: return Result.failure(workDataOf(KEY_ERROR to "YouTube publish operation is missing."))

        return try {
            val runtime = DeadshotRuntime(applicationContext)
            val currentJob = runtime.youtubePublishCoordinator.getJob(jobId)
                ?: throw IOException("YouTube publish job not found.")
            val alreadyCompleted = when (operation) {
                OP_UPLOAD_PRIVATE -> currentJob.state == CreatorYouTubeJobState.UPLOADED_PRIVATE ||
                    currentJob.state == CreatorYouTubeJobState.PUBLISHED
                OP_PUBLISH_VISIBILITY -> currentJob.state == CreatorYouTubeJobState.PUBLISHED
                else -> false
            }
            if (!alreadyCompleted) {
                setForeground(createForegroundInfo(jobId, operation))
                // OAuth scopes are persisted, but bearer tokens are memory-only and reacquired on demand.
                check(!runtime.youtubeOAuthSession.accessToken().isNullOrBlank()) {
                    "Google/YouTube access token could not be reacquired."
                }
            }
            when (operation) {
                OP_UPLOAD_PRIVATE -> {
                    val video = runtime.youtubePublishCoordinator.uploadApprovedPrivately(jobId)
                    Result.success(
                        workDataOf(
                            KEY_JOB_ID to jobId,
                            KEY_STATUS to "UPLOADED_PRIVATE",
                            KEY_VIDEO_ID to video.videoId
                        )
                    )
                }
                OP_PUBLISH_VISIBILITY -> {
                    val result = runtime.youtubePublishCoordinator.publishApprovedVisibility(jobId)
                    Result.success(
                        workDataOf(
                            KEY_JOB_ID to jobId,
                            KEY_STATUS to "PUBLISHED",
                            KEY_VIDEO_ID to result.videoId,
                            KEY_WATCH_URL to result.watchUrl,
                            KEY_VISIBILITY to result.visibility.name
                        )
                    )
                }
                else -> Result.failure(workDataOf(KEY_JOB_ID to jobId, KEY_ERROR to "Unknown YouTube publish operation."))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Never retry an ambiguous session-creation outcome: without a persisted session URL
            // a second attempt could create a duplicate remote video. Existing sessions resume
            // from their server-acknowledged offset; visibility updates are idempotent.
            val recoveryJob = runCatching {
                DeadshotRuntime(applicationContext).youtubePublishCoordinator.getJob(jobId)
            }.getOrNull()
            val safeToResume = canRetryYouTubeOperation(
                operation = operation,
                state = recoveryJob?.state,
                hasUploadSession = !recoveryJob?.uploadSessionUrl.isNullOrBlank(),
                hasUploadedVideo = !recoveryJob?.youtubeVideoId.isNullOrBlank(),
                visibility = recoveryJob?.visibility
            )
            if (error.hasIoCause() && safeToResume && runAttemptCount < MAX_TRANSIENT_IO_RETRIES) {
                Result.retry()
            } else {
                Result.failure(
                    workDataOf(
                        KEY_JOB_ID to jobId,
                        KEY_STATUS to "FAILED_OR_OUTCOME_UNKNOWN",
                        KEY_ERROR to (error.message ?: error.javaClass.simpleName).take(1_500)
                    )
                )
            }
        }
    }

    private fun createForegroundInfo(jobId: String, operation: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "DEADSHOT background publishing", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("DEADSHOT YouTube publishing")
            .setContentText(if (operation == OP_UPLOAD_PRIVATE) "Uploading approved video…" else "Applying approved visibility…")
            .setSubText("Job: $jobId")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
        return ForegroundInfo(
            NOTIFICATION_ID_BASE + (jobId.hashCode() and 0x7FFF),
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    companion object {
        const val KEY_JOB_ID = "youtube_publish_job_id"
        const val KEY_OPERATION = "youtube_publish_operation"
        const val KEY_STATUS = "youtube_publish_status"
        const val KEY_VIDEO_ID = "youtube_video_id"
        const val KEY_WATCH_URL = "youtube_watch_url"
        const val KEY_VISIBILITY = "youtube_visibility"
        const val KEY_ERROR = "youtube_publish_error"
        private const val CHANNEL_ID = "deadshot_youtube_publish"
        private const val NOTIFICATION_ID_BASE = 7_310
        private const val RETRY_BACKOFF_SECONDS = 15L
        private const val MAX_TRANSIENT_IO_RETRIES = 3
        private const val OP_UPLOAD_PRIVATE = "UPLOAD_PRIVATE"
        private const val OP_PUBLISH_VISIBILITY = "PUBLISH_VISIBILITY"

        fun enqueuePrivateUpload(context: Context, jobId: String): java.util.UUID =
            enqueue(context, jobId, OP_UPLOAD_PRIVATE)

        fun enqueueVisibilityPublish(context: Context, jobId: String): java.util.UUID =
            enqueue(context, jobId, OP_PUBLISH_VISIBILITY)

        private fun enqueue(context: Context, jobId: String, operation: String): java.util.UUID {
            require(jobId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "YouTube publish job ID is invalid." }
            val data = Data.Builder()
                .putString(KEY_JOB_ID, jobId)
                .putString(KEY_OPERATION, operation)
                .build()
            val request = OneTimeWorkRequestBuilder<CreatorYouTubePublishWorker>()
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .addTag("deadshot-youtube-publish")
                .addTag("deadshot-youtube-job-$jobId")
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "deadshot-youtube-$jobId-$operation",
                ExistingWorkPolicy.KEEP,
                request
            )
            return request.id
        }
    }
}

/** Only a persisted resumable upload session or an idempotent visibility update may retry. */
internal fun canRetryYouTubeOperation(
    operation: String,
    state: CreatorYouTubeJobState?,
    hasUploadSession: Boolean,
    hasUploadedVideo: Boolean,
    visibility: CreatorYouTubeVisibility?
): Boolean = when (operation) {
    "UPLOAD_PRIVATE" ->
        state == CreatorYouTubeJobState.UPLOAD_PENDING && hasUploadSession
    "PUBLISH_VISIBILITY" ->
        state == CreatorYouTubeJobState.APPROVED && hasUploadedVideo &&
            visibility != null && visibility != CreatorYouTubeVisibility.PRIVATE
    else -> false
}

/** True only for transport/file I/O failures; API validation and permission errors stay terminal. */
internal fun Throwable.hasIoCause(): Boolean =
    generateSequence(this) { it.cause }.take(16).any { it is IOException }
