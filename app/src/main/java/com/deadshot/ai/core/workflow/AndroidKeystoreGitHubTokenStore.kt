package com.deadshot.ai.core.workflow

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted, short-lived GitHub Actions token storage.
 *
 * OAuth must obtain the token with repository-scoped Actions: write permission
 * and call store(). The token is never placed in WorkManager input or logs.
 * This class deliberately does not implement OAuth or request permissions.
 */
class AndroidKeystoreGitHubTokenStore(
    context: Context,
    private val now: () -> Long = System::currentTimeMillis
) : CodingEngineGitHubTokenProvider {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun store(accessToken: String, expiresAtEpochMillis: Long) {
        require(accessToken.isNotBlank() && accessToken.length <= MAX_TOKEN_CHARS) {
            "GitHub access token is empty or exceeds the supported size."
        }
        require(isGitHubTokenFresh(expiresAtEpochMillis, now())) {
            "GitHub access token must remain valid for at least one minute."
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(accessToken.toByteArray(Charsets.UTF_8))
        val committed = preferences.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putLong(KEY_EXPIRY, expiresAtEpochMillis)
            .commit()
        check(committed) { "Could not securely persist the GitHub access token." }
    }

    override suspend fun accessToken(): String? = synchronized(this) {
        val expiry = preferences.getLong(KEY_EXPIRY, 0L)
        if (!isGitHubTokenFresh(expiry, now())) {
            clearStoredValue()
            return null
        }
        val ciphertext = preferences.getString(KEY_CIPHERTEXT, null) ?: return null
        val iv = preferences.getString(KEY_IV, null) ?: run {
            clearStoredValue()
            return null
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(iv, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)), Charsets.UTF_8)
                .takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            // A corrupt or invalidated key must fail closed; never return stale plaintext.
            clearStoredValue()
            null
        }
    }

    @Synchronized
    fun clear() {
        clearStoredValue()
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun clearStoredValue() {
        preferences.edit()
            .remove(KEY_CIPHERTEXT)
            .remove(KEY_IV)
            .remove(KEY_EXPIRY)
            .commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "deadshot.github.actions.token.v1"
        const val PREFERENCES = "deadshot_github_actions_token"
        const val KEY_CIPHERTEXT = "ciphertext"
        const val KEY_IV = "iv"
        const val KEY_EXPIRY = "expires_at"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val MAX_TOKEN_CHARS = 8192
        const val MIN_VALIDITY_MS = 60_000L
    }
}

internal fun isGitHubTokenFresh(expiresAtEpochMillis: Long, nowEpochMillis: Long): Boolean =
    expiresAtEpochMillis > nowEpochMillis + 60_000L
