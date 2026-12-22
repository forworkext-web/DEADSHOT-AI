package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException

/**
 * General-reasoning route for the already-selected local GGUF model (Qwen Master Brain).
 * It never loads or switches models; it is ready only while a non-FunctionGemma GGUF
 * is already active in LocalLlamaRuntime.
 */
class SelectedLocalGgufReasoningProvider(
    private val modelReady: () -> Boolean,
    private val infer: suspend (String) -> String
) : ModelProvider {
    override val id: String = "local-selected-gguf-reasoner"
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val supportsGeneralReasoning: Boolean = true
    override val isLocal: Boolean = true
    override val isReady: Boolean
        get() = runCatching { modelReady() }.getOrDefault(false)

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = try {
        require(request.image == null) {
            "The selected local GGUF reasoning route is text-only. Use a configured vision provider for images."
        }
        check(isReady) {
            "The selected Qwen/compatible GGUF Master Brain is not loaded."
        }
        require(request.prompt.isNotBlank()) { "Reasoning prompt cannot be blank." }
        val text = infer(request.prompt).trim()
        require(text.isNotBlank()) { "The selected local GGUF model returned an empty response." }
        Result.success(ModelResponse(text = text, providerId = id))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
