package com.deadshot.ai.core.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class Qwen3DownloadStorageBudgetTest {
    @Test
    fun freshDownloadRequiresFullModelPlusSafetyHeadroom() {
        assertEquals(1_100L, Qwen3DownloadStorageBudget.requiredFreeBytes(1_000L, 0L, 100L))
    }

    @Test
    fun resumedDownloadRequiresOnlyRemainingBytesPlusSafetyHeadroom() {
        assertEquals(350L, Qwen3DownloadStorageBudget.requiredFreeBytes(1_000L, 750L, 100L))
    }

    @Test
    fun completePartialRequiresOnlySafetyHeadroom() {
        assertEquals(100L, Qwen3DownloadStorageBudget.requiredFreeBytes(1_000L, 1_000L, 100L))
    }

    @Test
    fun serverIgnoringRangeUsesFreeSpaceAfterThePartialIsTruncated() {
        assertEquals(
            1_100L,
            Qwen3DownloadStorageBudget.availableBytesAfterDiscardingPartial(350L, 750L)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeFreeSpaceWhenCalculatingRestartCapacity() {
        Qwen3DownloadStorageBudget.availableBytesAfterDiscardingPartial(-1L, 100L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPartialLargerThanPinnedModel() {
        Qwen3DownloadStorageBudget.requiredFreeBytes(1_000L, 1_001L, 100L)
    }
}
