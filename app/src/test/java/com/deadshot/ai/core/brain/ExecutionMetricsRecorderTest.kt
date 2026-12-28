package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionMetricsRecorderTest {
    @Test fun storesBoundedTimingsWithoutRetainingRawTaskIds() {
        val metrics = ExecutionMetricsRecorder(maxSamples = 16)
        metrics.record("owner-private-task-id", ExecutionClock.INFERENCE, 120)
        val sample = metrics.snapshot().single()
        assertEquals(ExecutionClock.INFERENCE, sample.clock)
        assertEquals(120L, sample.durationMillis)
        assertTrue(!sample.taskFingerprint.contains("owner-private-task-id"))
    }

    @Test fun computesPerClockAveragesAndIgnoresInvalidDurations() {
        val metrics = ExecutionMetricsRecorder()
        metrics.record("task-a", ExecutionClock.DISPATCH, 100)
        metrics.record("task-b", ExecutionClock.DISPATCH, 300)
        metrics.record("task-c", ExecutionClock.FEEDBACK, -1)
        assertEquals(200L, metrics.averageMillis(ExecutionClock.DISPATCH))
        assertNull(metrics.averageMillis(ExecutionClock.FEEDBACK))
    }

    @Test fun ringBufferNeverExceedsItsConfiguredCapacity() {
        val metrics = ExecutionMetricsRecorder(maxSamples = 16)
        repeat(40) { metrics.record("task-$it", ExecutionClock.OBSERVATION, it.toLong()) }
        assertEquals(16, metrics.snapshot().size)
    }
}
