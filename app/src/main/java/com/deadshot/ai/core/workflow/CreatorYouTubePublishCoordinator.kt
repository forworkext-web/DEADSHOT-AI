package com.deadshot.ai.core.workflow

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Two-stage, journal-backed publisher.
 *
 * Every upload is private first. Public/unlisted visibility requires a second, fresh
 * approval after the private video ID has been persisted. Ambiguous upload failures
 * remain UPLOAD_PENDING so the app cannot silently create duplicate videos.
 */
class CreatorYouTubePublishCoordinator(
    private val channel: CreatorYouTubeChannelManager,
    private val jobs: CreatorYouTubePublishJobStore,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun isAuthorizedForUpload(): Boolean =
        CreatorYouTubeCapability.UPLOAD_VIDEO in channel.grantedCapabilities()

    suspend fun isAuthorizedForVisibilityChanges(): Boolean =
        CreatorYouTubeCapability.CHANGE_VISIBILITY in channel.grantedCapabilities()

    suspend fun createDraft(
        jobId: String,
        projectId: String,
        videoFile: File,
        metadata: CreatorYouTubeMetadata
    ): CreatorYouTubePublishJob = withContext(Dispatchers.IO) {
        val file = videoFile.canonicalFile
        require(file.isFile && file.canRead()) { "Final video file is missing or unreadable." }
        require(metadata.validate().isEmpty()) { metadata.validate().joinToString(" ") }
        val videoHash = sha256(file)
        jobs.saveDraft(
            CreatorYouTubePublishJob(
                id = jobId,
                projectId = projectId,
                videoPath = file.absolutePath,
                videoSha256 = videoHash,
                metadata = metadata,
                metadataSha256 = metadata.sha256(),
                visibility = CreatorYouTubeVisibility.PRIVATE
            )
        )
    }

    /** Uploads privately; an uncertain HTTP result is journaled and never auto-retried. */
    suspend fun uploadPrivately(
        jobId: String,
        approval: CreatorYouTubePublishApproval
    ): CreatorYouTubeVideoSummary {
        val draft = jobs.get(jobId) ?: throw IOException("YouTube publish job not found.")
        require(draft.visibility == CreatorYouTubeVisibility.PRIVATE) {
            "The first YouTube upload must be private. Public/unlisted visibility needs a second approval."
        }
        require(draft.state == CreatorYouTubeJobState.DRAFT || draft.state == CreatorYouTubeJobState.FAILED) {
            "This job has already started. Check its saved status before taking another action."
        }
        val file = File(draft.videoPath).canonicalFile
        require(file.isFile && file.canRead()) { "Final video file is missing or unreadable." }
        require(withContext(Dispatchers.IO) { sha256(file) }.equals(draft.videoSha256, ignoreCase = true)) {
            "Video file changed after the draft was created; create a new draft and approval."
        }
        require(draft.metadataSha256.equals(draft.metadata.sha256(), ignoreCase = true)) {
            "YouTube metadata changed after the draft was created."
        }
        require(draft.metadata.validate().isEmpty()) { draft.metadata.validate().joinToString(" ") }
        require(CreatorYouTubeCapability.UPLOAD_VIDEO in channel.grantedCapabilities()) {
            "Google/YouTube upload permission is not granted. Reconnect the account with YouTube upload access."
        }

        jobs.approve(jobId, approval)
        jobs.beginUpload(jobId)
        val payloadHash = sha256("upload:${draft.videoSha256}:${draft.metadata.sha256()}:PRIVATE")
        val actionApproval = approval.toChannelActionApproval(
            CreatorYouTubeActionKind.UPLOAD,
            draft.videoSha256,
            payloadHash
        )
        return try {
            val uploaded = channel.uploadVideo(
                file,
                draft.metadata,
                CreatorYouTubeVisibility.PRIVATE,
                actionApproval
            )
            require(uploaded.videoId.matches(YOUTUBE_VIDEO_ID)) { "YouTube returned an invalid video ID." }
            jobs.markUploadedPrivate(jobId, uploaded.videoId)
            uploaded
        } catch (cancelled: CancellationException) {
            runCatching {
                jobs.recordUploadOutcomeUnknown(jobId, "Coroutine cancelled during upload; remote outcome may be unknown.")
            }
            throw cancelled
        } catch (error: Exception) {
            runCatching {
                jobs.recordUploadOutcomeUnknown(jobId, error.message ?: error.javaClass.simpleName)
            }
            throw IllegalStateException(
                "YouTube upload outcome is uncertain. The job remains pending to prevent duplicate uploads. Check the channel before creating another upload.",
                error
            )
        }
    }

    /** Uploads the exact thumbnail declared in the metadata, with its own action-specific owner approval. */
    suspend fun uploadApprovedThumbnail(
        jobId: String,
        thumbnailFile: File,
        approval: CreatorYouTubeChannelActionApproval
    ) {
        val job = jobs.get(jobId) ?: throw IOException("YouTube publish job not found.")
        val videoId = job.youtubeVideoId ?: throw IllegalStateException("A private YouTube upload must complete first.")
        require(job.state in setOf(
            CreatorYouTubeJobState.UPLOADED_PRIVATE,
            CreatorYouTubeJobState.APPROVED,
            CreatorYouTubeJobState.PUBLISHED
        )) { "Thumbnail upload is only available after the video upload completes." }
        val declaredPath = job.metadata.thumbnailPath
            ?: throw IllegalStateException("The approved metadata snapshot has no thumbnail path.")
        val file = thumbnailFile.canonicalFile
        require(file.isFile && file.canRead()) { "Thumbnail file is missing or unreadable." }
        require(file.absolutePath == File(declaredPath).canonicalPath) {
            "Thumbnail file does not match the path in the approved metadata snapshot."
        }
        require(CreatorYouTubeCapability.UPLOAD_THUMBNAIL in channel.grantedCapabilities()) {
            "Google/YouTube thumbnail-management permission is not granted."
        }
        val digest = withContext(Dispatchers.IO) { sha256("thumbnail:$videoId:${sha256(file)}") }
        require(approval.matches(CreatorYouTubeActionKind.UPLOAD_THUMBNAIL, videoId, digest, now())) {
            "Fresh owner approval for this exact thumbnail is required."
        }
        channel.uploadThumbnail(videoId, file, approval)
    }

    /** Changes visibility only after a new approval bound to the uploaded video and metadata. */
    suspend fun publishWithFreshVisibilityApproval(
        jobId: String,
        approval: CreatorYouTubePublishApproval
    ): CreatorYouTubePublishResult {
        val job = jobs.get(jobId) ?: throw IOException("YouTube publish job not found.")
        val videoId = job.youtubeVideoId ?: throw IllegalStateException("A private YouTube upload must complete first.")
        require(CreatorYouTubeCapability.CHANGE_VISIBILITY in channel.grantedCapabilities()) {
            "Google/YouTube visibility-management permission is not granted."
        }
        require(approval.visibility != CreatorYouTubeVisibility.PRIVATE) {
            "Choose PUBLIC or UNLISTED for the visibility-change approval."
        }
        val approved = jobs.approveVisibilityChange(jobId, approval)
        val actionApproval = approval.toChannelActionApproval(
            CreatorYouTubeActionKind.CHANGE_VISIBILITY,
            videoId,
            sha256("visibility:${approval.visibility}")
        )
        try {
            channel.changeVideoVisibility(videoId, approval.visibility, actionApproval)
        } catch (cancelled: CancellationException) {
            runCatching {
                jobs.recordVisibilityChangeError(jobId, "Coroutine cancelled during visibility change; remote outcome may be unknown.")
            }
            throw cancelled
        } catch (error: Exception) {
            runCatching {
                jobs.recordVisibilityChangeError(jobId, error.message ?: error.javaClass.simpleName)
            }
            throw IllegalStateException(
                "YouTube visibility outcome needs reconciliation. The approved job was retained; review the video's current visibility before retrying.",
                error
            )
        }
        jobs.markPublished(jobId)
        return CreatorYouTubePublishResult(
            videoId = videoId,
            watchUrl = "https://www.youtube.com/watch?v=$videoId",
            uploadedAtEpochMillis = now(),
            visibility = approved.visibility
        )
    }

    fun getJob(jobId: String): CreatorYouTubePublishJob? = jobs.get(jobId)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun CreatorYouTubePublishApproval.toChannelActionApproval(
        action: CreatorYouTubeActionKind,
        resourceId: String,
        payloadHash: String
    ) = CreatorYouTubeChannelActionApproval(
        action = action,
        resourceId = resourceId,
        payloadSha256 = payloadHash,
        approvedAtEpochMillis = approvedAtEpochMillis,
        expiresAtEpochMillis = expiresAtEpochMillis,
        ownerConfirmed = ownerConfirmed
    )

    private companion object {
        val YOUTUBE_VIDEO_ID = Regex("^[A-Za-z0-9_-]{6,32}$")
    }
}
