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
        // Remove the retired manually selected model; the provider now discovers models automatically.
        if (preferences.contains(LEGACY_MODEL_KEY)) {
            preferences.edit().remove(LEGACY_MODEL_KEY).apply()
        }
    }

    fun saveApiKey(value: String) {
        val secret = value.trim()
        require(secret.length in 8..4096) { "Enter a valid Gemini API key." }
        val encrypted = protector.encrypt(secret.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        check(preferences.edit().putString(KEY_API_KEY, encoded).commit()) {
            "Could not save the encrypted Gemini API key."
        }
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
                .putBoolean(KEY_ALLOW_PERSONAL, false)
                .commit()
        ) { "Could not remove the saved Gemini API key." }
    }

    fun allowPersonalData(): Boolean = preferences.getBoolean(KEY_ALLOW_PERSONAL, false)

    fun setAllowPersonalData(allow: Boolean) {
        check(preferences.edit().putBoolean(KEY_ALLOW_PERSONAL, allow).commit()) {
            "Could not save the Gemini privacy setting."
        }
    }

    companion object {
        private const val KEY_API_KEY = "encrypted_api_key"
        private const val LEGACY_MODEL_KEY = "model_id"
        private const val KEY_ALLOW_PERSONAL = "allow_personal_data"
    }
}
