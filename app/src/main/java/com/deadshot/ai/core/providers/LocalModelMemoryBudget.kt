package com.deadshot.ai.core.providers

/** Conservative RAM estimate for the mmap-backed Qwen3-1.7B Q4_K_M profile. */
internal object LocalModelMemoryBudget {
    private const val MIB = 1024L * 1024L
    private const val MINIMUM_AVAILABLE_RAM_BYTES = 512L * MIB
    private const val RUNTIME_HEADROOM_BYTES = 192L * MIB
    private const val WEIGHT_WORKING_SET_DIVISOR = 16L
    private const val CONTEXT_BYTES_PER_TOKEN = 64L * 1024L

    /**
     * C++ prepare() already tries the 4K, 3K and 2K native contexts in order.
     * Admission therefore uses the smallest supported context so a device with
     * limited free RAM is not rejected before the native fallback can help.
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

    const val MIN_CONTEXT_TOKENS = 2_048
    const val MAX_CONTEXT_TOKENS = 4_096
}
