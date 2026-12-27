package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelMemoryBudgetTest {
    private val mib = 1024L * 1024L

    @Test fun defaultAdmissionUsesTheSmallestNativeContext() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        val minimum = LocalModelMemoryBudget.requiredRamBytes(modelBytes)
        val explicitMinimum = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 2_048)
        assertEquals(explicitMinimum, minimum)
        assertTrue(minimum > modelBytes)
    }

    @Test fun contextMemoryBudgetIncreasesWithContextSize() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        val twoK = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 2_048)
        val threeK = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 3_072)
        val fourK = LocalModelMemoryBudget.requiredRamBytes(modelBytes, 4_096)
        assertTrue(fourK > threeK)
        assertTrue(threeK > twoK)
        assertEquals(128L * mib, fourK - twoK)
    }

    @Test fun minimumFloorProtectsSmallModels() {
        assertEquals(512L * mib, LocalModelMemoryBudget.requiredRamBytes(100L * mib, 2_048))
    }

    @Test fun rejectsUnsupportedContextSizes() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        assertTrue(runCatching { LocalModelMemoryBudget.requiredRamBytes(modelBytes, 1_024) }.isFailure)
        assertTrue(runCatching { LocalModelMemoryBudget.requiredRamBytes(modelBytes, 8_192) }.isFailure)
    }
}
