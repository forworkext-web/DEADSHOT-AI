package com.deadshot.ai.core.engines

import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Loads only the public trust anchor compiled into this app build.
 * An unconfigured build deliberately trusts no production signing keys.
 */
object EngineForgeTrustedKeys {
    fun fromBuildConfig(keyId: String, publicKeyDerBase64: String): Map<String, String> {
        if (keyId.isBlank() && publicKeyDerBase64.isBlank()) return emptyMap()
        require(keyId.matches(Regex("^[A-Za-z0-9._-]{1,80}$"))) {
            "Engine Forge signing key ID is missing or invalid."
        }
        require(publicKeyDerBase64.isNotBlank() && publicKeyDerBase64.length <= 12_000) {
            "Engine Forge trusted public key is missing or too large."
        }
        val der = Base64.getDecoder().decode(publicKeyDerBase64)
        require(der.size in 128..8192) { "Engine Forge RSA public key DER has an invalid size." }
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        require(key.algorithm.equals("RSA", ignoreCase = true)) {
            "Engine Forge trust anchor must be an RSA public key."
        }
        return mapOf(keyId to Base64.getEncoder().encodeToString(der))
    }
}
