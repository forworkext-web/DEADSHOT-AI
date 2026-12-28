package com.deadshot.ai

import com.arm.aichat.NativeModelLoadException
import com.arm.aichat.NativeModelPrepareException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeModelLoadExceptionTest {
    @Test fun nativeContextPreparationFailureRetainsItsOwnCodeAndDiagnostic() {
        val error = NativeModelPrepareException(1, "failed to allocate KV cache")
        assertEquals(1, error.nativeCode)
        assertTrue(error.message.orEmpty().contains("native prepare code 1"))
        assertTrue(error.message.orEmpty().contains("failed to allocate KV cache"))
    }

    @Test fun nativeLoadCodeAndCapturedDiagnosticArePreservedWithoutMislabelingCause() {
        val error = NativeModelLoadException(1, "unknown tensor type")
        assertEquals(1, error.nativeCode)
        assertTrue(error.message.orEmpty().contains("native load code 1"))
        assertTrue(error.message.orEmpty().contains("unknown tensor type"))
        assertFalse(error.message.orEmpty().contains("unsupported architecture"))
    }
}
