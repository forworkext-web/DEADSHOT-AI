package com.deadshot.ai.core.device

import kotlin.math.abs

/** Small, allocation-bounded perceptual gate for deciding whether a new screen frame merits OCR. */
object FrameChangeDetector {
    const val GRID_SIZE = 8
    const val SAMPLE_COUNT = GRID_SIZE * GRID_SIZE
    private const val PER_SAMPLE_DELTA = 22
    private const val MIN_CHANGED_SAMPLES = 7
    private const val MEAN_DELTA_THRESHOLD = 11

    fun hasSignificantChange(previous: IntArray?, current: IntArray): Boolean {
        require(current.size == SAMPLE_COUNT) { "Current frame signature has an invalid sample count." }
        if (previous == null) return true
        require(previous.size == SAMPLE_COUNT) { "Previous frame signature has an invalid sample count." }
        var changedSamples = 0
        var totalDelta = 0L
        for (index in current.indices) {
            val delta = abs(current[index] - previous[index]).coerceAtMost(255)
            totalDelta += delta
            if (delta >= PER_SAMPLE_DELTA) changedSamples++
        }
        val meanDelta = totalDelta / SAMPLE_COUNT
        return changedSamples >= MIN_CHANGED_SAMPLES || meanDelta >= MEAN_DELTA_THRESHOLD
    }
}
