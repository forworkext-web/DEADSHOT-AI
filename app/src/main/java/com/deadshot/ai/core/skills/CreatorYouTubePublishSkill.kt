package com.deadshot.ai.core.skills

import android.content.Context
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.BackgroundYouTubeUploadScheduler
import com.deadshot.ai.core.workflow.CreatorYouTubeJobState
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJob
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJobStore
import com.deadshot.ai.core.workflow.CreatorYouTubeVisibility
import java.io.File
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest

/**
 * Starts or reports the state of an already owner-approved YouTube private-upload job.
 * A queued WorkManager operation is NOT represented as a completed publication.
 */
class CreatorYouTubePublishSkill(
    private val profile: ProfessionalSkillProfile,
    private val applicationContext: Context,
    private val jobs: CreatorYouTubePublishJobStore,
    private val projectsRootDirectory: File
) : ApprovalAwareDeadshotSkill, ActionKindAwareDeadshotSkill, DeferredExecutionAwareSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName
    override val actionKind: ActionKind = ActionKind.PUBLISH_CONTENT

    override fun actionKindFor(task: BrainTask): ActionKind {
        val job = loadJob(task)
        return if (job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE) {
            ActionKind.READ_LOCAL_FILE
        } else {
            require(job.state in setOf(
                CreatorYouTubeJobState.APPROVED,
                CreatorYouTubeJobState.UPLOAD_PENDING
            )) { "Only an approved or pending private upload can be started." }
            ActionKind.PUBLISH_CONTENT
        }
    }

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        actionKindFor(task) == ActionKind.PUBLISH_CONTENT

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> = try {
        val job = loadJob(task)
        if (job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE) {
            val videoId = job.youtubeVideoId
                ?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{6,32}$")) }
                ?: throw IllegalStateException("The private upload record has no valid YouTube video ID.")
            Result.success(
                buildString {
                    appendLine("[YOUTUBE PRIVATE UPLOAD ALREADY COMPLETE]")
                    appendLine("Job: ${job.id}")
                    appendLine("YouTube video ID: $videoId")
                    appendLine("Visibility: PRIVATE")
                    append("This is the app's previously server-confirmed private-upload record; no new upload was started.")
                }
            )
        } else {
            require(ownerApproved) {
                "Fresh owner approval is required to enqueue the YouTube private-upload action."
            }
            require(job.state in setOf(
                CreatorYouTubeJobState.APPROVED,
                CreatorYouTubeJobState.UPLOAD_PENDING
            )) { "Only an approved or pending private job can be executed." }
            require(job.visibility == CreatorYouTubeVisibility.PRIVATE) {
                "This tool only stages PRIVATE uploads. Public/unlisted visibility needs its own owner approval."
            }
            val approval = job.approval
                ?: throw IllegalArgumentException("A stored owner approval is required before upload.")
            require(approval.matches(job.videoSha256, job.metadataSha256, job.visibility)) {
                "The stored upload approval has expired or no longer matches the exact private media and metadata."
            }

            // Final exports live under projectsRootDirectory/preview-approvals/<project>/renders.
            val privateProjectsRoot = projectsRootDirectory.canonicalFile
            val video = File(job.videoPath).canonicalFile
            require(video.toPath().startsWith(privateProjectsRoot.toPath()) &&
                video != privateProjectsRoot && video.isFile && video.canRead()
            ) {
                "Approved MP4 must exist inside DEADSHOT's app-private Creator storage."
            }

            val workId = BackgroundYouTubeUploadScheduler.enqueue(applicationContext, job.id)
            Result.success(
                buildString {
                    appendLine("[YOUTUBE PRIVATE UPLOAD QUEUED]")
                    appendLine("Job: ${job.id}")
                    appendLine("Project: ${job.projectId}")
                    appendLine("Title: ${job.metadata.title}")
                    appendLine("Visibility: PRIVATE")
                    appendLine("WorkManager ID: $workId")
                    appendLine("The encrypted job store retains media/metadata digests and server-confirmed resumable offsets.")
                    append("QUEUED ONLY: the YouTube upload has not yet been confirmed complete. Check the Creator job status before reporting publication.")
                }
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    override fun isDeferredExecution(task: BrainTask, output: String): Boolean =
        output.startsWith("[YOUTUBE PRIVATE UPLOAD QUEUED]") &&
            output.contains("QUEUED ONLY:") &&
            output.contains("WorkManager ID:")

    private fun loadJob(task: BrainTask): CreatorYouTubePublishJob {
        require(task.skillId == id) { "Task skill ID does not match the YouTube private-upload executor." }
        require(task.instruction.length <= MAX_INPUT_CHARS) { "YouTube upload instruction is too large." }
        val jobId = JOB_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Provide JOB_ID: followed by an existing approved Creator YouTube job ID.")
        return jobs.get(jobId) ?: throw IllegalArgumentException("YouTube publish job was not found.")
    }

    private companion object {
        const val MAX_INPUT_CHARS = 1_000
        val JOB_ID = Regex("(?im)^JOB_ID:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
    }
}
