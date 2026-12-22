package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.skills.FunctionCallableSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.CancellationException

/**
 * Offline action router. Only registered, explicitly callable adapters appear in
 * its per-request tool catalogue. Other specialist profiles are never advertised.
 */
class FunctionGemmaLocalProvider(
    private val runtime: LocalLlamaRuntime,
    private val skillRegistry: SkillRegistry
) : ModelProvider {
    override val id: String = "local-functiongemma-270m"
    override val isLocal: Boolean = true
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val supportsGeneralReasoning: Boolean = false
    override val isReady: Boolean
        get() = runtime.isFunctionGemmaLoaded

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
        return try {
            require(request.image == null) {
                "FunctionGemma is text-only. Image requests need a separately configured image-capable provider."
            }
            val userRequest = request.prompt
                .substringAfter("CURRENT USER REQUEST:", request.prompt)
                .trim()
                .take(MAX_USER_REQUEST_CHARS)
            require(userRequest.isNotBlank()) { "The offline action request is empty." }

            val tools = skillRegistry.all().filterIsInstance<FunctionCallableSkill>()
            require(tools.isNotEmpty()) {
                "No verified offline action adapters are currently registered."
            }
            val toolList = tools.joinToString("\n") { skill ->
                "- skill_id: ${skill.id}\n  name: ${skill.displayName}\n  description: ${skill.functionToolContract.description}"
            }
            val prompt = """
                You are DEADSHOT AI's offline action router. You do not answer general-knowledge questions.
                Select at most ONE exact skill_id from the registered local tools below.
                Never invent an ID, argument, permission, path, URL, device state or execution result.
                Use deadshot_run_local_skill only when the user's request clearly matches a listed tool.
                If prerequisites are missing, ask the owner for the missing project/workflow ID or explain that this action is not currently available offline.
                Return a single function call or a short explanation in the user's language. Never emit shell commands or code.

                REGISTERED OFFLINE TOOLS:
                $toolList

                CURRENT USER REQUEST:
                $userRequest
            """.trimIndent().take(MAX_MODEL_PROMPT_CHARS)

            val output = runtime.generateFunctionGemma(prompt)
            require(output.isNotBlank()) { "FunctionGemma returned an empty action response." }
            Result.success(ModelResponse(output, id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private companion object {
        const val MAX_USER_REQUEST_CHARS = 4_000
        const val MAX_MODEL_PROMPT_CHARS = 5_800
    }
}
