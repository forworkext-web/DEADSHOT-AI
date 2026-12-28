package com.deadshot.ai.core.brain

import java.security.MessageDigest
import java.util.ArrayDeque

enum class ExecutionClock { OBSERVATION, TRANSPORT, INFERENCE, DISPATCH, APP_RESPONSE, FEEDBACK }

data class ExecutionMetricSample(
    val taskFingerprint: String,
    val clock: ExecutionClock,
    val durationMillis: Long,
    val recordedAtEpochMillis: Long
)

/**
 * Bounded in-memory telemetry. It stores no prompts, page text, file names, URLs,
 * credentials or raw task IDs; only a short one-way task fingerprint and timings.
 */
class ExecutionMetricsRecorder(private val maxSamples: Int = 256) {
    private val lock = Any()
    private val samples = ArrayDeque<ExecutionMetricSample>()

    init { require(maxSamples in 16..2_048) }

    fun record(taskId: String, clock: ExecutionClock, durationMillis: Long) {
        if (taskId.isBlank() || durationMillis < 0L) return
        val bounded = durationMillis.coerceAtMost(MAX_DURATION_MS)
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(taskId.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it) }
        synchronized(lock) {
            samples.addLast(
                ExecutionMetricSample(fingerprint, clock, bounded, System.currentTimeMillis())
            )
            while (samples.size > maxSamples) samples.removeFirst()
        }
    }

    fun snapshot(): List<ExecutionMetricSample> = synchronized(lock) { samples.toList() }

    fun averageMillis(clock: ExecutionClock): Long? = synchronized(lock) {
        val values = samples.filter { it.clock == clock }
        if (values.isEmpty()) null else values.sumOf { it.durationMillis } / values.size
    }

    fun clear() = synchronized(lock) { samples.clear() }

    companion object { private const val MAX_DURATION_MS = 600_000L }
}
