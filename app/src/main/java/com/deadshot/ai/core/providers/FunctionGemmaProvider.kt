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

    // An installed, verified model is eligible for routing even before its native
    // context is loaded. generate() performs the bounded load on demand, so a
    // failed Gemini request can actually fall through to the local brain.
    override val isReady: Boolean
        get() = runtime.isFunctionGemmaLoaded || runtime.isFunctionGemmaInstalled

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = try {
        require(request.image == null) {
            "FunctionGemma 270M is text/function-calling only. Screen-image understanding is not enabled in this Master Brain."
        }
        require(runtime.isFunctionGemmaInstalled) {
            "FunctionGemma 270M is not installed or has not passed its pinned file checks. Install it in Security."
        }
        if (!runtime.isFunctionGemmaLoaded) {
            runtime.loadSelectedModel()
        }
        check(runtime.isFunctionGemmaLoaded) {
            runtime.failureMessage ?: "FunctionGemma native model load did not reach the ready state."
        }
        val answer = runtime.generate(request.prompt)
        require(answer.isNotBlank()) { "FunctionGemma returned an empty response." }
        Result.success(ModelResponse(answer, id))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
