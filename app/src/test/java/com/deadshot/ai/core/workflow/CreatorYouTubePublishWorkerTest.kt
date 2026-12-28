package com.deadshot.ai.core.workflow

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorYouTubePublishWorkerTest {
    @Test
    fun directIoFailureIsRetryable() {
        assertTrue(IOException("socket closed").hasIoCause())
    }

    @Test
    fun wrappedIoFailureIsRetryable() {
        val failure = IllegalStateException(
            "Upload outcome is uncertain.",
            IOException("connection reset")
        )
        assertTrue(failure.hasIoCause())
    }

    @Test
    fun permissionAndApiValidationFailuresAreNotRetryable() {
        assertFalse(IllegalStateException("Missing OAuth scope").hasIoCause())
        assertFalse(IllegalArgumentException("Invalid metadata").hasIoCause())
    }

    @Test
    fun nestedCauseChainIsInspected() {
        val failure = IllegalStateException(
            "outer",
            RuntimeException("middle", IOException("timeout"))
        )
        assertTrue(failure.hasIoCause())
    }
}
