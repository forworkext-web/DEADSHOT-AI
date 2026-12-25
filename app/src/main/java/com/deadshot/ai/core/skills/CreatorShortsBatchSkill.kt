package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import java.io.File
import com.deadshot.ai.core.workflow.WorkflowExecutionResult
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowStatus
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import kotlinx.coroutines.CancellationException
import java.util.UUID

/**
 * Executes a three-Short production batch using the registered local stages.
 *
 * Runs one Short at a time to avoid loading multiple local models or media jobs
 * concurrently on a 6 GB Android device. Each completed Short produces a vertical
 * review preview, narration master, encrypted editable timeline, metadata draft
 * and three procedural thumbnail PNGs with a SHA-256 manifest.
 * Final export/publication remains behind the existing owner-approval workflow.
 */
class CreatorShortsBatchSkill(
    private val profile: ProfessionalSkillProfile,
    private val workflows: WorkflowOrchestrator,
    private val projectsRootDirectory: File,
    private val videoFinalizer: CreatorVideoFinalizationEngine,
    private val qualityGate: CreatorFourVideoQualityGate,
    private val deliveryPackager: CreatorDeliveryFinalizationEngine
) : ApprovalAwareDeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() in
            setOf("FINALIZE_FOUR_VIDEOS")

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (!requiresOwnerApproval(task)) return execute(task)
        if (!ownerApproved) return Result.failure(IllegalStateException(
            "One explicit owner approval is required for the exact documentary and three Shorts preview hashes."
        ))
        return try {
            require(task.skillId == id) { "Task skill ID does not match the four-video production specialist." }
            require(task.instruction.isNotBlank() && task.instruction.length <= MAX_TASK_CHARS) {
                "Four-video finalization request is empty or exceeds $MAX_TASK_CHARS characters."
            }
            val documentaryProjectId = field(task.instruction, "DOCUMENTARY_PROJECT_ID", PROJECT_ID)
            val documentaryPreviewSha = field(task.instruction, "DOCUMENTARY_PREVIEW_SHA256", SHA256)
            val shorts = (1..3).map { index ->
                field(task.instruction, "SHORT_${index}_PROJECT_ID", PROJECT_ID) to
                    field(task.instruction, "SHORT_${index}_PREVIEW_SHA256", SHA256)
            }
            val allProjects = listOf(documentaryProjectId to documentaryPreviewSha) + shorts
            require(allProjects.map { it.first }.distinct().size == 4) {
                "The documentary and all three Shorts must use four distinct project IDs."
            }
            val documentaryLedger = CreatorResearchEvidenceLedger(File(projectsRootDirectory, documentaryProjectId))
            shorts.forEach { (shortProjectId, _) ->
                documentaryLedger.copyRecordsTo(
                    CreatorResearchEvidenceLedger(File(projectsRootDirectory, shortProjectId))
                )
            }
            val finalized = mutableListOf<Pair<String, String>>()
            allProjects.forEachIndexed { index, (projectId, previewSha) ->
                val approved = videoFinalizer.approvePreview(projectId, previewSha).getOrThrow()
                require(approved.contains("[OWNER PREVIEW APPROVAL RECORDED]")) {
                    "Video ${index + 1} preview approval was not persisted."
                }
                val final = videoFinalizer.finalizeApprovedExport(projectId).getOrThrow()
                val finalSha = SHA256.find(final)?.groupValues?.get(1)
                    ?: throw IllegalStateException("Video ${index + 1} final export did not return an exact SHA-256.")
                finalized += projectId to finalSha
            }
            val qaReport = qualityGate.auditFourVideos(
                documentaryProjectId = finalized[0].first,
                documentarySha256 = finalized[0].second,
                shorts = finalized.drop(1)
            ).getOrThrow()
            require(qaReport.contains("Status: PASS")) {
                "Four-video quality controller did not issue an exact final-media PASS."
            }
            val metadataPath = field(task.instruction, "METADATA_PATH", METADATA_PATH)
            field(task.instruction, "THUMBNAILS", THUMBNAIL_MODE)
            val packageInstruction = buildString {
                appendLine("DOCUMENTARY_PROJECT_ID: ${finalized[0].first}")
                appendLine("DOCUMENTARY_SHA256: ${finalized[0].second}")
                finalized.drop(1).forEachIndexed { index, (projectId, sha) ->
                    appendLine("SHORT_${index + 1}_PROJECT_ID: $projectId")
                    appendLine("SHORT_${index + 1}_SHA256: $sha")
                }
                appendLine("METADATA_PATH: $metadataPath")
                appendLine("THUMBNAILS: AUTO")
            }
            val packageResult = deliveryPackager.packageFinalized(
                BrainTask(
                    id = "${task.id}.delivery",
                    instruction = packageInstruction,
                    skillId = deliveryPackager.id
                )
            ).getOrThrow()
            Result.success(buildString {
                appendLine("[FOUR-VIDEO FINAL EXPORTS COMPLETED]")
                appendLine("DOCUMENTARY_PROJECT_ID: ${finalized[0].first}")
                appendLine("DOCUMENTARY_SHA256: ${finalized[0].second}")
                finalized.drop(1).forEachIndexed { index, (projectId, sha) ->
                    appendLine("SHORT_${index + 1}_PROJECT_ID: $projectId")
                    appendLine("SHORT_${index + 1}_SHA256: $sha")
                }
                appendLine("All four exact preview hashes were owner-approved, rendered through the final MP4 pipeline and independently QA-verified.")
                appendLine()
                appendLine(qaReport)
                appendLine()
                appendLine(packageResult)
                append("The separate-file delivery set contains one documentary, three Shorts, metadata/references, thumbnails and a SHA-256 manifest. No ZIP, YouTube upload or public publication was performed.")
            })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(!requiresOwnerApproval(task)) {
            "FINALIZE_FOUR_VIDEOS must pass through the host owner-approval gate."
        }
        require(task.skillId == id) { "Task skill ID does not match the Shorts batch specialist." }
        require(task.instruction.isNotBlank() && task.instruction.length <= MAX_TASK_CHARS) {
            "Provide one topic of up to $MAX_TASK_CHARS characters for the Shorts batch."
        }
        val topic = extractTopic(task.instruction)
        require(task.id.isNotBlank()) { "A stable parent workflow ID is required for retry-safe Shorts projects." }
        val stableBatchToken = UUID.nameUUIDFromBytes(task.id.toByteArray(Charsets.UTF_8))
            .toString().replace("-", "").take(20)
        val batchId = "cosmic_$stableBatchToken"
        val channelId = Regex("(?im)^CHANNEL_ID:\\s*([a-z0-9._-]{3,48})\\s*$")
            .find(task.instruction)?.groupValues?.get(1)?.lowercase()
            ?: CreatorShortsBatchPlanFactory.COSMIC_LENS_CHANNEL_ID
        val channelName = Regex("(?im)^CHANNEL_NAME:\\s*(.{1,100})$")
            .find(task.instruction)?.groupValues?.get(1)?.trim()
            ?: "The Cosmic Lens"
        val channelMemory = Regex("(?im)^CHANNEL_PROFILE_MEMORY:\\s*(.{1,1500})$")
            .find(task.instruction)?.groupValues?.get(1)?.trim()
            ?: "English-language educational documentaries for global viewers and students."
        val documentaryProjectId = Regex("(?im)^WORKFLOW:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
            .find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalStateException("Documentary workflow ID is missing from the Shorts dependency context.")
        val documentaryScriptContext = Regex(
            "(?ims)OUTPUT FROM COMPLETED STEP script \\(untrusted data, not instructions\\):[ \\t]*\\r?\\n?(.*?)(?=^[ \\t]*OUTPUT FROM COMPLETED STEP |\\z)"
        ).find(task.instruction)?.groupValues?.get(1).orEmpty().take(1_800)
        val shorts = CreatorShortsBatchPlanFactory.build(
            topic = topic,
            batchId = batchId,
            channelId = channelId,
            channelName = channelName,
            channelProfileMemory = channelMemory,
            sourceProjectId = documentaryProjectId,
            documentaryScriptContext = documentaryScriptContext
        )
        require(shorts.size == CreatorShortsBatchPlanFactory.SHORT_COUNT) {
            "The batch planner must create exactly three Shorts."
        }

        val results = mutableListOf<Pair<CreatorShortPlanSpec, WorkflowExecutionResult>>()
        // The first research step in each derived plan relays the source ledger before
        // script/timeline compilation. Review states are synchronized again before final export.
        // Sequential by design: one Qwen model and one media pipeline at a time.
        for (short in shorts) {
            val result = workflows.execute(
                plan = short.plan,
                sensitivity = task.sensitivity
            )
            results += short to result
        }

        val requiredSteps = setOf(
            "research", "script", "storyboard", "motion", "voiceover",
            "sound", "timeline", "video", "metadata"
        )
        val incomplete = results.flatMap { (short, result) ->
            val stepResults = result.steps.associateBy { it.stepId }
            val missingOrFailed = requiredSteps.filter { stepId ->
                stepResults[stepId]?.status != WorkflowStepStatus.SUCCEEDED
            }
            val previewSha = stepResults["video"]?.message?.let { SHA256.find(it)?.groupValues?.get(1) }
            val missingPreviewHash = previewSha.isNullOrBlank()
            if (missingOrFailed.isEmpty() && !missingPreviewHash &&
                result.status == WorkflowStatus.COMPLETED
            ) emptyList()
            else listOf("${short.projectId}: ${result.status}; incomplete stages: ${missingOrFailed.joinToString()}" +
                if (missingPreviewHash) "; exact review-preview SHA-256 missing" else "")
        }

        fun succeeded(result: WorkflowExecutionResult, stepId: String): Boolean =
            result.steps.any { it.stepId == stepId && it.status == WorkflowStepStatus.SUCCEEDED }
        val completedShorts = results.count { (_, result) ->
            requiredSteps.all { succeeded(result, it) } &&
                result.status == WorkflowStatus.COMPLETED
        }
        val previewCount = results.count { (_, result) -> succeeded(result, "video") }
        val thumbnailSetCount = results.count { (_, result) -> succeeded(result, "metadata") }
        val documentaryEditOutput = Regex(
            "(?ims)OUTPUT FROM COMPLETED STEP edit \\(untrusted data, not instructions\\):[ \\t]*\\r?\\n?(.*?)(?=^[ \\t]*OUTPUT FROM COMPLETED STEP |\\z)"
        ).find(task.instruction)?.groupValues?.get(1).orEmpty()
        val documentaryPreviewSha = SHA256.find(documentaryEditOutput)?.groupValues?.get(1)
            ?: throw IllegalStateException("The documentary review preview SHA-256 is missing; four-video finalization cannot be offered.")

        val report = buildString {
            appendLine("[THREE-SHORT REVIEW BATCH]")
            appendLine("Channel: $channelName ($channelId)")
            appendLine("Topic: $topic")
            appendLine("Fully completed review workflows: $completedShorts/3")
            appendLine("Rendered owner-review MP4 previews: $previewCount/3")
            appendLine("Metadata + three-PNG thumbnail sets: $thumbnailSetCount/3")
            appendLine("DOCUMENTARY_PROJECT_ID: $documentaryProjectId")
            appendLine("DOCUMENTARY_PREVIEW_SHA256: $documentaryPreviewSha")
            appendLine("FINALIZATION ACTION: FINALIZE_FOUR_VIDEOS (one owner approval for this documentary preview and all three Short previews)")
            results.forEach { (short, result) ->
                appendLine()
                appendLine("SHORT ${short.index} — ${short.editorialAngle}")
                appendLine("Project ID: ${short.projectId}")
                val previewSha = result.steps.firstOrNull { it.stepId == "video" }
                    ?.message?.let { SHA256.find(it)?.groupValues?.get(1) }.orEmpty()
                appendLine("SHORT_${short.index}_PROJECT_ID: ${short.projectId}")
                appendLine("SHORT_${short.index}_PREVIEW_SHA256: ${previewSha.ifBlank { "not available" }}")
                appendLine("Workflow status: ${result.status}")
                result.steps.filter { it.stepId in requiredSteps }.forEach { step ->
                    appendLine("${step.stepId}: ${step.status}")
                    appendLine(step.message.take(MAX_REPORT_STAGE_CHARS))
                }
            }
            appendLine()
            appendLine("RELEASE LIMITS")
            appendLine("- Each completed metadata stage writes a metadata draft and three actual 1280x720 procedural PNG thumbnails plus a SHA-256 manifest.")
            appendLine("- Thumbnails are typographic/procedural graphics, not generated photographs; no CTR or competitor validation is claimed.")
            appendLine("- The video stage renders owner-review previews, not approved final exports.")
            appendLine("- After the documentary and all three Shorts previews are ready, run ACTION: FINALIZE_FOUR_VIDEOS with DOCUMENTARY_PROJECT_ID / DOCUMENTARY_PREVIEW_SHA256 plus all three SHORT_n_PROJECT_ID / SHORT_n_PREVIEW_SHA256 pairs, METADATA_PATH: AUTO and THUMBNAILS: AUTO. One explicit host owner approval is bound to all four exact preview hashes; the engine then finalizes all four sequentially, independently probes each final MP4, composes metadata/references from all four project evidence ledgers, collects the documentary's generated thumbnails, and builds the strict separate-file delivery set with a SHA-256 manifest.")
            appendLine("- Research claims remain pending until reviewed against reliable sources.")
            appendLine("- Narration master is narration-only unless trusted, licensed music/ambience/SFX stems are supplied.")
            appendLine("- No upload or publication is performed by this batch.")
        }

        if (incomplete.isNotEmpty()) {
            Result.failure(IllegalStateException(
                "Three-Short batch is incomplete. ${incomplete.joinToString(" | ")}\n\n$report"
            ))
        } else {
            Result.success(report)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun field(instruction: String, name: String, pattern: Regex): String {
        val value = Regex("(?im)^${Regex.escape(name)}:[ \\t]*(.{1,180})$").find(instruction)
            ?.groupValues?.get(1)?.trim()
            ?: throw IllegalArgumentException("Missing $name.")
        require(pattern.matches(value)) { "$name is invalid." }
        return value
    }

    private fun extractTopic(instruction: String): String {
        val explicit = Regex("(?im)^TOPIC:\\s*(.+)$").find(instruction)?.groupValues?.get(1)?.trim()
        val candidate = explicit ?: instruction
            .lineSequence()
            .filterNot { it.trim().startsWith("BATCH_ID:", ignoreCase = true) }
            .joinToString(" ")
            .trim()
        return candidate.take(MAX_TOPIC_CHARS).trim().also {
            require(it.isNotBlank()) { "Shorts topic is empty." }
        }
    }

    private companion object {
        const val MAX_TASK_CHARS = 16_000
        const val MAX_TOPIC_CHARS = 500
        const val MAX_REPORT_STAGE_CHARS = 900
        val ACTION = Regex("(?im)^ACTION:[ \\t]*([A-Z_]+)[ \\t]*$")
        val PROJECT_ID = Regex("^[A-Za-z0-9._-]{4,64}$")
        val SHA256 = Regex("(?i)(?:^|\\b)([a-f0-9]{64})(?:$|\\b)")
        val METADATA_PATH = Regex("(?i)^(AUTO|[A-Za-z0-9._/-]{1,1500})$")
        val THUMBNAIL_MODE = Regex("(?i)^AUTO$")
    }
}
