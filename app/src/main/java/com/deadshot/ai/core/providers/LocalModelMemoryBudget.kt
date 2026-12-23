package com.deadshot.ai.core.providers

/** Conservative RAM estimate for the mmap-backed FunctionGemma 270M Q8_0 profile. */
internal object LocalModelMemoryBudget {
    private const val MIB = 1024L * 1024L
    private const val MINIMUM_AVAILABLE_RAM_BYTES = 512L * MIB
    private const val RUNTIME_HEADROOM_BYTES = 192L * MIB
    private const val WEIGHT_WORKING_SET_DIVISOR = 16L

    fun requiredRamBytes(modelBytes: Long): Long {
        require(modelBytes > 0L) { "Model file size must be positive." }
        val workingSetOverhead = modelBytes / WEIGHT_WORKING_SET_DIVISOR
        return maxOf(
            MINIMUM_AVAILABLE_RAM_BYTES,
            Math.addExact(Math.addExact(modelBytes, workingSetOverhead), RUNTIME_HEADROOM_BYTES)
        )
    }
}
