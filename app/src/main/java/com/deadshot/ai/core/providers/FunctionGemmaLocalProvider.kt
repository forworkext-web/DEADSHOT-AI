package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException

/**
 * Offline FunctionGemma action router.
 *
 * FunctionGemma is intentionally exposed as a narrow function-calling provider, not a
 * replacement for a general knowledge/chat model. Its output is still passed through
 * SkillInvocationParser's strict local allowlist before any skill can execute.
 */
class FunctionGemmaLocalProvider(
    private val runtime: LocalLlamaRuntime
) : ModelProvider {
    override val id: String = "local-functiongemma-270m"
    override val isLocal: Boolean = true
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val isReady: Boolean
        get() = runtime.isFunctionGemmaLoaded

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
        return try {
            require(request.image == null) {
                "FunctionGemma is text-only. Image questions need an explicitly selected image-capable provider."
            }
            val userRequest = request.prompt
                .substringAfter("CURRENT USER REQUEST:", request.prompt)
                .trim()
                .take(MAX_USER_REQUEST_CHARS)
            require(userRequest.isNotBlank()) { "The offline action request is empty." }
            val output = runtime.generateFunctionGemma(userRequest)
            require(output.isNotBlank()) { "FunctionGemma returned an empty action response." }
            Result.success(ModelResponse(output, id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private companion object {
        const val MAX_USER_REQUEST_CHARS = 2_000
    }
}
