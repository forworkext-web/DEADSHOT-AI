package com.deadshot.ai.core.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPhotoInpaintingEngineTest {
    @Test fun fillsSmallMaskedObjectFromItsKnownSurroundings() {
        val background = 0xFF336699.toInt()
        val image = IntArray(25) { background }
        image[12] = 0xFFFF0000.toInt()
        val mask = FloatArray(25).also { it[12] = 0.99f }
        val result = LocalPhotoInpaintingEngine.removeMaskedRegion(
            sourceArgb = image, foregroundConfidence = mask, width = 5, height = 5
        )
        assertEquals(1, result.removedPixelCount)
        assertEquals(background, result.pixels[12])
        assertEquals(background, result.pixels[0])
    }

    @Test fun fillsCompactMultiPixelMaskWithoutChangingPixelsOutsideMask() {
        val background = 0xFF204060.toInt()
        val image = IntArray(49) { background }
        val mask = FloatArray(49)
        for (y in 2..4) for (x in 2..4) {
            val index = y * 7 + x
            image[index] = 0xFFFF0000.toInt()
            mask[index] = 0.95f
        }
        val result = LocalPhotoInpaintingEngine.removeMaskedRegion(image, mask, 7, 7)
        assertEquals(9, result.removedPixelCount)
        assertEquals(background, result.pixels[3 * 7 + 3])
        assertEquals(background, result.pixels[0])
    }

    @Test fun refusesMasksThatWouldEraseMostOfThePhotograph() {
        val image = IntArray(16) { 0xFF112233.toInt() }
        val mask = FloatArray(16) { if (it < 12) 0.99f else 0f }
        assertTrue(runCatching {
            LocalPhotoInpaintingEngine.removeMaskedRegion(image, mask, 4, 4)
        }.isFailure)
    }

    @Test fun refusesDisconnectedMasksWithoutKnownBoundary() {
        val image = IntArray(9) { 0xFF112233.toInt() }
        val mask = FloatArray(9) { 0.99f }
        assertTrue(runCatching {
            LocalPhotoInpaintingEngine.removeMaskedRegion(image, mask, 3, 3)
        }.isFailure)
    }
}
