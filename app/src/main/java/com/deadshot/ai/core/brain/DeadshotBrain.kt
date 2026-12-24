package com.deadshot.ai.core.brain

import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.ProfessionalSkillProfile
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import kotlinx.coroutines.CancellationException

data class BrainCallableTool(
    val skillId: String,
    val name: String,
    val description: String,
    val readiness: String
)

/** Shared composition root for chat, skills and task orchestration. */
class DeadshotBrain(
    val skillRegistry: SkillRegistry = SkillRegistry(),
    val modelRouter: ModelRouter = ModelRouter(),
    val professionalSkillProfiles: List<ProfessionalSkillProfile> = ProfessionalSkillCatalog.all()
) {
    val taskOrchestrator: TaskOrchestrator = TaskOrchestrator(skillRegistry)

    /** Live tool inventory; unregistered catalogue entries are never advertised. */
    fun availableCallableTools(): List<BrainCallableTool> {
        val profiles = professionalSkillProfiles.associateBy { it.id }
        return skillRegistry.all().map { skill ->
            val profile = profiles[skill.id]
            BrainCallableTool(
                skillId = skill.id,
                name = skill.displayName,
                description = (profile?.mission ?: "Registered local DEADSHOT skill.")
                    .replace(Regex("\\s+"), " ").take(240),
                readiness = profile?.readiness?.name ?: "REGISTERED"
            )
        }
    }

    /** Qwen can invoke only registered local-draft tools; it cannot grant itself approval. */
    suspend fun executeSkillToolCall(
        skillId: String,
        instruction: String,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL
    ): BrainTaskResult {
        val taskId = "qwen-tool-${System.nanoTime()}"
        if (skillRegistry.find(skillId) == null) {
            return BrainTaskResult(taskId, TaskStatus.BLOCKED, "The requested skill is not registered.")
        }
        if (instruction.isBlank() || instruction.length > 12_000) {
            return BrainTaskResult(taskId, TaskStatus.BLOCKED, "Tool instruction is empty or exceeds the safe size limit.")
        }
        val profile = professionalSkillProfiles.firstOrNull { it.id == skillId }
        if (profile?.readiness == com.deadshot.ai.core.skills.SkillReadiness.SPECIFIED_ONLY ||
            profile?.readiness == com.deadshot.ai.core.skills.SkillReadiness.DISABLED
        ) {
            return BrainTaskResult(
                taskId, TaskStatus.BLOCKED,
                "This specialist is not enabled for execution. Its current readiness is ${profile.readiness.name}."
            )
        }
        // These integrations contact public external endpoints; personal content is not sent.
        if (skillId in setOf("github_repository_intelligence", "research_verification") &&
            sensitivity != DataSensitivity.PUBLIC
        ) {
            return BrainTaskResult(taskId, TaskStatus.BLOCKED, "This skill contacts a public external service and can only receive PUBLIC task data.")
        }
        return taskOrchestrator.execute(
            BrainTask(
                id = taskId,
                instruction = instruction,
                skillId = skillId,
                actionKind = ActionKind.CREATE_LOCAL_DRAFT,
                requiresApproval = false,
                sensitivity = sensitivity
            ),
            ownerApproved = false
        )
    }
    /** Plans and sequences registered backend skills; missing adapters fail closed. */
    val workflowOrchestrator = WorkflowOrchestrator(
        taskOrchestrator = taskOrchestrator,
        skillRegistry = skillRegistry,
        profiles = professionalSkillProfiles
    )

    fun health(): BrainHealth {
        val ids = modelRouter.configuredProviderIds()
        return BrainHealth(
            registeredSkills = skillRegistry.all().size,
            configuredModelProviders = ids,
            canGenerateModelResponses = modelRouter.hasReadyProvider(),
            localModelReady = modelRouter.hasReadyLocalProvider(),
            optionalOnlineModelReady = modelRouter.hasReadyOnlineProvider(),
            callableTools = availableCallableTools()
        )
    }

    /**
     * Tries eligible providers in preference order. Fallback may use only providers already
     * permitted by the request's data-sensitivity policy.
     */
    suspend fun generate(request: ModelRequest): Result<ModelResponse> =
        generateInternal(request, allowToolCalls = true)

    /** Specialist adapters call this path to avoid recursive tool dispatch. */
    suspend fun generateTextOnly(request: ModelRequest): Result<ModelResponse> =
        generateInternal(request, allowToolCalls = false)

    private suspend fun generateInternal(
        request: ModelRequest,
        allowToolCalls: Boolean
    ): Result<ModelResponse> {
        val candidates = modelRouter.candidates(request)
        if (candidates.isEmpty()) {
            val unavailable = modelRouter.route(request) as? ModelRouteResult.Unavailable
            return Result.failure(IllegalStateException(
                unavailable?.reason ?: "No provider is permitted to process this request."
            ))
        }

        var lastFailure: Exception? = null
        val failures = mutableListOf<String>()
        for (provider in candidates) {
            try {
                val response = provider.generate(request).getOrThrow()
                require(response.text.isNotBlank()) { "The model returned an empty response." }
                require(response.providerId == provider.id) {
                    "The model provider returned an unexpected provider identity."
                }
                // Only the local Qwen Master Brain may request skill execution.
                // Cloud model output is never interpreted as a host command.
                if (allowToolCalls && provider.id == "local-qwen3-1.7b") {
                    val toolCall = Qwen3OutputAdapter.parseSkillToolCall(response.text)
                    if (toolCall != null) {
                        val toolResult = executeSkillToolCall(
                            skillId = toolCall.skillId,
                            instruction = toolCall.instruction,
                            sensitivity = request.sensitivity
                        )
                        return Result.success(
                            ModelResponse(
                                "DEADSHOT TOOL RESULT · ${toolResult.status.name}\n${toolResult.message}",
                                provider.id
                            )
                        )
                    }
                }
                return Result.success(response)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastFailure = error
                failures += "${provider.id}: ${error.message ?: error::class.simpleName ?: "unknown error"}"
            }
        }
        return Result.failure(IllegalStateException(
            "All eligible AI providers failed. ${failures.joinToString(" | ")}",
            lastFailure
        ))
    }
}

data class BrainHealth(
    val registeredSkills: Int,
    val configuredModelProviders: List<String>,
    val canGenerateModelResponses: Boolean,
    val localModelReady: Boolean,
    val optionalOnlineModelReady: Boolean,
    /** Live host-registered tools with their actual adapter readiness, not catalogue-only names. */
    val callableTools: List<BrainCallableTool> = emptyList()
)
