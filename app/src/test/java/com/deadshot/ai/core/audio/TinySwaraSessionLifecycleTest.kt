package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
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
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val nativeClosed = CountDownLatch(1)
        val inference = Thread {
            lifecycle.withSession {
                entered.countDown()
                release.await()
            }
        }
        var closer: Thread? = null
        inference.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            closer = Thread { lifecycle.close { nativeClosed.countDown() } }
            closer.start()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!lifecycle.isClosed && System.nanoTime() < deadline) Thread.yield()
            assertTrue(lifecycle.isClosed)
            assertFalse(nativeClosed.await(150, TimeUnit.MILLISECONDS))
            assertThrows(IllegalStateException::class.java) {
                lifecycle.withSession { Unit }
            }
        } finally {
            release.countDown()
            inference.join(5_000)
            closer?.join(5_000)
        }
        assertTrue(nativeClosed.await(1, TimeUnit.SECONDS))
        assertFalse(inference.isAlive)
        assertFalse(closer?.isAlive ?: false)
    }

    @Test fun closeIsIdempotent() {
        val lifecycle = TinySwaraSessionLifecycle()
        var count = 0
        lifecycle.close { count++ }
        lifecycle.close { count++ }
        assertTrue(lifecycle.isClosed)
        assertEquals(1, count)
    }
}
