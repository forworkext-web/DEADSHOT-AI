package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException

/** Runs the pinned Qwen3-1.7B text Master Brain without network access. */
class LocalLlamaProvider(
    private val runtime: LocalLlamaRuntime
) : ModelProvider {
    override val id: String = "local-llama.cpp"
    override val isLocal: Boolean = true
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val isReady: Boolean
        get() = runtime.isQwen3Loaded

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
        return try {
            require(isReady) { "Load Qwen3-1.7B before using the local Master Brain." }
            require(request.image == null) {
                "Qwen3-1.7B is text-only. Convert screen content to on-device OCR/accessibility text before inference."
            }
            val answer = runtime.generate(request.prompt, onToken = request.onToken)
            require(answer.isNotBlank()) { "The local model returned an empty response." }
            Result.success(ModelResponse(answer, id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}
