package com.deadshot.ai.core.workflow

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ExecutionClock {
    OBSERVATION, TRANSPORT, INFERENCE, DISPATCH, APP_RESPONSE, FEEDBACK
}

data class ExecutionMetric(
    val clock: ExecutionClock,
    val durationMillis: Long,
    val succeeded: Boolean,
    val recordedAtEpochMillis: Long
)

data class ExecutionMetricSummary(
    val clock: ExecutionClock,
    val samples: Int,
    val averageMillis: Long,
    val p95Millis: Long,
    val failureCount: Int
)

/**
 * Bounded, in-memory performance telemetry. It intentionally stores no prompts,
 * OCR text, screenshots, tool arguments, provider responses or account identifiers.
 */
object ExecutionMetricsStore {
    private const val MAX_SAMPLES = 240
    private val lock = Any()
    private val entries = ArrayDeque<ExecutionMetric>()
    private val mutableMetrics = MutableStateFlow<List<ExecutionMetric>>(emptyList())
    val metrics: StateFlow<List<ExecutionMetric>> = mutableMetrics.asStateFlow()

    fun record(clock: ExecutionClock, durationMillis: Long, succeeded: Boolean) {
        val metric = ExecutionMetric(
            clock = clock,
            durationMillis = durationMillis.coerceAtLeast(0L).coerceAtMost(MAX_DURATION_MS),
            succeeded = succeeded,
            recordedAtEpochMillis = System.currentTimeMillis()
        )
        synchronized(lock) {
            entries.addLast(metric)
            while (entries.size > MAX_SAMPLES) entries.removeFirst()
            mutableMetrics.value = entries.toList()
        }
    }

    fun summaries(): List<ExecutionMetricSummary> = synchronized(lock) {
        ExecutionClock.entries.mapNotNull { clock ->
            val samples = entries.filter { it.clock == clock }
            if (samples.isEmpty()) return@mapNotNull null
            val durations = samples.map { it.durationMillis }.sorted()
            val p95Index = (((durations.size - 1) * 0.95).toInt()).coerceIn(0, durations.lastIndex)
            ExecutionMetricSummary(
                clock = clock,
                samples = samples.size,
                averageMillis = durations.sum() / durations.size,
                p95Millis = durations[p95Index],
                failureCount = samples.count { !it.succeeded }
            )
        }
    }

    fun clear() = synchronized(lock) {
        entries.clear()
        mutableMetrics.value = emptyList()
    }

    private const val MAX_DURATION_MS = 24L * 60L * 60L * 1_000L
}
