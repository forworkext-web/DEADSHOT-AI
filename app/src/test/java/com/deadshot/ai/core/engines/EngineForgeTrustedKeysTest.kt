package com.deadshot.ai.core.engines

import java.security.KeyPairGenerator
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineForgeTrustedKeysTest {
    @Test
    fun unconfiguredBuildTrustsNoProductionKeys() {
        assertTrue(EngineForgeTrustedKeys.fromBuildConfig("", "").isEmpty())
    }

    @Test
    fun validRsaPublicKeyIsPinnedUnderItsExactKeyId() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val encoded = Base64.getEncoder().encodeToString(pair.public.encoded)
        val trusted = EngineForgeTrustedKeys.fromBuildConfig("deadshot-release-2026", encoded)
        assertEquals(setOf("deadshot-release-2026"), trusted.keys)
        assertEquals(encoded, trusted.getValue("deadshot-release-2026"))
    }

    @Test
    fun partialOrMalformedTrustConfigurationFailsClosed() {
        assertTrue(runCatching {
            EngineForgeTrustedKeys.fromBuildConfig("deadshot-release-2026", "")
        }.isFailure)
        assertTrue(runCatching {
            EngineForgeTrustedKeys.fromBuildConfig("bad key id", "AAAA")
        }.isFailure)
        assertTrue(runCatching {
            EngineForgeTrustedKeys.fromBuildConfig("deadshot-release-2026", "not-base64!")
        }.isFailure)
    }
}
