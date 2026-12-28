package com.deadshot.ai.core.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangedFrameOcrCoordinatorTest {
    @Test fun analysesTheNewestChangedFrameAndWipesOwnedBuffers() = runBlocking {
        var sharing = true
        var timestamp = 100L
        var latest = byteArrayOf(1, 2, 3)
        val published = CompletableDeferred<String>()
        val coordinator = ChangedFrameOcrCoordinator(
            scope = this,
            isSharing = { sharing },
            latestFrameCopy = { latest.copyOf() },
            latestFrameTimestamp = { timestamp },
            recognize = { frame ->
                assertTrue(frame.any { it.toInt() != 0 })
                LocalScreenOcrResult("frame-${frame[0]}", 90, "eng")
            },
            publish = { published.complete(it.text) },
            publishError = { throw AssertionError(it) }
        )
        val incoming = byteArrayOf(8, 8)
        coordinator.onChangedFrame(incoming)
        assertArrayEquals(byteArrayOf(0, 0), incoming)
        assertEquals("frame-1", withTimeout(2_000) { published.await() })
        sharing = false
    }

    @Test fun dropsAnOlderOcrResultWhenANewerFrameArrives() = runBlocking {
        var timestamp = 100L
        var latest = byteArrayOf(1)
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val published = CompletableDeferred<String>()
        val coordinator = ChangedFrameOcrCoordinator(
            scope = this,
            isSharing = { true },
            latestFrameCopy = { latest.copyOf() },
            latestFrameTimestamp = { timestamp },
            recognize = { frame ->
                val value = frame[0].toInt()
                if (value == 1) {
                    firstStarted.complete(Unit)
                    releaseFirst.await()
                }
                LocalScreenOcrResult("frame-$value", 90, "eng")
            },
            publish = { published.complete(it.text) },
            publishError = { throw AssertionError(it) }
        )
        coordinator.onChangedFrame(byteArrayOf(1))
        firstStarted.await()
        latest = byteArrayOf(2)
        timestamp = 200L
        coordinator.onChangedFrame(byteArrayOf(2))
        releaseFirst.complete(Unit)
        assertEquals("frame-2", withTimeout(2_000) { published.await() })
    }
}
