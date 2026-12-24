package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelMemoryBudgetTest {
    private val mib = 1024L * 1024L

    @Test
    fun functionGemma292MiBModelFitsThe640MiBAvailableRamExample() {
        val modelBytes = 292L * mib
        val required = LocalModelMemoryBudget.requiredRamBytes(modelBytes)
        assertEquals(512L * mib, required)
        assertTrue(640L * mib >= required)
    }

    @Test
    fun minimumFloorProtectsSmallerModels() {
        assertEquals(512L * mib, LocalModelMemoryBudget.requiredRamBytes(200L * mib))
    }
}
