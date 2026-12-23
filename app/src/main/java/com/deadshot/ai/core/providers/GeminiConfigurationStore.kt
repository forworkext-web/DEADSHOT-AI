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
            check(
                preferences.edit()
                    .putBoolean(KEY_ALLOW_PERSONAL, true)
                    .putBoolean(KEY_PERSONAL_POLICY_MIGRATED, true)
                    .commit()
            ) { "Could not save automatic Gemini personal-chat routing." }
        }
        // Preserve custom model IDs, but move installations still using an app default
        // to the strongest current candidate. Account discovery may later select a fallback.
        if (!preferences.getBoolean(KEY_MODEL_DEFAULT_MIGRATED, false)) {
            val currentModel = preferences.getString(KEY_MODEL, null)
            val editor = preferences.edit().putBoolean(KEY_MODEL_DEFAULT_MIGRATED, true)
            if (currentModel.isNullOrBlank() || currentModel == LEGACY_DEFAULT_MODEL) {
                editor.putString(KEY_MODEL, DEFAULT_MODEL)
            }
            check(editor.commit()) { "Could not update the default Gemini model selection." }
        }
        if (!preferences.getBoolean(KEY_MODEL_DEFAULT_MIGRATED_V3, false)) {
            val currentModel = preferences.getString(KEY_MODEL, null)
            val editor = preferences.edit().putBoolean(KEY_MODEL_DEFAULT_MIGRATED_V3, true)
            if (currentModel.isNullOrBlank() || currentModel == LEGACY_DEFAULT_MODEL || currentModel == "gemini-3.8-flash") {
                editor.putString(KEY_MODEL, DEFAULT_MODEL)
            }
            check(editor.commit()) { "Could not upgrade the Gemini model recommendation." }
        }
    }

    fun saveApiKey(value: String) {
        val secret = value.trim()
        require(secret.length in 8..4096) { "Enter a valid Gemini API key." }
        val encrypted = protector.encrypt(secret.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        check(preferences.edit()
            .putString(KEY_API_KEY, encoded)
            .putBoolean(KEY_MODEL_VERIFIED, false)
            .commit()
        ) {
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
                .putBoolean(KEY_MODEL_VERIFIED, false)
                .putBoolean(KEY_ALLOW_PERSONAL, false)
                .commit()
        ) { "Could not remove the saved Gemini API key." }
    }

    fun modelId(): String = preferences.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL

    fun setModelId(value: String) {
        val model = value.trim()
        require(MODEL_ID.matches(model)) { "Gemini model ID is invalid." }
        check(preferences.edit()
            .putString(KEY_MODEL, model)
            .putBoolean(KEY_MODEL_VERIFIED, true)
            .commit()
        ) {
            "Could not save the Gemini model selection."
        }
    }

    /** True only after the selected model was returned by this API key's catalogue. */
    fun isModelVerified(): Boolean = preferences.getBoolean(KEY_MODEL_VERIFIED, false)

    fun allowPersonalData(): Boolean = preferences.getBoolean(KEY_ALLOW_PERSONAL, false)

    fun setAllowPersonalData(allow: Boolean) {
        check(preferences.edit().putBoolean(KEY_ALLOW_PERSONAL, allow).commit()) {
            "Could not save the Gemini privacy setting."
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-4-carbon"
        private const val LEGACY_DEFAULT_MODEL = "gemini-2.5-flash"
        private const val KEY_MODEL_DEFAULT_MIGRATED = "model_default_migrated_v2"
        private const val KEY_MODEL_DEFAULT_MIGRATED_V3 = "model_default_migrated_v3"
        private const val KEY_API_KEY = "encrypted_api_key"
        private const val KEY_MODEL = "model_id"
        private const val KEY_MODEL_VERIFIED = "model_verified_for_api_key"
        private const val KEY_ALLOW_PERSONAL = "allow_personal_data"
        private const val KEY_PERSONAL_POLICY_MIGRATED = "personal_data_policy_v2"
        private val MODEL_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,79}$")
    }
}
