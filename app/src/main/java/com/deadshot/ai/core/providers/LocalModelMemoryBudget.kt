package com.deadshot.ai.core.providers

/** Conservative RAM estimate for the mmap-backed Qwen3-1.7B Q4_K_M profile. */
internal object LocalModelMemoryBudget {
    private const val MIB = 1024L * 1024L
    private const val MINIMUM_AVAILABLE_RAM_BYTES = 512L * MIB
    private const val RUNTIME_HEADROOM_BYTES = 192L * MIB
    private const val WEIGHT_WORKING_SET_DIVISOR = 16L
    private const val CONTEXT_BYTES_PER_TOKEN = 64L * 1024L
    private const val DEFAULT_UI_RESERVE_BYTES = 96L * MIB
    private const val AUDIO_WORKER_RESERVE_BYTES = 24L * MIB

    /**
     * C++ prepare() tries 4K, 3K and 2K native contexts in order. Admission uses
     * the smallest supported context so constrained devices can use native fallback.
     */
    fun requiredRamBytes(
        modelBytes: Long,
        contextTokens: Int = MIN_CONTEXT_TOKENS
    ): Long {
        require(modelBytes > 0L) { "Model file size must be positive." }
        require(contextTokens in MIN_CONTEXT_TOKENS..MAX_CONTEXT_TOKENS) {
            "Qwen3 context size must be between $MIN_CONTEXT_TOKENS and $MAX_CONTEXT_TOKENS tokens."
        }
        val workingSetOverhead = modelBytes / WEIGHT_WORKING_SET_DIVISOR
        val contextOverhead = Math.multiplyExact(contextTokens.toLong(), CONTEXT_BYTES_PER_TOKEN)
        return maxOf(
            MINIMUM_AVAILABLE_RAM_BYTES,
            Math.addExact(
                Math.addExact(Math.addExact(modelBytes, workingSetOverhead), RUNTIME_HEADROOM_BYTES),
                contextOverhead
            )
        )
    }

    /**
     * Runtime admission estimate. The base model estimate is augmented for the
     * foreground UI and concurrent audio consumers, preventing Qwen admission
     * from spending RAM already needed by the active voice pipeline.
     */
    fun requiredRamBytesWithRuntimePressure(
        modelBytes: Long,
        contextTokens: Int = MIN_CONTEXT_TOKENS,
        concurrentAudioWorkers: Int = 0,
        uiReserveBytes: Long = DEFAULT_UI_RESERVE_BYTES
    ): Long {
        require(concurrentAudioWorkers in 0..4) { "Audio worker count must be between 0 and 4." }
        require(uiReserveBytes >= 0L) { "UI memory reserve cannot be negative." }
        val audioReserve = Math.multiplyExact(concurrentAudioWorkers.toLong(), AUDIO_WORKER_RESERVE_BYTES)
        return Math.addExact(
            requiredRamBytes(modelBytes, contextTokens),
            Math.addExact(uiReserveBytes, audioReserve)
        )
    }

    fun canAdmit(
        availableRamBytes: Long,
        modelBytes: Long,
        contextTokens: Int = MIN_CONTEXT_TOKENS,
        concurrentAudioWorkers: Int = 0,
        uiReserveBytes: Long = DEFAULT_UI_RESERVE_BYTES
    ): Boolean {
        require(availableRamBytes >= 0L) { "Available RAM cannot be negative." }
        return availableRamBytes >= requiredRamBytesWithRuntimePressure(
            modelBytes, contextTokens, concurrentAudioWorkers, uiReserveBytes
        )
    }

    const val MIN_CONTEXT_TOKENS = 2_048
    const val MAX_CONTEXT_TOKENS = 4_096
}
