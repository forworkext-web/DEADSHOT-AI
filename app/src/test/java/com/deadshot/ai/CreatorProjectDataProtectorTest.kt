package com.deadshot.ai

import com.deadshot.ai.core.workflow.AesGcmCreatorProjectDataProtector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class CreatorProjectDataProtectorTest {
    private fun protector() = AesGcmCreatorProjectDataProtector {
        SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
    }

    @Test
    fun encryptsAndDecryptsCheckpointPayloadLargerThanFormer250KbLimit() {
        val original = ByteArray(300_000) { (it % 251).toByte() }
        val encrypted = protector().encrypt(original)
        assertFalse(original.contentEquals(encrypted))
        assertArrayEquals(original, protector().decrypt(encrypted))
    }

    @Test
    fun authenticatedEncryptionRejectsTamperedCiphertext() {
        val encrypted = protector().encrypt("owner-approved workflow".toByteArray())
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 0x01).toByte()
        try {
            protector().decrypt(encrypted)
            fail("AES-GCM must reject modified ciphertext.")
        } catch (expected: Exception) {
            // Authentication failure is the expected fail-closed outcome.
        }
    }

    @Test
    fun rejectsPayloadBeyondTheTwoMegabyteMobileStorageBoundary() {
        try {
            protector().encrypt(ByteArray(2_000_001))
            fail("Oversized workflow content must remain bounded.")
        } catch (expected: IllegalArgumentException) {
            // The byte-size safety ceiling remains active.
        }
    }
}
