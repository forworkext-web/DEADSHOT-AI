package com.deadshot.ai.core.agent

import android.content.Context
import android.util.Base64
import com.deadshot.ai.core.security.SecureVault
import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Encrypted replacement for the Board coordinator's former plaintext SharedPreferences.
 * Values are sealed independently with Android Keystore AES-GCM before persistence.
 */
class EncryptedBoardRuntimeStateStore(
    context: Context,
    private val preferencesName: String = "deadshot_board_runtime_encrypted",
    private val legacyPreferencesName: String = "deadshot_master_agent_runtime",
    private val vault: SecureVault = SecureVault("deadshot.board.runtime.state.aes.v1")
) {
    private val preferences = context.applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    private val legacy = context.applicationContext.getSharedPreferences(legacyPreferencesName, Context.MODE_PRIVATE)

    init {
        migrateLegacyPlaintext()
    }

    @Synchronized
    fun getString(key: String, defaultValue: String?): String? {
        val encoded = preferences.getString(storageKey(key), null) ?: return defaultValue
        val wrapper = JSONObject(encoded)
        val iv = Base64.decode(wrapper.getString(KEY_IV), Base64.NO_WRAP)
        val ciphertext = Base64.decode(wrapper.getString(KEY_DATA), Base64.NO_WRAP)
        return String(vault.decrypt(SecureVault.SealedValue(iv, ciphertext)), StandardCharsets.UTF_8)
    }

    fun edit(): Editor = Editor(this)

    private fun putEncrypted(values: Map<String, String>): Boolean {
        synchronized(this) {
            val editor = preferences.edit()
            values.forEach { (key, value) ->
                val sealed = vault.encrypt(value.toByteArray(StandardCharsets.UTF_8))
                val wrapper = JSONObject()
                    .put(KEY_IV, Base64.encodeToString(sealed.iv, Base64.NO_WRAP))
                    .put(KEY_DATA, Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP))
                editor.putString(storageKey(key), wrapper.toString())
            }
            return editor.commit()
        }
    }

    private fun migrateLegacyPlaintext() {
        synchronized(this) {
            val legacyValues = legacy.all.mapNotNull { (key, value) ->
                (value as? String)?.let { key to it }
            }
            if (legacyValues.isEmpty()) return
            val missing = legacyValues.filter { (key, _) -> preferences.getString(storageKey(key), null) == null }
                .toMap()
            check(missing.isEmpty() || putEncrypted(missing)) {
                "Could not encrypt legacy Board state; the original plaintext copy was retained."
            }
            // Remove the old unencrypted copy only after every value is safely encrypted.
            check(legacy.edit().clear().commit()) {
                "Encrypted Board state migrated, but the legacy plaintext copy could not be cleared."
            }
        }
    }

    private fun storageKey(key: String): String {
        require(key.isNotBlank() && key.length <= 96) { "Board state key is invalid." }
        return "sealed:$key"
    }

    class Editor internal constructor(private val store: EncryptedBoardRuntimeStateStore) {
        private val values = linkedMapOf<String, String>()

        fun putString(key: String, value: String): Editor {
            values[key] = value
            return this
        }

        fun commit(): Boolean = store.putEncrypted(values)
    }

    private companion object {
        const val KEY_IV = "iv"
        const val KEY_DATA = "data"
    }
}
