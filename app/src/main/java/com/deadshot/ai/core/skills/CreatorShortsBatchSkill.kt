package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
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
    private val workflows: WorkflowOrchestrator
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> = try {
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
        val shorts = CreatorShortsBatchPlanFactory.build(topic, batchId, channelId, channelName, channelMemory)
        require(shorts.size == CreatorShortsBatchPlanFactory.SHORT_COUNT) {
            "The batch planner must create exactly three Shorts."
        }

        val results = mutableListOf<Pair<CreatorShortPlanSpec, WorkflowExecutionResult>>()
        // Sequential by design: one Qwen model and one media pipeline at a time.
        for (short in shorts) {
            val result = workflows.execute(
                plan = short.plan,
                sensitivity = task.sensitivity
            )
            results += short to result
        }

        val requiredSteps = setOf(
            "script", "storyboard", "motion", "voiceover",
            "sound", "timeline", "video", "metadata"
        )
        val incomplete = results.flatMap { (short, result) ->
            val stepResults = result.steps.associateBy { it.stepId }
            val missingOrFailed = requiredSteps.filter { stepId ->
                stepResults[stepId]?.status != WorkflowStepStatus.SUCCEEDED
            }
            if (missingOrFailed.isEmpty() &&
                result.status in setOf(
                    WorkflowStatus.COMPLETED,
                    WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS
                )
            ) emptyList()
            else listOf("${short.projectId}: ${result.status}; incomplete stages: ${missingOrFailed.joinToString()}")
        }

        fun succeeded(result: WorkflowExecutionResult, stepId: String): Boolean =
            result.steps.any { it.stepId == stepId && it.status == WorkflowStepStatus.SUCCEEDED }
        val completedShorts = results.count { (_, result) ->
            requiredSteps.all { succeeded(result, it) } &&
                result.status in setOf(WorkflowStatus.COMPLETED, WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS)
        }
        val previewCount = results.count { (_, result) -> succeeded(result, "video") }
        val thumbnailSetCount = results.count { (_, result) -> succeeded(result, "metadata") }

        val report = buildString {
            appendLine("[THREE-SHORT REVIEW BATCH]")
            appendLine("Channel: $channelName ($channelId)")
            appendLine("Topic: $topic")
            appendLine("Fully completed review workflows: $completedShorts/3")
            appendLine("Rendered owner-review MP4 previews: $previewCount/3")
            appendLine("Metadata + three-PNG thumbnail sets: $thumbnailSetCount/3")
            results.forEach { (short, result) ->
                appendLine()
                appendLine("SHORT ${short.index} — ${short.editorialAngle}")
                appendLine("Project ID: ${short.projectId}")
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
        const val MAX_TASK_CHARS = 4_000
        const val MAX_TOPIC_CHARS = 500
        const val MAX_REPORT_STAGE_CHARS = 900
    }
}
