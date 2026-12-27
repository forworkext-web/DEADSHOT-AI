package com.deadshot.ai.core.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoEditPlanTest {
    @Test fun acceptsBoundedMobileEditPlan() {
        val plan = PhotoEditPlan(
            crop = NormalizedPhotoCrop(0.1f, 0.1f, 0.9f, 0.9f), rotationDegrees = 90,
            brightness = 0.15f, contrast = 1.1f, saturation = 0.9f, maxLongEdge = 2560
        )
        assertEquals(90, plan.rotationDegrees)
        assertEquals(2560, plan.maxLongEdge)
    }

    @Test fun rejectsInvalidCropAndRotation() {
        assertTrue(runCatching { NormalizedPhotoCrop(0.8f, 0f, 0.2f, 1f) }.isFailure)
        assertTrue(runCatching { PhotoEditPlan(rotationDegrees = 45) }.isFailure)
    }

    @Test fun rejectsUnsafeImageDimensionsAndColorAdjustments() {
        assertTrue(runCatching { PhotoEditPlan(maxLongEdge = 20_000) }.isFailure)
        assertTrue(runCatching { PhotoEditPlan(brightness = 2f) }.isFailure)
        assertTrue(runCatching { PhotoEditPlan(contrast = 3f) }.isFailure)
        assertTrue(runCatching { PhotoEditPlan(saturation = -1f) }.isFailure)
    }
}
