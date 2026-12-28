package com.deadshot.ai

import com.arm.aichat.NativeModelLoadException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeModelLoadExceptionTest {
    @Test fun nativeLoadCodeIsPreservedWithoutClaimingArchitectureWasTheCause() {
        val error = NativeModelLoadException(1)
        assertEquals(1, error.nativeCode)
        assertTrue(error.message.orEmpty().contains("native load code 1"))
        assertFalse(error.message.orEmpty().contains("unsupported architecture"))
    }
}
