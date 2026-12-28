package com.deadshot.ai.core.telemetry

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.TimeUnit

enum class ExecutionClockStage {
    OBSERVATION,
    TRANSPORT,
    INFERENCE,
    DISPATCH,
    APP_RESPONSE,
    FEEDBACK
}

data class ExecutionClockMetric(
    val count: Long,
    val totalMillis: Long,
    val maxMillis: Long,
    val lastMillis: Long
) {
    val averageMillis: Long get() = if (count == 0L) 0L else totalMillis / count
}

/**
 * Privacy-preserving aggregate timing store.
 * It persists only stage durations/counts; no prompts, page text, identifiers,
 * audio, images, tool arguments, provider credentials or URLs are recorded.
 */
object ExecutionTelemetry {
    @Volatile private var preferences: SharedPreferences? = null

    fun configure(context: Context) {
        preferences = context.applicationContext.getSharedPreferences(
            "deadshot_execution_telemetry_v1",
            Context.MODE_PRIVATE
        )
    }

    @Synchronized
    fun record(stage: ExecutionClockStage, elapsedMillis: Long) {
        val store = preferences ?: return
        val duration = elapsedMillis.coerceAtLeast(0L).coerceAtMost(MAX_RECORDED_MILLIS)
        val key = stage.name.lowercase()
        val count = store.getLong("$key.count", 0L)
        val total = store.getLong("$key.total_ms", 0L)
        val max = store.getLong("$key.max_ms", 0L)
        store.edit()
            .putLong("$key.count", (count + 1L).coerceAtMost(MAX_COUNT))
            .putLong("$key.total_ms", safeAdd(total, duration))
            .putLong("$key.max_ms", maxOf(max, duration))
            .putLong("$key.last_ms", duration)
            .apply()
    }

    @Synchronized
    fun snapshot(): Map<ExecutionClockStage, ExecutionClockMetric> {
        val store = preferences ?: return ExecutionClockStage.entries.associateWith { ExecutionClockMetric(0, 0, 0, 0) }
        return ExecutionClockStage.entries.associateWith { stage ->
            val key = stage.name.lowercase()
            ExecutionClockMetric(
                count = store.getLong("$key.count", 0L),
                totalMillis = store.getLong("$key.total_ms", 0L),
                maxMillis = store.getLong("$key.max_ms", 0L),
                lastMillis = store.getLong("$key.last_ms", 0L)
            )
        }
    }

    fun summary(): String = snapshot().entries.joinToString("\n") { (stage, metric) ->
        "${stage.name}: count=${metric.count}, avg=${metric.averageMillis}ms, max=${metric.maxMillis}ms, last=${metric.lastMillis}ms"
    }

    @Synchronized
    fun clear() {
        preferences?.edit()?.clear()?.apply()
    }

    private fun safeAdd(left: Long, right: Long): Long =
        if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right

    private const val MAX_RECORDED_MILLIS = TimeUnit.MINUTES.toMillis(10)
    private const val MAX_COUNT = 1_000_000_000L
}
