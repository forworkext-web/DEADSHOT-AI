package com.deadshot.ai.core.workflow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.deadshot.ai.DeadshotRuntime
import kotlinx.coroutines.CancellationException

/**
 * Process-death-safe private YouTube upload worker. Only the opaque job ID is
 * stored in WorkManager Data; the MP4, metadata, OAuth token and resumable URL
 * remain in app-private/encrypted stores.
 */
class YouTubePrivateUploadWorker(
    appContext: Context,
    parameters: WorkerParameters
) : CoroutineWorker(appContext, parameters) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID)
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{4,64}")) }
            ?: return Result.failure(Data.Builder().putString("reason", "Missing or invalid YouTube job ID.").build())
        val runtime = DeadshotRuntime(applicationContext)
        val job = runtime.youtubePublishJobStore.get(jobId)
            ?: return Result.failure(Data.Builder().putString("reason", "Encrypted YouTube upload job was not found.").build())
        if (job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE) return Result.success()
        if (job.state !in setOf(CreatorYouTubeJobState.APPROVED, CreatorYouTubeJobState.UPLOAD_PENDING) ||
            job.visibility != CreatorYouTubeVisibility.PRIVATE || job.approval == null
        ) {
            return Result.failure(Data.Builder().putString("reason", "A fresh exact private-upload owner approval is required.").build())
        }
        if (job.approval.matches(job.videoSha256, job.metadataSha256, job.visibility).not()) {
            return Result.failure(
                Data.Builder().putString("reason", "Private-upload approval expired or no longer matches the exact video/metadata. Re-approve in Security before resuming.").build()
            )
        }

        return try {
            setForeground(foregroundInfo("Preparing private YouTube upload…", true))
            val result = runtime.youtubeChannelManager.uploadVideoResumable(
                jobId, runtime.youtubePublishJobStore
            )
            setProgress(
                Data.Builder()
                    .putString("video_id", result.videoId)
                    .putString("state", "UPLOADED_PRIVATE")
                    .build()
            )
            setForeground(foregroundInfo("Private YouTube upload complete", false))
            Result.success(
                Data.Builder()
                    .putString("video_id", result.videoId)
                    .putString("state", "UPLOADED_PRIVATE")
                    .build()
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Leave UPLOAD_PENDING and its encrypted server-confirmed offset intact.
            // A retry/re-enqueue queries YouTube before sending any duplicate bytes.
            val latest = runtime.youtubePublishJobStore.get(jobId)
            val approvalStillValid = latest?.approval?.matches(
                latest.videoSha256, latest.metadataSha256, latest.visibility
            ) == true
            if (!approvalStillValid) Result.failure(
                Data.Builder()
                    .putString("reason", "Upload approval expired or became invalid. The encrypted session and server-confirmed offset were preserved; re-approve before resuming.")
                    .putString("state", latest?.state?.name)
                    .build()
            )
            else if (runAttemptCount < MAX_RETRIES) Result.retry()
            else Result.failure(
                Data.Builder()
                    .putString("reason", error.message?.take(500) ?: "Private upload failed.")
                    .putString("state", runtime.youtubePublishJobStore.get(jobId)?.state?.name)
                    .build()
            )
        }
    }

    private fun foregroundInfo(message: String, ongoing: Boolean): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "DEADSHOT YouTube uploads", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("DEADSHOT AI · YouTube")
            .setContentText(message)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    companion object {
        private const val KEY_JOB_ID = "youtube_job_id"
        private const val CHANNEL_ID = "deadshot-youtube-upload"
        private const val NOTIFICATION_ID = 7320
        private const val MAX_RETRIES = 6

        fun input(jobId: String): Data {
            require(jobId.matches(Regex("[A-Za-z0-9._-]{4,64}")))
            return Data.Builder().putString(KEY_JOB_ID, jobId).build()
        }
    }
}
