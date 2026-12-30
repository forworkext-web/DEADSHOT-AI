package com.deadshot.ai.core.providers

import android.content.Context

/**
 * Local cache for the first successful real-inference timing for each provider.
 * The model fingerprint prevents measurements from a previous model/key from
 * influencing routing after an upgrade. Expired values are ignored and replaced
 * by the next real successful request; no benchmark request is sent per prompt.
 */
class ProviderPerformanceStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "deadshot_provider_performance",
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun latencyMillis(
        providerId: String,
        modelFingerprint: String,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): Long? {
        validate(providerId, modelFingerprint)
        val key = key(providerId)
        return ProviderPerformancePolicy.cachedLatencyMillis(
            expectedFingerprint = modelFingerprint,
            storedFingerprint = preferences.getString("$key.fingerprint", null),
            measuredAtEpochMillis = preferences.getLong("$key.measured_at", 0L),
            nowEpochMillis = nowEpochMillis,
            latencyMillis = preferences.getLong("$key.latency_ms", 0L),
            maxAgeMillis = MAX_AGE_MILLIS
        )
    }

    /** Store a successful measurement only when there is no fresh measurement for this model. */
    @Synchronized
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
        // apply() updates the in-memory view immediately and writes off the caller thread.
        preferences.edit()
            .putString("$key.fingerprint", modelFingerprint)
            .putLong("$key.latency_ms", measuredLatencyMillis)
            .putLong("$key.measured_at", nowEpochMillis)
            .apply()
        return true
    }

    @Synchronized
    fun invalidate(providerId: String) {
        require(providerId.matches(PROVIDER_ID)) { "Provider ID is invalid." }
        val key = key(providerId)
        preferences.edit()
            .remove("$key.fingerprint")
            .remove("$key.latency_ms")
            .remove("$key.measured_at")
            .apply()
    }

    private fun key(providerId: String): String = "provider.$providerId"

    private fun validate(providerId: String, fingerprint: String) {
        require(providerId.matches(PROVIDER_ID)) { "Provider ID is invalid." }
        require(fingerprint.length in 8..128 && fingerprint.matches(FINGERPRINT)) {
            "Provider model fingerprint is invalid."
        }
    }

    companion object {
        private const val MAX_AGE_MILLIS = 30L * 60L * 1000L
        private val PROVIDER_ID = Regex("^[A-Za-z0-9._-]{2,80}$")
        private val FINGERPRINT = Regex("^[A-Za-z0-9._:-]{8,128}$")
    }
}
