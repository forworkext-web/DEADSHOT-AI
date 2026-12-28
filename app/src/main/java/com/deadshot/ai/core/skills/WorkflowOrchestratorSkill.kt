package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowStatus
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Qwen-callable bridge to the registered dependency-aware workflow engine.
 *
 * The model supplies a bounded format/topic/channel brief. The host builds a
 * deterministic plan, validates every required adapter, and executes only the
 * skills already registered in the Android runtime. It cannot approve external
 * or destructive operations.
 */
class WorkflowOrchestratorSkill(
    private val profile: ProfessionalSkillProfile,
    private val workflows: WorkflowOrchestrator
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the workflow orchestrator." }
        require(task.instruction.isNotBlank() && task.instruction.length <= MAX_INPUT_CHARS) {
            "Provide a bounded workflow brief with FORMAT and TOPIC fields."
        }

        val format = readField(task.instruction, "FORMAT")
            ?.let(::normalizeFormat)
            ?: DEFAULT_FORMAT
        require(format in SUPPORTED_FORMATS) {
            "Unsupported workflow format. Use YouTube Documentary, YouTube Shorts or Research & Script. Three YouTube Shorts uses the dedicated batch tool."
        }
        val topic = readField(task.instruction, "TOPIC")
            ?.trim()
            ?.take(MAX_TOPIC_CHARS)
            ?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("A separate TOPIC: line is required.")
        val channelId = readField(task.instruction, "CHANNEL_ID") ?: DEFAULT_CHANNEL_ID
        val channelName = readField(task.instruction, "CHANNEL_NAME") ?: DEFAULT_CHANNEL_NAME
        val channelMemory = readField(task.instruction, "CHANNEL_PROFILE_MEMORY") ?: DEFAULT_CHANNEL_MEMORY

        val stableToken = UUID.nameUUIDFromBytes(task.id.toByteArray(Charsets.UTF_8))
            .toString().replace("-", "").take(24)
        val workflowId = "brain_$stableToken"
        val plan = CreatorWorkflowPlanFactory.create(workflowId, format, topic)
            .let { CreatorWorkflowPlanFactory.attachOwnerSelectedTopic(it, topic) }
            .let {
                CreatorWorkflowPlanFactory.attachChannelProfile(
                    it, channelId, channelName, channelMemory
                )
            }

        val missing = CreatorWorkflowPlanFactory.missingRequiredSkillIds(format, plan)
        require(missing.isEmpty()) {
            "Workflow is missing required specialist steps: ${missing.joinToString()}"
        }

        val result = workflows.execute(plan, sensitivity = task.sensitivity)
        val report = buildString {
            appendLine("[DEADSHOT WORKFLOW EXECUTION]")
            appendLine("WORKFLOW_ID: ${result.workflowId}")
            appendLine("FORMAT: $format")
            appendLine("TOPIC: $topic")
            appendLine("WORKFLOW_STATUS: ${result.status}")
            appendLine(result.summary())
            result.steps.forEach { step ->
                appendLine()
                appendLine("${step.stepId} · ${step.skillId} · ${step.status}")
                appendLine(step.message.take(MAX_STAGE_REPORT_CHARS))
            }
            appendLine()
            appendLine("Only registered local adapters were invoked. Text-only stages are not media renders; blocked or pending stages are not claimed as complete.")
        }.take(MAX_REPORT_CHARS)

        when (result.status) {
            WorkflowStatus.COMPLETED,
            WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS,
            WorkflowStatus.COMPLETED_WITH_LIMITATIONS -> Result.success(report)
            else -> Result.failure(IllegalStateException(report))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun readField(instruction: String, field: String): String? {
        val pattern = Regex("(?im)^${Regex.escape(field)}:\\s*(.{1,2000})$")
        return pattern.find(instruction)?.groupValues?.get(1)?.trim()?.takeIf(String::isNotBlank)
    }

    private fun normalizeFormat(value: String): String = when (value.trim().lowercase()) {
        "youtube documentary", "documentary" -> "YouTube Documentary"
        "youtube shorts", "shorts" -> "YouTube Shorts"
        "research & script", "research and script" -> "Research & Script"
        else -> value.trim()
    }

    private companion object {
        const val MAX_INPUT_CHARS = 4_000
        const val MAX_TOPIC_CHARS = 300
        const val MAX_STAGE_REPORT_CHARS = 500
        const val MAX_REPORT_CHARS = 10_000
        const val DEFAULT_FORMAT = "YouTube Documentary"
        const val DEFAULT_CHANNEL_ID = "deadshot_channel"
        const val DEFAULT_CHANNEL_NAME = "DEADSHOT Channel"
        const val DEFAULT_CHANNEL_MEMORY = "Use accurate, clear and source-conscious storytelling for the selected topic."
        val SUPPORTED_FORMATS = setOf("YouTube Documentary", "YouTube Shorts", "Research & Script")
    }
}
