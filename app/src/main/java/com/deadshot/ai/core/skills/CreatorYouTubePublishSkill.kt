package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import android.content.Context
import com.deadshot.ai.core.workflow.BackgroundYouTubeUploadScheduler
import com.deadshot.ai.core.workflow.CreatorYouTubeJobState
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJobStore
import com.deadshot.ai.core.workflow.CreatorYouTubeVisibility
import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * Qwen-callable executor for an already owner-approved YouTube job.
 * Uploads/resumes the exact private MP4 only; visibility changes and community
 * mutations remain separate approval-bound operations.
 */
class CreatorYouTubePublishSkill(
    private val profile: ProfessionalSkillProfile,
    private val applicationContext: Context,
    private val jobs: CreatorYouTubePublishJobStore,
    private val projectsRootDirectory: File
) : ProofAwareDeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName
    override val actionKind: ActionKind = ActionKind.PUBLISH_CONTENT

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        val jobId = JOB_ID.find(task.instruction)?.groupValues?.get(1) ?: return null
        val reportedJobId = Regex("(?m)^Job: ([A-Za-z0-9._-]{4,64})$").find(output)
            ?.groupValues?.get(1) ?: return null
        if (jobId != reportedJobId || !output.contains("Visibility: PRIVATE")) return null
        val evidence = if (output.startsWith("[YOUTUBE PRIVATE UPLOAD QUEUED]")) {
            val workId = Regex("(?m)^WorkManager ID: ([0-9a-fA-F-]{36})$").find(output)
                ?.groupValues?.get(1) ?: return null
            "youtube-upload-work:$workId"
        } else if (output.startsWith("[YOUTUBE PRIVATE UPLOAD ALREADY COMPLETE]")) {
            val videoId = Regex("(?m)^YouTube Video ID: ([A-Za-z0-9_-]{8,64})$").find(output)
                ?.groupValues?.get(1) ?: return null
            "youtube-video:$videoId"
        } else return null
        return SkillExecutionProof(task.id, evidence, javaClass.name)
    }

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the YouTube private-upload executor." }
        require(task.instruction.length <= MAX_INPUT_CHARS) { "YouTube upload instruction is too large." }
        val jobId = JOB_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Provide JOB_ID: followed by an existing approved Creator YouTube job ID.")
        val job = jobs.get(jobId) ?: throw IllegalArgumentException("YouTube publish job was not found.")
        require(job.state in setOf(
            CreatorYouTubeJobState.APPROVED,
            CreatorYouTubeJobState.UPLOAD_PENDING,
            CreatorYouTubeJobState.UPLOADED_PRIVATE
        )) { "Only an approved, pending or already-uploaded private job can be executed." }
        require(job.visibility == CreatorYouTubeVisibility.PRIVATE) {
            "This tool only stages PRIVATE uploads. Public/unlisted visibility needs its own owner approval."
        }
        require(job.approval?.matches(job.videoSha256, job.metadataSha256, job.visibility) == true) {
            "A current owner approval matching the exact private video and metadata is required before upload."
        }
        if (job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE) {
            val videoId = job.youtubeVideoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{8,64}")) }
                ?: throw IllegalStateException("The private upload journal has no valid YouTube video ID.")
            return Result.success(
                buildString {
                    appendLine("[YOUTUBE PRIVATE UPLOAD ALREADY COMPLETE]")
                    appendLine("Job: $jobId")
                    appendLine("Visibility: PRIVATE")
                    appendLine("YouTube Video ID: $videoId")
                    append("No duplicate upload was queued.")
                }
            )
        }

        // Final exports live under projectsRootDirectory/preview-approvals/<project>/renders,
        // not under the timeline project's separate per-project working directory.
        val privateProjectsRoot = projectsRootDirectory.canonicalFile
        val video = File(job.videoPath).canonicalFile
        require(video.toPath().startsWith(privateProjectsRoot.toPath()) &&
            video != privateProjectsRoot && video.isFile && video.canRead()
        ) {
            "Approved MP4 must exist inside DEADSHOT's app-private Creator storage."
        }

        val workId = BackgroundYouTubeUploadScheduler.enqueue(applicationContext, jobId)
        Result.success(
            buildString {
                appendLine("[YOUTUBE PRIVATE UPLOAD QUEUED]")
                appendLine("Job: $jobId")
                appendLine("Project: ${job.projectId}")
                appendLine("Title: ${job.metadata.title}")
                appendLine("Visibility: PRIVATE")
                appendLine("WorkManager ID: $workId")
                appendLine("The encrypted job store holds the MP4/metadata digests and any server-confirmed resumable offset. Network interruptions can be retried without restarting already-confirmed bytes.")
                append("No public/unlisted transition, scheduling, comment reply or moderation action was performed.")
            }
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object {
        const val MAX_INPUT_CHARS = 1_000
        val JOB_ID = Regex("(?im)^JOB_ID:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
    }
}
