package com.deadshot.ai.core.media

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Per-install worker endpoint and HMAC key; neither is embedded in BuildConfig or APK assets. */
class AndroidKeystoreMediaWorkerConfig(context: Context) : MediaWorkerSecretProvider {
    private val prefs = context.applicationContext.getSharedPreferences("deadshot_media_worker", Context.MODE_PRIVATE)

    @Synchronized fun configure(endpoint: String, secret: ByteArray, tlsPinSha256: String? = null) {
        val uri = java.net.URI(endpoint)
        require(uri.scheme == "https" && uri.host != null && (uri.path.isNullOrEmpty() || uri.path == "/") && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Media worker endpoint must be a clean HTTPS URL."
        }
        require(secret.size >= 32) { "Worker HMAC key must be at least 256 bits." }
        val pin = tlsPinSha256.orEmpty().replace(":", "").lowercase()
        require(pin.matches(Regex("[a-f0-9]{64}"))) {
            "A TLS certificate SHA-256 fingerprint from the self-hosted worker is required."
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(secret)
        check(prefs.edit().putString("endpoint", endpoint.trimEnd('/'))
            .putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("tls_pin_sha256", pin.takeIf { it.isNotBlank() }).commit())
    }

    fun endpoint(): String? = prefs.getString("endpoint", null)

    fun tlsPinSha256(): String? = prefs.getString("tls_pin_sha256", null)

    @Synchronized override fun secret(): ByteArray {
        val ciphertext = prefs.getString("ciphertext", null) ?: return ByteArray(0)
        val iv = prefs.getString("iv", null) ?: return ByteArray(0)
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP))
        }.getOrElse { ByteArray(0) }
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

    private companion object { const val KEY_ALIAS = "deadshot.media.worker.hmac.v1" }
}
