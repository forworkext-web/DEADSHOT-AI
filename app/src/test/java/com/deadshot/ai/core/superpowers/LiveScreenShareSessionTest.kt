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
    fun visualConsentIsOffAtStartAndClearedWhenSharingStops() {
        LiveScreenShareSession.markStopped()
        LiveScreenShareSession.markStarted()
        assertFalse(LiveScreenShareSession.isCloudVisionConsentGranted)

        LiveScreenShareSession.setCloudVisionConsent(true)
        assertTrue(LiveScreenShareSession.isCloudVisionConsentGranted)

        LiveScreenShareSession.markStopped()
        assertFalse(LiveScreenShareSession.isCloudVisionConsentGranted)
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
    fun delayedOcrCannotRestoreScreenTextAfterTheOwnerStopsSharing() {
        LiveScreenShareSession.markStarted()
        LiveScreenShareSession.publishOcr("Visible screen text")
        assertEquals("Visible screen text", LiveScreenShareSession.state.value.lastOcrText)

        LiveScreenShareSession.markStopped()
        LiveScreenShareSession.publishOcr("Late OCR result")
        assertEquals("", LiveScreenShareSession.state.value.lastOcrText)
    }
}
