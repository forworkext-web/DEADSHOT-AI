package com.deadshot.ai.core.providers

/** Required free disk space accounts for bytes already present in a resumable partial download. */
internal object Qwen3DownloadStorageBudget {
    fun requiredFreeBytes(
        modelBytes: Long,
        alreadyDownloadedBytes: Long,
        safetyHeadroomBytes: Long
    ): Long {
        require(modelBytes > 0L) { "Model size must be positive." }
        require(alreadyDownloadedBytes in 0L..modelBytes) {
            "Already-downloaded bytes must be within the model size."
        }
        require(safetyHeadroomBytes >= 0L) { "Storage headroom cannot be negative." }
        return Math.addExact(modelBytes - alreadyDownloadedBytes, safetyHeadroomBytes)
    }

    /** Simulates the free-space increase after a partial file is truncated for a full restart. */
    fun availableBytesAfterDiscardingPartial(availableBytes: Long, partialBytes: Long): Long {
        require(availableBytes >= 0L) { "Available storage cannot be negative." }
        require(partialBytes >= 0L) { "Partial download size cannot be negative." }
        return Math.addExact(availableBytes, partialBytes)
    }
}
