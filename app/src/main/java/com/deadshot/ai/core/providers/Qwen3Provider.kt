package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException

/** Qwen3-1.7B is DEADSHOT's only active local conversational Master Brain. */
class Qwen3Provider(
    private val runtime: Qwen3Runtime,
    private val onInferenceMeasured: (latencyMillis: Long) -> Unit = {}
) : ModelProvider {
    override val id: String = "local-qwen3-1.7b"
    override val isLocal: Boolean = true
    override val supportsPersonalData: Boolean = true
    override val supportsImages: Boolean = false
    override val isReady: Boolean
        get() = runtime.isQwen3Loaded || runtime.isQwen3Installed

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = try {
        require(request.image == null) {
            "Qwen3-1.7B text runtime does not accept image bytes. Use an explicitly connected image-capable route."
        }
        require(runtime.isQwen3Installed) {
            "Qwen3-1.7B is not installed or has not passed its pinned file checks. Install it in Settings."
        }
        if (!runtime.isQwen3Loaded) runtime.loadSelectedModel()
        check(runtime.isQwen3Loaded) {
            runtime.failureMessage ?: "Qwen3-1.7B native model load did not reach the ready state."
        }
        val startedAt = System.nanoTime()
        val answer = runtime.generate(request.prompt)
        val elapsedMillis = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
        // A failed preference write must never turn a successful local response into a failure.
        runCatching { onInferenceMeasured(elapsedMillis) }
        require(answer.isNotBlank()) { "Qwen3-1.7B returned an empty response." }
        Result.success(ModelResponse(answer, id))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
