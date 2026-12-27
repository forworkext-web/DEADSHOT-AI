package com.deadshot.ai.core.providers

import android.content.Context
import android.util.Base64
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import java.nio.charset.StandardCharsets

/** Optional Gemini cloud settings; API keys are authenticated-encrypted with Android Keystore. */
class GeminiConfigurationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "deadshot_gemini_cloud", Context.MODE_PRIVATE
    )
    private val protector = AndroidKeystoreCreatorProjectDataProtector(
        alias = "deadshot.gemini.api.aes.v1"
    )

    init {
        if (!preferences.getBoolean(KEY_PERSONAL_POLICY_MIGRATED, false)) {
            // Retain the legacy preference marker for upgrade compatibility.
            // A saved key only makes Gemini available; AUTO remains local-only and
            // Cloud Only must be explicitly selected in the Online Provider settings.
            check(
                preferences.edit()
                    .putBoolean(KEY_ALLOW_PERSONAL, false)
                    .putBoolean(KEY_PERSONAL_POLICY_MIGRATED, true)
                    .commit()
            ) { "Could not save the local-first Gemini privacy default." }
        }
        // Upgrade only installations still using the former app default; preserve custom IDs.
        if (!preferences.getBoolean(KEY_MODEL_DEFAULT_MIGRATED, false)) {
            val currentModel = preferences.getString(KEY_MODEL, null)
            val editor = preferences.edit().putBoolean(KEY_MODEL_DEFAULT_MIGRATED, true)
            if (currentModel.isNullOrBlank() || currentModel == LEGACY_DEFAULT_MODEL) {
                editor.putString(KEY_MODEL, DEFAULT_MODEL)
            }
            check(editor.commit()) { "Could not update the default Gemini model selection." }
        }
    }

    fun saveApiKey(value: String) {
        val secret = value.trim()
        require(secret.length in 8..4096) { "Enter a valid Gemini API key." }
        val keyChanged = readApiKey() != secret
        val encrypted = protector.encrypt(secret.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        val editor = preferences.edit().putString(KEY_API_KEY, encoded)
        if (keyChanged) {
            // A model and personal-data consent granted for a previous key/account
            // must not be reused for a different Google project or owner.
            editor.remove(KEY_MODEL_VERIFIED_AT)
                .remove(KEY_MODEL_PROBE_LATENCY_MS)
                .putBoolean(KEY_ALLOW_PERSONAL, false)
        }
        check(editor.commit()) { "Could not save the encrypted Gemini API key." }
    }

    fun readApiKey(): String? {
        val encoded = preferences.getString(KEY_API_KEY, null) ?: return null
        return runCatching {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            String(protector.decrypt(encrypted), StandardCharsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun hasApiKey(): Boolean = !readApiKey().isNullOrBlank()

    fun clearApiKey() {
        check(
            preferences.edit()
                .remove(KEY_API_KEY)
                .remove(KEY_MODEL_VERIFIED_AT)
                .remove(KEY_MODEL_PROBE_LATENCY_MS)
                .putBoolean(KEY_ALLOW_PERSONAL, false)
                .commit()
        ) { "Could not remove the saved Gemini API key." }
    }

    fun modelId(): String = preferences.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL

    /** Explicit override retained for migration and diagnostics; normal setup uses key-only discovery. */
    fun setModelId(value: String) {
        val model = value.trim()
        require(MODEL_ID.matches(model)) { "Gemini model ID is invalid." }
        check(
            preferences.edit()
                .putString(KEY_MODEL, model)
                .remove(KEY_MODEL_VERIFIED_AT)
                .remove(KEY_MODEL_PROBE_LATENCY_MS)
                .commit()
        ) { "Could not save the Gemini model selection." }
    }

    /** Persist only a model that passed a live request with the currently saved API key. */
    fun recordVerifiedModel(modelId: String, probeLatencyMillis: Long) {
        val model = modelId.trim()
        require(MODEL_ID.matches(model)) { "Gemini model ID is invalid." }
        check(
            preferences.edit()
                .putString(KEY_MODEL, model)
                .putLong(KEY_MODEL_VERIFIED_AT, System.currentTimeMillis())
                .putLong(KEY_MODEL_PROBE_LATENCY_MS, probeLatencyMillis.coerceAtLeast(0L))
                .commit()
        ) { "Could not cache the verified Gemini model selection." }
    }

    fun verifiedModelId(): String? = preferences.getString(KEY_MODEL, null)
        ?.takeIf { preferences.getLong(KEY_MODEL_VERIFIED_AT, 0L) > 0L }

    fun modelVerifiedAtEpochMs(): Long = preferences.getLong(KEY_MODEL_VERIFIED_AT, 0L)

    fun lastModelProbeLatencyMillis(nowEpochMs: Long = System.currentTimeMillis()): Long? {
        val verifiedAt = modelVerifiedAtEpochMs()
        if (verifiedAt <= 0L || nowEpochMs - verifiedAt !in 0L..BENCHMARK_TTL_MS) return null
        return preferences.getLong(KEY_MODEL_PROBE_LATENCY_MS, 0L).takeIf { it > 0L }
    }

    /**
     * A saved key grants provider capability for PERSONAL requests only after the
     * owner explicitly selects CLOUD_ONLY. ModelRouter still blocks AUTO cloud use
     * and all CONFIDENTIAL requests.
     */
    fun allowPersonalData(): Boolean = hasApiKey()

    /** Legacy compatibility only; ordinary chat routing is controlled by the explicit Cloud Only preference. */
    @Deprecated("Use the explicit Cloud Only chat preference; a saved key alone never changes AUTO routing.")
    fun setAllowPersonalData(allow: Boolean) {
        preferences.edit().putBoolean(KEY_ALLOW_PERSONAL, allow).apply()
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.8-flash"
        private const val LEGACY_DEFAULT_MODEL = "gemini-2.5-flash"
        private const val KEY_MODEL_DEFAULT_MIGRATED = "model_default_migrated_v2"
        private const val KEY_API_KEY = "encrypted_api_key"
        private const val KEY_MODEL = "model_id"
        private const val KEY_MODEL_VERIFIED_AT = "model_verified_at_epoch_ms"
        private const val KEY_MODEL_PROBE_LATENCY_MS = "model_probe_latency_ms"
        private const val KEY_ALLOW_PERSONAL = "allow_personal_data"
        private const val KEY_PERSONAL_POLICY_MIGRATED = "personal_data_policy_v3"
        private const val BENCHMARK_TTL_MS = 30L * 60L * 1000L
        private val MODEL_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,79}$")
    }
}
