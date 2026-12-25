package com.deadshot.ai.core.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class TinySwaraSessionLifecycleTest {
    @Test
    fun closeWaitsForActiveInferenceAndRejectsNewInference() {
        val lifecycle = TinySwaraSessionLifecycle()
        val inferenceEntered = CountDownLatch(1)
        val releaseInference = CountDownLatch(1)
        val sessionClosed = CountDownLatch(1)

        val inference = Thread {
            lifecycle.withSession {
                inferenceEntered.countDown()
                check(releaseInference.await(2, TimeUnit.SECONDS))
            }
        }
        inference.start()
        assertTrue(inferenceEntered.await(1, TimeUnit.SECONDS))

        val closer = Thread {
            lifecycle.close { sessionClosed.countDown() }
        }
        closer.start()

        // The native session must remain open while an inference owns the read lock.
        assertFalse(sessionClosed.await(100, TimeUnit.MILLISECONDS))
        releaseInference.countDown()

        assertTrue(sessionClosed.await(1, TimeUnit.SECONDS))
        inference.join(1_000)
        closer.join(1_000)
        assertFalse(inference.isAlive)
        assertFalse(closer.isAlive)
        assertTrue(lifecycle.isClosed)

        assertThrows(IllegalStateException::class.java) {
            lifecycle.withSession { Unit }
        }
    }

    @Test
    fun closeIsIdempotent() {
        val lifecycle = TinySwaraSessionLifecycle()
        var closeCount = 0

        lifecycle.close { closeCount++ }
        lifecycle.close { closeCount++ }

        assertTrue(lifecycle.isClosed)
        org.junit.Assert.assertEquals(1, closeCount)
    }
}
