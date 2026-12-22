package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelMemoryBudgetTest {
    private val mib = 1024L * 1024L

    @Test
    fun modelAndWorkingSetPlusRuntimeHeadroomAreIncluded() {
        val modelBytes = 1_251L * mib
        val required = LocalModelMemoryBudget.requiredRamBytes(modelBytes)
        assertEquals(modelBytes + modelBytes / 16L + 256L * mib, required)
        assertTrue(1_700L * mib >= required)
    }

    @Test
    fun minimumFloorProtectsSmallerModels() {
        assertEquals(1_400L * mib, LocalModelMemoryBudget.requiredRamBytes(900L * mib))
    }

    @Test
    fun nonPositiveModelSizesAreRejected() {
        for (size in listOf(0L, -1L)) {
            try {
                LocalModelMemoryBudget.requiredRamBytes(size)
                throw AssertionError("Expected an invalid model size to be rejected.")
            } catch (_: IllegalArgumentException) {
                // Expected: fail closed for invalid size input.
            }
        }
    }
}
