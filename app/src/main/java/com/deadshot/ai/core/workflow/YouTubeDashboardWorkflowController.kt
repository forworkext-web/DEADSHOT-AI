package com.deadshot.ai.core.workflow

/**
 * Testable action boundary shared by the YouTube Dashboard and its publish-job journal.
 * OAuth, exact owner approval and WorkManager scheduling remain host-owned callbacks.
 */
class YouTubeDashboardWorkflowController(
    private val jobs: CreatorYouTubePublishJobStore,
    private val isConnected: () -> Boolean,
    private val approvePrivateUpload: (String) -> Unit,
    private val enqueuePrivateUpload: (String) -> Unit,
    private val publishVisibilityAction: suspend (String, CreatorYouTubeVisibility) -> Unit
) {
    fun saveDraftMetadata(jobId: String, title: String, description: String): CreatorYouTubePublishJob {
        val job = jobs.get(jobId) ?: throw IllegalArgumentException("YouTube draft was not found.")
        require(job.state == CreatorYouTubeJobState.DRAFT) {
            "Only an unapproved YouTube draft can be edited."
        }
        val updated = job.metadata.copy(title = title.trim(), description = description.trim())
        return jobs.updateDraftMetadata(jobId, updated)
    }

    fun approveAndQueuePrivateUpload(
        jobId: String,
        title: String,
        description: String
    ): CreatorYouTubePublishJob {
        check(isConnected()) { "Connect YouTube before uploading." }
        val saved = saveDraftMetadata(jobId, title, description)
        require(saved.visibility == CreatorYouTubeVisibility.PRIVATE) {
            "The initial upload must remain PRIVATE."
        }
        // The caller invokes this method only from the explicit owner approval control.
        approvePrivateUpload(jobId)
        enqueuePrivateUpload(jobId)
        return jobs.get(jobId) ?: throw IllegalStateException("Approved YouTube job disappeared.")
    }

    suspend fun publishVisibility(jobId: String, visibility: CreatorYouTubeVisibility) {
        check(isConnected()) { "Connect YouTube before changing visibility." }
        require(visibility != CreatorYouTubeVisibility.PRIVATE) {
            "PRIVATE is the mandatory initial upload visibility; choose UNLISTED or PUBLIC after upload."
        }
        val job = jobs.get(jobId) ?: throw IllegalArgumentException("YouTube job was not found.")
        require(job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE && !job.youtubeVideoId.isNullOrBlank()) {
            "Visibility can only change after YouTube confirms a private upload."
        }
        publishVisibilityAction(jobId, visibility)
    }
}
