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

    @Volatile private var lastSuccessfulResponseLatencyMs: Long? = null
    @Volatile private var lastSuccessfulResponseAtMs: Long = 0L

    /** Cached real inference latency. A stale measurement never influences routing. */
    fun cachedResponseLatencyMillis(nowEpochMs: Long = System.currentTimeMillis()): Long? {
        val measuredAt = lastSuccessfulResponseAtMs
        if (measuredAt <= 0L || nowEpochMs - measuredAt !in 0L..BENCHMARK_TTL_MS) return null
        return lastSuccessfulResponseLatencyMs
    }
    override val isLocal: Boolean = true
    override fun cancelCurrentGeneration() = runtime.cancelCurrentGeneration()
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
        val answer = runtime.generate(request.prompt, onToken = request.onToken, onStreamReset = request.onStreamReset)
        val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
        require(answer.isNotBlank()) { "Qwen3-1.7B returned an empty response." }
        lastSuccessfulResponseLatencyMs = elapsedMs
        lastSuccessfulResponseAtMs = System.currentTimeMillis()
        // Cache writes are best-effort; a preference failure must not turn a
        // successful local inference into a failed user request.
        runCatching { onInferenceMeasured(elapsedMs) }
        Result.success(ModelResponse(answer, id))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object {
        const val BENCHMARK_TTL_MS = 30L * 60L * 1000L
    }
}
