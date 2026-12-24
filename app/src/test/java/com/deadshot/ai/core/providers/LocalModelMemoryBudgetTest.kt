package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelMemoryBudgetTest {
    private val mib = 1024L * 1024L

    @Test
    fun qwen3AdmissionReservesMemoryForFourKContext() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        val required = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 4_096)

        assertTrue(required > 1_700L * mib)
        assertTrue(1_800L * mib >= required)
        assertTrue(required > LocalModelMemoryBudget.requiredRamBytes(modelBytes, 2_048))
    }

    @Test
    fun lowerContextRequiresLessRamForTheSamePinnedModel() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        val fourK = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 4_096)
        val threeK = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 3_072)
        val twoK = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 2_048)

        assertTrue(fourK > threeK)
        assertTrue(threeK > twoK)
        assertEquals(64L * mib, fourK - twoK)
    }

    @Test
    fun minimumFloorProtectsSmallerModels() {
        assertEquals(640L * mib, LocalModelMemoryBudget.requiredRamBytes(200L * mib, 2_048))
    }

    @Test
    fun rejectsUnsupportedContextSizes() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        assertTrue(runCatching { LocalModelMemoryBudget.requiredRamBytes(modelBytes, 1_024) }.isFailure)
        assertTrue(runCatching { LocalModelMemoryBudget.requiredRamBytes(modelBytes, 8_192) }.isFailure)
    }
}
