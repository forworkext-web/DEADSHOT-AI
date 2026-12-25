package com.deadshot.ai.core.engines

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Authenticates local source receipts with an app-install-bound Android Keystore
 * HMAC key. The repository cannot rewrite its execution state or source hash
 * without detection, even though the metadata JSON itself is app-private.
 */
object GitHubToolManifestIntegrity {
    private const val KEY_ALIAS = "deadshot.github.tool.manifest.hmac.v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    fun sign(manifest: JSONObject) {
        val signature = mac().doFinal(canonicalPayload(manifest).toByteArray(Charsets.UTF_8))
        manifest.put("manifestHmacSha256", Base64.getEncoder().withoutPadding().encodeToString(signature))
    }

    fun verify(manifest: JSONObject): Boolean = runCatching {
        val supplied = manifest.optString("manifestHmacSha256")
        require(supplied.isNotBlank())
        val key = loadExistingKey() ?: throw IllegalStateException("Android Keystore manifest key is unavailable.")
        val expected = Base64.getDecoder().decode(supplied)
        val actual = Mac.getInstance("HmacSHA256").apply { init(key) }
            .doFinal(canonicalPayload(manifest).toByteArray(Charsets.UTF_8))
        MessageDigest.isEqual(expected, actual)
    }.getOrDefault(false)

    private fun canonicalPayload(json: JSONObject): String {
        val capabilities = json.getJSONArray("capabilities").let { array ->
            buildList { for (index in 0 until array.length()) add(array.getString(index)) }
                .sorted()
                .joinToString(",")
        }
        return listOf(
            json.getInt("schemaVersion").toString(),
            json.getString("repository"),
            json.getString("sourceUrl"),
            json.getString("commitSha"),
            json.getString("licenseSpdx"),
            capabilities,
            json.getString("archiveSha256"),
            json.getString("sourceTreeSha256"),
            json.getInt("extractedFiles").toString(),
            json.getLong("extractedBytes").toString(),
            json.getLong("installedAtEpochMillis").toString(),
            json.getString("executionState"),
            json.optString("runtimeAdapter"),
            json.optString("runtimeCapability"),
            json.optString("runtimeEntryPoint"),
            json.getString("executionNotice")
        ).joinToString("\n")
    }

    private fun mac(): Mac {
        val key = loadOrCreateKey()
        return Mac.getInstance("HmacSHA256").apply { init(key) }
    }

    @Synchronized
    private fun loadExistingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
    }

    @Synchronized
    private fun loadOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            ).setDigests(KeyProperties.DIGEST_SHA256).build()
        )
        return generator.generateKey()
    }
}
