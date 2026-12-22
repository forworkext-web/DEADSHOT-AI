package com.deadshot.ai.core.providers

/**
 * Conservative mobile RAM estimate for an mmap-backed, CPU-only GGUF model.
 * File length is not resident RAM. mmap pages remain file-backed/reclaimable;
 * add a small working-set allowance and reserve 256 MiB for context, native
 * runtime and OS headroom. Native allocation remains the final authority.
 */
internal object LocalModelMemoryBudget {
    private const val MIB = 1024L * 1024L
    private const val MINIMUM_AVAILABLE_RAM_BYTES = 1_400L * MIB
    private const val RUNTIME_HEADROOM_BYTES = 256L * MIB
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
