package com.deadshot.ai.core.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class Qwen3LoadGateTest {
    @Test
    fun concurrentChatAndSecurityRequestsShareOneNativeLoad() = runBlocking {
        val mutex = Mutex()
        val loaded = AtomicBoolean(false)
        val loadCount = AtomicInteger(0)

        List(12) {
            async(Dispatchers.Default) {
                mutex.withLoadedModelGuard({ loaded.get() }) {
                    loadCount.incrementAndGet()
                    delay(20)
                    loaded.set(true)
                }
            }
        }.awaitAll()

        assertEquals(1, loadCount.get())
        assertTrue(loaded.get())
    }

    @Test
    fun failedLoadDoesNotPoisonGateAndCanBeRetried() = runBlocking {
        val mutex = Mutex()
        val loaded = AtomicBoolean(false)
        val loadCount = AtomicInteger(0)

        val first = runCatching {
            mutex.withLoadedModelGuard({ loaded.get() }) {
                loadCount.incrementAndGet()
                throw IOException("simulated native load failure")
            }
        }
        assertTrue(first.isFailure)
        assertFalse(loaded.get())

        mutex.withLoadedModelGuard({ loaded.get() }) {
            loadCount.incrementAndGet()
            loaded.set(true)
        }

        assertEquals(2, loadCount.get())
        assertTrue(loaded.get())
    }

    @Test
    fun explicitUnloadAllowsTheNextRequestToLoadAgain() = runBlocking {
        val mutex = Mutex()
        val loaded = AtomicBoolean(false)
        val loadCount = AtomicInteger(0)
        repeat(2) {
            mutex.withLoadedModelGuard({ loaded.get() }) {
                loadCount.incrementAndGet()
                loaded.set(true)
            }
            loaded.set(false)
        }
        assertEquals(2, loadCount.get())
    }
}
