package com.deadshot.ai.core.agent

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskWorkerTest {
    @Test
    fun directAndWrappedIoErrorsAreTransient() {
        assertTrue(IOException("socket timeout").hasTransientIoCause())
        assertTrue(IllegalStateException("model transport", IOException("connection reset")).hasTransientIoCause())
    }

    @Test
    fun validationAndPermissionErrorsAreTerminal() {
        assertFalse(IllegalArgumentException("invalid agent id").hasTransientIoCause())
        assertFalse(SecurityException("approval required").hasTransientIoCause())
    }

    @Test
    fun nestedIoCauseIsDetectedWithoutRetryingArbitraryRuntimeErrors() {
        val io = IllegalStateException("outer", RuntimeException("inner", IOException("disk unavailable")))
        val invalid = IllegalStateException("outer", IllegalArgumentException("bad task"))
        assertTrue(io.hasTransientIoCause())
        assertFalse(invalid.hasTransientIoCause())
    }
}
