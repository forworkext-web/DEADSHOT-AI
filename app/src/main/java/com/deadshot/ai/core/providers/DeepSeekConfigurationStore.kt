package com.deadshot.ai.core.providers

import android.content.Context
import android.util.Base64
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import java.nio.charset.StandardCharsets

/** Encrypted owner-managed DeepSeek API configuration. */
class DeepSeekConfigurationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("deadshot_deepseek_cloud", Context.MODE_PRIVATE)
    private val protector = AndroidKeystoreCreatorProjectDataProtector(alias = "deadshot.deepseek.api.aes.v1")

    fun saveApiKey(value: String) {
        val secret = value.trim()
        require(secret.length in 8..4096) { "Enter a valid DeepSeek API key." }
        val changed = readApiKey() != secret
        val encoded = Base64.encodeToString(protector.encrypt(secret.toByteArray(StandardCharsets.UTF_8)), Base64.NO_WRAP)
        val editor = preferences.edit().putString(KEY_API_KEY, encoded)
        if (changed) editor.remove(KEY_VERIFIED_MODEL).remove(KEY_VERIFIED_AT).remove(KEY_PROBE_LATENCY)
        check(editor.commit()) { "Could not save the encrypted DeepSeek API key." }
    }

    fun readApiKey(): String? {
        val encoded = preferences.getString(KEY_API_KEY, null) ?: return null
        return runCatching {
            String(protector.decrypt(Base64.decode(encoded, Base64.NO_WRAP)), StandardCharsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun hasApiKey(): Boolean = !readApiKey().isNullOrBlank()

    fun clearApiKey() {
        check(preferences.edit().remove(KEY_API_KEY).remove(KEY_VERIFIED_MODEL).remove(KEY_VERIFIED_AT)
            .remove(KEY_PROBE_LATENCY).commit()) { "Could not remove the saved DeepSeek API key." }
    }

    fun recordVerifiedModel(modelId: String, latencyMillis: Long) {
        val model = modelId.trim()
        require(MODEL_ID.matches(model)) { "DeepSeek model ID is invalid." }
        check(preferences.edit().putString(KEY_VERIFIED_MODEL, model)
            .putLong(KEY_VERIFIED_AT, System.currentTimeMillis())
            .putLong(KEY_PROBE_LATENCY, latencyMillis.coerceAtLeast(1L)).commit()) {
            "Could not save the verified DeepSeek model."
        }
    }

    fun clearVerification() {
        check(preferences.edit().remove(KEY_VERIFIED_MODEL).remove(KEY_VERIFIED_AT)
            .remove(KEY_PROBE_LATENCY).commit()) { "Could not clear the DeepSeek verification state." }
    }

    fun verifiedModelId(): String? = preferences.getString(KEY_VERIFIED_MODEL, null)
        ?.takeIf { preferences.getLong(KEY_VERIFIED_AT, 0L) > 0L }

    fun lastProbeLatencyMillis(nowEpochMs: Long = System.currentTimeMillis()): Long? {
        val verifiedAt = preferences.getLong(KEY_VERIFIED_AT, 0L)
        if (verifiedAt <= 0L || nowEpochMs - verifiedAt !in 0L..BENCHMARK_TTL_MS) return null
        return preferences.getLong(KEY_PROBE_LATENCY, 0L).takeIf { it > 0L }
    }

    companion object {
        const val DEFAULT_MODEL = "deepseek-flash"
        private const val KEY_API_KEY = "encrypted_api_key"
        private const val KEY_VERIFIED_MODEL = "verified_model"
        private const val KEY_VERIFIED_AT = "verified_at_epoch_ms"
        private const val KEY_PROBE_LATENCY = "probe_latency_ms"
        private const val BENCHMARK_TTL_MS = 30L * 60L * 1000L
        private val MODEL_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,79}$")
    }
}
