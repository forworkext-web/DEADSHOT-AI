package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Qwen3ModelSpecTest {
    @Test fun modelIsTheSelectedQwen3OnePointSevenBQuantization() {
        assertEquals("qwen3-1.7b-q4km", Qwen3ModelSpec.MODEL_ID)
        assertEquals("Qwen3-1.7B-Q4_K_M.gguf", Qwen3ModelSpec.FILE_NAME)
        assertEquals(1_282_439_264L, Qwen3ModelSpec.SIZE_BYTES)
        assertEquals(4_096, Qwen3ModelSpec.MOBILE_CONTEXT_TOKENS)
        assertTrue(Qwen3ModelSpec.SHA256.matches(Regex("[a-f0-9]{64}")))
    }
}
