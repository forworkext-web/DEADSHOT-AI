package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.AndroidKeystoreMediaWorkerConfig
import com.deadshot.ai.core.media.HmacMediaWorkerRequestSigner
import com.deadshot.ai.core.media.MediaWorkerGateway
import java.io.File
import org.json.JSONObject

/** Backend-only bridge. Project-relative files are confined to the private creator workspace. */
class MediaWorkerSkill(
    private val config: AndroidKeystoreMediaWorkerConfig,
    private val projectsRoot: File
) : DescribedDeadshotSkill, ReadinessAwareDeadshotSkill, ApprovalAwareDeadshotSkill {
    override val id = "media_worker"
    override val displayName = "Media Processing Worker"
    override val description = "Submit owner-approved media to the isolated Toucan/OTIO, FFmpeg, Blender, Natron, RNNoise, OpenImageIO, VMAF, Tesseract and subtitle worker; poll jobs and retrieve artifacts."
    override val executionReadiness: String
        get() = if (config.endpoint() != null && config.secret().size >= 32 && config.tlsPinSha256()?.length == 64) "configured" else "awaiting secure worker enrollment"

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() == "SUBMIT"

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (requiresOwnerApproval(task) && !ownerApproved) {
            return Result.failure(IllegalStateException("Explicit owner approval is required before project media is uploaded to the remote worker."))
        }
        return executeInternal(task, ownerApproved)
    }

    private fun gateway(): MediaWorkerGateway {
        val endpoint = config.endpoint() ?: throw IllegalStateException("Media worker is not enrolled. Configure its HTTPS endpoint and per-install HMAC key first.")
        return MediaWorkerGateway(endpoint, HmacMediaWorkerRequestSigner(config), tlsPinSha256 = config.tlsPinSha256())
    }

    override suspend fun execute(task: BrainTask): Result<String> = executeInternal(task, false)

    private suspend fun executeInternal(task: BrainTask, ownerApproved: Boolean): Result<String> = runCatching {
        require(task.skillId == id) { "Task skill ID mismatch." }
        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase()
            ?: throw IllegalArgumentException("ACTION must be SUBMIT, STATUS or DOWNLOAD.")
        when (action) {
            "SUBMIT" -> {
                require(ownerApproved) { "Remote media upload requires host owner approval." }
                val operation = OPERATION.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("OPERATION is required.")
                val relative = FILE.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("PROJECT_FILE relative path is required.")
                val file = File(projectsRoot, relative).canonicalFile
                require(file.toPath().startsWith(projectsRoot.canonicalFile.toPath()) && file.isFile) {
                    "Project file is missing or outside the private creator workspace."
                }
                val options = OPTIONS.find(task.instruction)?.groupValues?.get(1) ?: "{}"
                JSONObject(options)
                val job = gateway().submit(operation, file, options).getOrThrow()
                "MEDIA_JOB_QUEUED\nJOB_ID: ${job.jobId}\nTASK_ID: ${job.taskId}\nSTATUS: ${job.status}"
            }
            "DOWNLOAD" -> {
                val id = TASK_ID.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("TASK_ID is required.")
                val artifact = ARTIFACT.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("ARTIFACT_NAME is required.")
                val relative = OUTPUT.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("OUTPUT_FILE relative path is required.")
                val destination = File(projectsRoot, relative).canonicalFile
                require(destination.toPath().startsWith(projectsRoot.canonicalFile.toPath())) {
                    "Output file must remain inside the private creator workspace."
                }
                val downloaded = gateway().downloadArtifact(id, artifact, destination).getOrThrow()
                "MEDIA_ARTIFACT_DOWNLOADED\nFILE: " + downloaded.relativeTo(projectsRoot.canonicalFile).path + "\nBYTES: " + downloaded.length()
            }
            "STATUS" -> {
                val id = TASK_ID.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("TASK_ID is required.")
                val status = gateway().status(id).getOrThrow()
                "MEDIA_JOB_STATUS\nTASK_ID: ${status.taskId}\nSTATE: ${status.state}\nRESULT: ${status.resultJson}\nERROR: ${status.error.orEmpty()}"
            }
            else -> throw IllegalArgumentException("Unsupported media worker action.")
        }
    }

    private companion object {
        val ACTION = Regex("(?im)^ACTION:\\s*(SUBMIT|STATUS|DOWNLOAD)\\s*$")
        val ARTIFACT = Regex("(?im)^ARTIFACT_NAME:\\s*([A-Za-z0-9_.-]{1,160})\\s*$")
        val OUTPUT = Regex("(?im)^OUTPUT_FILE:\\s*([A-Za-z0-9_./-]{1,240})\\s*$")
        val OPERATION = Regex("(?im)^OPERATION:\\s*([a-z_]+)\\s*$")
        val FILE = Regex("(?im)^PROJECT_FILE:\\s*([A-Za-z0-9_./-]{1,240})\\s*$")
        val TASK_ID = Regex("(?im)^TASK_ID:\\s*([A-Za-z0-9_-]{1,80})\\s*$")
        val OPTIONS = Regex("(?im)^OPTIONS_JSON:\\s*(\\{[^\\r\\n]{0,4000}\\})\\s*$")
    }
}
