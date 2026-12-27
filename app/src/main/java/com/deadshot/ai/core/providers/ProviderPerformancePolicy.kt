package com.deadshot.ai.core.providers

/** Pure freshness policy so cache expiry and model-fingerprint behavior stay testable. */
internal object ProviderPerformancePolicy {
    fun cachedLatencyMillis(
        expectedFingerprint: String,
        storedFingerprint: String?,
        measuredAtEpochMillis: Long,
        nowEpochMillis: Long,
        latencyMillis: Long,
        maxAgeMillis: Long
    ): Long? {
        if (storedFingerprint != expectedFingerprint) return null
        if (measuredAtEpochMillis <= 0L || nowEpochMillis < measuredAtEpochMillis) return null
        if (nowEpochMillis - measuredAtEpochMillis > maxAgeMillis) return null
        return latencyMillis.takeIf { it > 0L }
    }
}
