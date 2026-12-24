package com.deadshot.ai.core.providers

/** Conservative RAM estimate for the mmap-backed Qwen3-1.7B Q4_K_M profile. */
internal object LocalModelMemoryBudget {
    private const val MIB = 1024L * 1024L
    private const val MINIMUM_AVAILABLE_RAM_BYTES = 512L * MIB
    private const val RUNTIME_HEADROOM_BYTES = 192L * MIB
    private const val WEIGHT_WORKING_SET_DIVISOR = 16L
    // Reserve up to 64 KiB per context token for the model's K/V cache and
    // associated llama.cpp context allocations. The exact use is backend/model
    // dependent, so this is deliberately a conservative admission estimate.
    private const val CONTEXT_BYTES_PER_TOKEN = 64L * 1024L

    fun requiredRamBytes(
        modelBytes: Long,
        contextTokens: Int = Qwen3ModelSpec.MOBILE_CONTEXT_TOKENS
    ): Long {
        require(modelBytes > 0L) { "Model file size must be positive." }
        require(contextTokens in MIN_CONTEXT_TOKENS..Qwen3ModelSpec.MOBILE_CONTEXT_TOKENS) {
            "Qwen3 context size must be between " + MIN_CONTEXT_TOKENS + " and " +
                Qwen3ModelSpec.MOBILE_CONTEXT_TOKENS + " tokens."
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

    const val MIN_CONTEXT_TOKENS = 2_048
}
