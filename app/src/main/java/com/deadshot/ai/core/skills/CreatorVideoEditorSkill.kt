package com.deadshot.ai.core.skills

import com.deadshot.ai.core.media.CreatorNarrationManifestLoader
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorMp4PreviewPipeline
import com.deadshot.ai.core.media.CreatorVerifiedExportCoordinator
import com.deadshot.ai.core.media.CreatorPreviewApproval
import com.deadshot.ai.core.media.CreatorPreviewApprovalStore
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorSoundtrackManifestLoader
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.media.CreatorTimelineTrustContext
import com.deadshot.ai.core.media.CreatorTimelineValidator
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.media.CreatorAndroidAssetFrameProvider
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.security.MessageDigest
import java.io.File

/**
 * Real local video-editor adapter. It renders a 960p H.264/AAC review MP4
 * from the saved procedural timeline and verified narration/soundtrack master.
 * It never clears claims/rights or performs final export/publication.
 */
class CreatorVideoEditorSkill(
    private val profile: ProfessionalSkillProfile,
    private val projectsRootDirectory: File,
    private val timelineStore: CreatorTimelineProjectStore,
    private val previewArtifactStore: CreatorPreviewArtifactStore,
    private val approvalStore: CreatorPreviewApprovalStore,
    private val previewPipeline: CreatorMp4PreviewPipeline = CreatorMp4PreviewPipeline(),
    private val verifiedExportCoordinator: CreatorVerifiedExportCoordinator = CreatorVerifiedExportCoordinator()
) : ApprovalAwareDeadshotSkill, CreatorVideoFinalizationEngine,
    ActionKindAwareDeadshotSkill, ProofAwareDeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun approvePreview(projectId: String, previewSha256: String): Result<String> =
        executeWithOwnerApproval(
            BrainTask(
                id = "four-video.approve.$projectId",
                instruction = "WORKFLOW: $projectId\nACTION: APPROVE_PREVIEW\nPREVIEW_SHA256: $previewSha256",
                skillId = id
            ),
            ownerApproved = true
        )

    override suspend fun finalizeApprovedExport(projectId: String): Result<String> =
        executeWithOwnerApproval(
            BrainTask(
                id = "four-video.final.$projectId",
                instruction = "WORKFLOW: $projectId\nACTION: FINAL_EXPORT",
                skillId = id
            ),
            ownerApproved = true
        )

    override fun actionKindFor(task: BrainTask): ActionKind {
        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase()
            ?: return ActionKind.CREATE_LOCAL_DRAFT
        return when (action) {
            "APPROVE_PREVIEW", "FINAL_EXPORT" -> ActionKind.UNKNOWN
            else -> ActionKind.CREATE_LOCAL_DRAFT
        }
    }

    /**
     * Approval/export are state transitions, not successful merely because a save/render
     * call returned. Re-read the encrypted approval/final manifests and hash the artifacts.
     */
    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() ?: return null
        if (action !in setOf("APPROVE_PREVIEW", "FINAL_EXPORT")) return null
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1) ?: return null
        val project = timelineStore.load(projectId) ?: return null
        val timelineHash = sha256(com.deadshot.ai.core.media.CreatorTimelineProjectCodec.encode(project))
        if (action == "APPROVE_PREVIEW") {
            if (!output.startsWith("[OWNER PREVIEW APPROVAL RECORDED]")) return null
            val approval = approvalStore.load(projectId) ?: return null
            val preview = previewArtifactStore.load(projectId, timelineHash) ?: return null
            if (!approval.ownerConfirmed ||
                !approval.timelineSha256.equals(timelineHash, true) ||
                !approval.previewSha256.equals(preview.sha256, true)
            ) return null
            val digest = proofDigest(task.id, projectId, timelineHash, approval.previewSha256)
            return SkillExecutionProof(task.id, "creator-approval:$digest", javaClass.name)
        }

        if (!output.startsWith("[INDEPENDENTLY QA-VERIFIED 2K FINAL EXPORT SAVED]")) return null
        val approval = approvalStore.load(projectId) ?: return null
        if (!approval.ownerConfirmed || !approval.timelineSha256.equals(timelineHash, true)) return null
        val preview = previewArtifactStore.load(projectId, timelineHash) ?: return null
        if (!approval.previewSha256.equals(preview.sha256, true)) return null
        val final = previewArtifactStore.loadFinal(projectId, timelineHash, preview.sha256) ?: return null
        val reportedPath = Regex("(?im)^Output:[ \\t]*(.+)$")
            .find(output)?.groupValues?.get(1)?.trim() ?: return null
        val reportedSha = Regex("(?im)^SHA-256:[ \\t]*([a-f0-9]{64})[ \\t]*$")
            .find(output)?.groupValues?.get(1) ?: return null
        if (File(reportedPath).canonicalFile != final.file.canonicalFile ||
            !reportedSha.equals(final.sha256, true)
        ) return null
        val digest = proofDigest(
            task.id, projectId, timelineHash, preview.sha256, final.sha256,
            final.width.toString(), final.height.toString(), final.durationMillis.toString()
        )
        return SkillExecutionProof(task.id, "creator-final-export:$digest", javaClass.name)
    }

    private fun proofDigest(vararg values: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(values.joinToString("\\u0000").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() in setOf("APPROVE_PREVIEW", "FINAL_EXPORT")

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (!requiresOwnerApproval(task)) return execute(task)
        if (!ownerApproved) return Result.failure(IllegalStateException("Owner approval is required for this exact export action."))
        return try {
            require(task.skillId == id) { "Task skill ID does not match the video-editor specialist." }
            val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("Creator workflow ID is missing from the video-editor task.")
            when (ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase()) {
                "APPROVE_PREVIEW" -> approveCurrentPreview(
                    projectId,
                    PREVIEW_SHA256.find(task.instruction)?.groupValues?.get(1)
                        ?: throw IllegalArgumentException("PREVIEW_SHA256 must bind approval to the exact rendered preview.")
                )
                "FINAL_EXPORT" -> exportApprovedFinal(projectId)
                else -> Result.failure(IllegalArgumentException("Unsupported owner-approved video-editor action."))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(!requiresOwnerApproval(task)) { "This video-editor action must pass through the host owner-approval gate." }
        require(task.skillId == id) { "Task skill ID does not match the video-editor specialist." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Creator workflow ID is missing from the video-editor task.")
        val project = timelineStore.load(projectId)
            ?: throw IllegalStateException("The editable Creator timeline has not been saved.")
        val narration = CreatorNarrationManifestLoader.loadLatest(projectsRootDirectory, projectId)
            ?: throw IllegalStateException("A hash-verified offline narration manifest is required before editing.")
        require(narration.narratorProfileId == project.primaryNarratorId) {
            "Narration voice identity differs from the saved timeline's primary narrator."
        }
        val verifiedMaster = CreatorSoundtrackManifestLoader.loadVerifiedMasterTrack(projectsRootDirectory, projectId)
        val audioTracks = verifiedMaster?.let(::listOf) ?: narration.chunks
        val trust = CreatorTimelineTrustContext()
        val validation = CreatorTimelineValidator.validate(project, trust)
        require(validation.mayRenderPreview) {
            "Video preview is blocked: " + validation.blockers.joinToString { "${it.code}: ${it.message}" }
        }
        val previewsDirectory = File(projectsRootDirectory, "preview-approvals/$projectId/previews")
        if (!previewsDirectory.exists() && !previewsDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the app-private review preview directory.")
        }
        val destination = File(previewsDirectory, "review-preview.mp4")
        val assetLibrary = CreatorTrustedAssetLibrary(File(projectsRootDirectory, "$projectId/assets"))
        val assetFrameProvider = CreatorAndroidAssetFrameProvider(assetLibrary)
        val artifact = try {
            previewPipeline.renderPreview(
                project = project,
                trust = trust,
                audioTracks = audioTracks,
                destination = destination,
                assetFrameProvider = assetFrameProvider
            )
        } finally {
            assetFrameProvider.close()
        }
        val saved = previewArtifactStore.save(artifact)
        Result.success(
            buildString {
                appendLine("[REAL LOCAL REVIEW MP4 GENERATED]")
                appendLine("Project: $projectId")
                appendLine("Output: ${saved.file.absolutePath}")
                appendLine("Media: ${saved.width}x${saved.height} H.264 + AAC stereo")
                appendLine("Duration: ${saved.durationMillis} ms")
                appendLine("File bytes: ${saved.file.length()}")
                appendLine("SHA-256: ${saved.sha256}")
                appendLine("Timeline SHA-256: ${saved.timelineSha256}")
                appendLine("Visual source: hash-verified imported video assets where selected, plus built-in procedural scenes.")
                appendLine(if (verifiedMaster != null) "Audio source: verified multi-track soundtrack master (narration + owner-reviewed optional stems)." else "Audio source: verified narration WAV chunks; no soundtrack manifest was supplied.")
                appendLine("Final export remains locked until the owner reviews this exact preview and all evidence/rights gates pass.")
                append("Preview metadata is encrypted and can be reloaded by the Preview/Export screen.")
            }
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }


    private fun approveCurrentPreview(projectId: String, expectedPreviewSha256: String): Result<String> {
        require(SHA256_PATTERN.matches(expectedPreviewSha256)) { "Expected preview SHA-256 is malformed." }
        val project = timelineStore.load(projectId)
            ?: throw IllegalStateException("The editable Creator timeline has not been saved.")
        val timelineHash = sha256(com.deadshot.ai.core.media.CreatorTimelineProjectCodec.encode(project))
        val preview = previewArtifactStore.load(projectId, timelineHash)
            ?: throw IllegalStateException("No unchanged review preview exists for the current timeline. Render a new preview first.")
        require(preview.sha256.equals(expectedPreviewSha256, true)) {
            "The current review preview does not match the exact SHA-256 supplied for owner approval."
        }
        val approval = approvalStore.save(CreatorPreviewApproval(
            projectId = projectId,
            timelineSha256 = timelineHash,
            previewFile = preview.file,
            previewSha256 = preview.sha256,
            ownerConfirmed = true,
            approvedAtEpochMs = System.currentTimeMillis()
        ))
        return Result.success(
            "[OWNER PREVIEW APPROVAL RECORDED]\nProject: $projectId\nTimeline SHA-256: $timelineHash\nPreview SHA-256: ${approval.previewSha256}\nThis approval applies only to this exact preview and timeline revision."
        )
    }

    private suspend fun exportApprovedFinal(projectId: String): Result<String> {
        val project = timelineStore.load(projectId)
            ?: throw IllegalStateException("The editable Creator timeline has not been saved.")
        val timelineHash = sha256(com.deadshot.ai.core.media.CreatorTimelineProjectCodec.encode(project))
        val approval = approvalStore.load(projectId)
            ?: throw IllegalStateException("No owner-approved preview receipt exists. Run ACTION: APPROVE_PREVIEW first.")
        require(approval.timelineSha256.equals(timelineHash, true)) {
            "Timeline changed after owner approval. Render and approve the new preview."
        }
        val preview = previewArtifactStore.load(projectId, timelineHash)
            ?: throw IllegalStateException("The approved preview is missing or has changed.")
        require(preview.sha256.equals(approval.previewSha256, true)) {
            "The current preview is not the exact owner-approved preview."
        }
        val narration = CreatorNarrationManifestLoader.loadLatest(projectsRootDirectory, projectId)
            ?: throw IllegalStateException("A hash-verified narration manifest is required for final export.")
        val assetLibrary = CreatorTrustedAssetLibrary(File(projectsRootDirectory, "$projectId/assets"))
        val trust = CreatorResearchEvidenceLedger(File(projectsRootDirectory, projectId))
            .timelineTrustContext(assetLibrary)
        val validation = CreatorTimelineValidator.validate(project, trust)
        require(validation.mayRenderFinal) {
            "Final export is blocked by evidence/rights/visual gates: " +
                (validation.blockers + validation.warnings).joinToString { "${it.code}: ${it.message}" }
        }
        val audioTracks = CreatorSoundtrackManifestLoader.loadVerifiedMasterTrack(projectsRootDirectory, projectId)
            ?.let(::listOf) ?: narration.chunks
        val renderDirectory = File(projectsRootDirectory, "$projectId/render").canonicalFile
        require(renderDirectory.toPath().startsWith(projectsRootDirectory.canonicalFile.toPath()))
        if (!renderDirectory.exists() && !renderDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private final-render directory.")
        }
        val destination = File(renderDirectory, "final-${timelineHash.take(12)}-${preview.sha256.take(12)}.mp4")
        val frameProvider = CreatorAndroidAssetFrameProvider(assetLibrary)
        val verified = try {
            verifiedExportCoordinator.exportAndInspect(
                project = project,
                trust = trust,
                audioTracks = audioTracks,
                approval = approval,
                destination = destination,
                assetFrameProvider = frameProvider
            )
        } finally {
            frameProvider.close()
        }
        val persisted = previewArtifactStore.saveFinal(
            projectId = projectId,
            timelineSha256 = timelineHash,
            previewSha256 = preview.sha256,
            qa = verified.qa
        )
        return Result.success(
            "[INDEPENDENTLY QA-VERIFIED 2K FINAL EXPORT SAVED]\nProject: $projectId\nOutput: ${persisted.file.absolutePath}\nDimensions: ${persisted.width}x${persisted.height}\nDuration: ${persisted.durationMillis} ms\nSHA-256: ${persisted.sha256}\nIndependent QA checks: ${persisted.qaChecks.joinToString()}\nOwner approval, evidence, asset rights and independent MP4 QA were all checked for this exact artifact."
        )
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        val ACTION = Regex("(?im)^ACTION:[ \\t]*([A-Z_]+)[ \\t]*$")
        val PREVIEW_SHA256 = Regex("(?im)^PREVIEW_SHA256:[ \\t]*([a-f0-9]{64})[ \\t]*$")
        val SHA256_PATTERN = Regex("^[a-f0-9]{64}$")
        val WORKFLOW_ID = Regex("(?m)^WORKFLOW:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
    }
}
