package com.deadshot.ai.core.providers

import android.content.Context

/**
 * Small local cache for a provider's first successful real-inference timing.
 * The fingerprint prevents a measurement for an old model from being reused.
 */
class ProviderPerformanceStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "deadshot_provider_performance",
        Context.MODE_PRIVATE
    )

    fun latencyMillis(
        providerId: String,
        modelFingerprint: String,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): Long? {
        validate(providerId, modelFingerprint)
        val key = key(providerId)
        if (preferences.getString("$key.fingerprint", null) != modelFingerprint) return null

        val measuredAt = preferences.getLong("$key.measured_at", 0L)
        if (measuredAt <= 0L || nowEpochMillis < measuredAt ||
            nowEpochMillis - measuredAt > MAX_AGE_MILLIS
        ) return null

        return preferences.getLong("$key.latency_ms", 0L).takeIf { it > 0L }
    }

    /**
     * Keep the first valid measurement for this model for seven days. A later
     * call is a cheap preference read, not another benchmark or model load.
     */
    fun recordFirstSuccessfulMeasurement(
        providerId: String,
        modelFingerprint: String,
        measuredLatencyMillis: Long,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): Boolean {
        validate(providerId, modelFingerprint)
        require(measuredLatencyMillis > 0L) { "Provider latency must be positive." }
        if (latencyMillis(providerId, modelFingerprint, nowEpochMillis) != null) return false

        val key = key(providerId)
        return preferences.edit()
            .putString("$key.fingerprint", modelFingerprint)
            .putLong("$key.latency_ms", measuredLatencyMillis)
            .putLong("$key.measured_at", nowEpochMillis)
            .commit()
    }

    fun invalidate(providerId: String) {
        require(providerId.matches(PROVIDER_ID)) { "Provider ID is invalid." }
        val key = key(providerId)
        check(
            preferences.edit()
                .remove("$key.fingerprint")
                .remove("$key.latency_ms")
                .remove("$key.measured_at")
                .commit()
        ) { "Could not invalidate provider performance data." }
    }

    private fun key(providerId: String): String = "provider." + providerId

    private fun validate(providerId: String, fingerprint: String) {
        require(providerId.matches(PROVIDER_ID)) { "Provider ID is invalid." }
        require(fingerprint.length in 8..128 && fingerprint.matches(FINGERPRINT)) {
            "Provider model fingerprint is invalid."
        }
    }

    companion object {
        private const val MAX_AGE_MILLIS = 7L * 24L * 60L * 60L * 1_000L
        private val PROVIDER_ID = Regex("^[A-Za-z0-9._-]{2,80}$")
        private val FINGERPRINT = Regex("^[A-Za-z0-9._:-]{8,128}$")
    }
}
