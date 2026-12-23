package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException

/** FunctionGemma is the sole local provider and primary offline Master Brain. */
class FunctionGemmaProvider(private val runtime: FunctionGemmaRuntime) : ModelProvider {
    override val id: String = "local-functiongemma-270m"
    override val isLocal: Boolean = true
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val isReady: Boolean get() = runtime.isFunctionGemmaLoaded

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = try {
        require(request.image == null) {
            "FunctionGemma 270M is text/function-calling only. Screen-image understanding is not enabled in this Master Brain."
        }
        require(isReady) { "Load FunctionGemma 270M before using the local Master Brain." }
        val answer = runtime.generate(request.prompt)
        require(answer.isNotBlank()) { "FunctionGemma returned an empty response." }
        Result.success(ModelResponse(answer, id))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
