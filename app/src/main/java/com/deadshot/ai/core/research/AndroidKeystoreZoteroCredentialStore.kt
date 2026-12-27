package com.deadshot.ai.core.research

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Optional account connector. The app works without Zotero credentials; the API key is AES-GCM encrypted with Android Keystore. */
class AndroidKeystoreZoteroCredentialStore(context: Context) : ZoteroCredentialProvider {
    private val prefs = context.applicationContext.getSharedPreferences("deadshot_zotero", Context.MODE_PRIVATE)

    @Synchronized fun configure(userId: String, apiKey: String) {
        require(userId.matches(Regex("[0-9]{1,20}"))) { "Zotero user ID must be numeric." }
        require(apiKey.matches(Regex("[A-Za-z0-9]{20,64}"))) { "Zotero API key format is invalid." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString("user_id", userId)
            .putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).commit())
    }

    override fun credentials(): Pair<String, String>? = synchronized(this) {
        val user = prefs.getString("user_id", null) ?: return null
        val ciphertext = prefs.getString("ciphertext", null) ?: return null
        val iv = prefs.getString("iv", null) ?: return null
        val secret = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull() ?: return null
        user to secret
    }

    suspend fun testConnection(): Result<String> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val (userId, apiKey) = credentials() ?: throw IllegalStateException("Save Zotero credentials first.")
            val connection = java.net.URL("https://api.zotero.org/users/$userId/items/top?limit=1&format=json")
                .openConnection() as java.net.HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Zotero-API-Key", apiKey)
                connection.setRequestProperty("Zotero-API-Version", "3")
                val code = connection.responseCode
                check(code in 200..299) { "Zotero connection failed (HTTP $code)." }
                "CONNECTED · Zotero API accepted the encrypted credentials (HTTP $code)."
            } finally { connection.disconnect() }
        }
    }

    @Synchronized fun clear() {
        prefs.edit().clear().commit()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY_ALIAS) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    private companion object { const val KEY_ALIAS = "deadshot.zotero.api.v1" }
}

fun interface ZoteroCredentialProvider { fun credentials(): Pair<String, String>? }
