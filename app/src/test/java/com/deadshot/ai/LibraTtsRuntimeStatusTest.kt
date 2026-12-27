package com.deadshot.ai

import com.deadshot.ai.core.audio.LibraTtsPhase
import com.deadshot.ai.core.audio.LibraTtsRuntimeStatusStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraTtsRuntimeStatusTest {
    @Test
    fun downloadProgressUsesActualBytesAndCapsAtTotal() {
        LibraTtsRuntimeStatusStore.downloading(250L, 1_000L)
        val halfway = LibraTtsRuntimeStatusStore.state.value
        assertEquals(LibraTtsPhase.DOWNLOADING, halfway.phase)
        assertEquals(25, halfway.progressPercent)
        assertEquals(25, halfway.downloadPercent)

        LibraTtsRuntimeStatusStore.downloading(1_500L, 1_000L)
        assertEquals(100, LibraTtsRuntimeStatusStore.state.value.progressPercent)
        assertEquals(1_000L, LibraTtsRuntimeStatusStore.state.value.downloadedBytes)
    }

    @Test
    fun loadingProgressOnlyAdvancesAfterCompletedPhases() {
        LibraTtsRuntimeStatusStore.beginLoading()
        assertEquals(0, LibraTtsRuntimeStatusStore.state.value.progressPercent)
        assertTrue(LibraTtsRuntimeStatusStore.state.value.isIndeterminate)

        val phases = listOf(
            LibraTtsPhase.VERIFYING_ASSETS,
            LibraTtsPhase.LOADING_TALKER,
            LibraTtsPhase.LOADING_PREDICTOR,
            LibraTtsPhase.LOADING_DECODER,
            LibraTtsPhase.INITIALIZING_FRONTEND,
            LibraTtsPhase.WARMING_UP
        )
        phases.forEach { phase ->
            LibraTtsRuntimeStatusStore.phaseStarted(phase)
            val beforeComplete = LibraTtsRuntimeStatusStore.state.value.progressPercent
            LibraTtsRuntimeStatusStore.phaseCompleted(phase)
            assertTrue(LibraTtsRuntimeStatusStore.state.value.progressPercent >= beforeComplete)
        }

        assertEquals(LibraTtsPhase.READY, LibraTtsRuntimeStatusStore.state.value.phase)
        assertEquals(100, LibraTtsRuntimeStatusStore.state.value.progressPercent)
        assertFalse(LibraTtsRuntimeStatusStore.state.value.isIndeterminate)
    }

    @Test
    fun failureIsVisibleAndDoesNotClaimReady() {
        LibraTtsRuntimeStatusStore.failed("test failure")
        assertEquals(LibraTtsPhase.ERROR, LibraTtsRuntimeStatusStore.state.value.phase)
        assertEquals("test failure", LibraTtsRuntimeStatusStore.state.value.errorMessage)
        assertFalse(LibraTtsRuntimeStatusStore.state.value.isIndeterminate)
        LibraTtsRuntimeStatusStore.reset()
    }
}
