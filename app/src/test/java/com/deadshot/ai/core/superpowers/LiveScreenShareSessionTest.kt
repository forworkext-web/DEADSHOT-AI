package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.device.LiveScreenShareSession
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveScreenShareSessionTest {
    @Test
    fun screenShareStateIsInactiveAtStartAndClearedWhenSharingStops() {
        LiveScreenShareSession.markStopped()
        assertFalse(LiveScreenShareSession.isActive)
        LiveScreenShareSession.markStarted()
        assertTrue(LiveScreenShareSession.isActive)
        LiveScreenShareSession.markStopped()
        assertFalse(LiveScreenShareSession.isActive)
        assertFalse(LiveScreenShareSession.state.value.active)
    }

    @Test
    fun latestFrameIsMemoryOnlyAndRemovedWhenSharingStops() {
        LiveScreenShareSession.markStarted()
        val frame = byteArrayOf(4, 5, 6)
        LiveScreenShareSession.publishFrame(frame)
        assertArrayEquals(byteArrayOf(4, 5, 6), requireNotNull(LiveScreenShareSession.latestFrameCopy()))

        LiveScreenShareSession.markStopped()
        assertNull(LiveScreenShareSession.latestFrameCopy())
        assertEquals(0, LiveScreenShareSession.state.value.lastOcrText.length)
    }

    @Test
    fun changedFramesAreDeliveredLocallyAndUnchangedFramesAreSkipped() {
        LiveScreenShareSession.markStarted()
        val delivered = mutableListOf<Long>()
        LiveScreenShareSession.setFrameConsumer { bytes, capturedAt ->
            delivered += capturedAt
            bytes.fill(0)
        }
        val firstSignature = IntArray(64)
        val first = byteArrayOf(1, 2, 3)
        LiveScreenShareSession.publishFrame(first, firstSignature)
        assertEquals(1, delivered.size)
        assertTrue(first.all { it == 0.toByte() })
        val firstChangedAt = LiveScreenShareSession.state.value.lastChangedFrameAtEpochMillis

        val unchanged = byteArrayOf(4, 5, 6)
        LiveScreenShareSession.publishFrame(unchanged, firstSignature.copyOf())
        assertEquals(1, delivered.size)
        assertTrue(unchanged.all { it == 0.toByte() })
        assertEquals(firstChangedAt, LiveScreenShareSession.state.value.lastChangedFrameAtEpochMillis)

        val changedSignature = firstSignature.copyOf()
        repeat(7) { changedSignature[it] = 80 }
        Thread.sleep(2)
        val changed = byteArrayOf(7, 8, 9)
        LiveScreenShareSession.publishFrame(changed, changedSignature)
        assertEquals(2, delivered.size)
        assertTrue(changed.all { it == 0.toByte() })
        assertTrue(LiveScreenShareSession.state.value.lastChangedFrameAtEpochMillis!! >= firstChangedAt!!)
        LiveScreenShareSession.setFrameConsumer(null)
        LiveScreenShareSession.markStopped()
    }

    @Test
    fun delayedOcrCannotRestoreScreenTextAfterTheOwnerStopsSharing() {
        LiveScreenShareSession.markStarted()
        LiveScreenShareSession.publishOcr("Visible screen text")
        assertEquals("Visible screen text", LiveScreenShareSession.state.value.lastOcrText)

        LiveScreenShareSession.markStopped()
        LiveScreenShareSession.publishOcr("Late OCR result")
        assertEquals("", LiveScreenShareSession.state.value.lastOcrText)
    }
}
