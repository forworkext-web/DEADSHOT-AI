package com.deadshot.ai.core.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionMetricsStoreTest {
    @Test fun recordsOnlyTimingAndCalculatesSummary() {
        ExecutionMetricsStore.clear()
        ExecutionMetricsStore.record(ExecutionClock.INFERENCE, 120, true)
        ExecutionMetricsStore.record(ExecutionClock.INFERENCE, 80, true)
        ExecutionMetricsStore.record(ExecutionClock.INFERENCE, 300, false)
        val summary = ExecutionMetricsStore.summaries().single()
        assertEquals(ExecutionClock.INFERENCE, summary.clock)
        assertEquals(3, summary.samples)
        assertEquals(166L, summary.averageMillis)
        assertEquals(1, summary.failureCount)
        assertTrue(summary.p95Millis >= 80)
    }

    @Test fun metricHistoryIsBoundedAndClearable() {
        ExecutionMetricsStore.clear()
        repeat(300) { ExecutionMetricsStore.record(ExecutionClock.OBSERVATION, it.toLong(), true) }
        assertEquals(240, ExecutionMetricsStore.metrics.value.size)
        ExecutionMetricsStore.clear()
        assertTrue(ExecutionMetricsStore.metrics.value.isEmpty())
    }
}
