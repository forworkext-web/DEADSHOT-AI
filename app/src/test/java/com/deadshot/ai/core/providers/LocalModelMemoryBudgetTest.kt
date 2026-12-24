package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelMemoryBudgetTest {
    private val mib = 1024L * 1024L

    @Test
    fun qwen3OnePointSevenBModelRequiresMoreThanTheOldCompactModelBudget() {
        val modelBytes = Qwen3ModelSpec.SIZE_BYTES
        val required = LocalModelMemoryBudget.requiredRamBytes(modelBytes)

        assertTrue(required > 1_400L * mib)
        assertTrue(1_600L * mib >= required)
        assertTrue(640L * mib < required)
    }

    @Test
    fun minimumFloorProtectsSmallerModels() {
        assertEquals(512L * mib, LocalModelMemoryBudget.requiredRamBytes(200L * mib))
    }
}
