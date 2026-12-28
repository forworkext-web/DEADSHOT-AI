package com.deadshot.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorTesseractOcrRequestRoutingTest {
    @Test
    fun explicitEnglishOcrRequestsRouteLocally() {
        assertTrue(isLocalOcrRequest("Please extract text from this image"))
        assertTrue(isLocalOcrRequest("Read the text in this image"))
        assertTrue(isLocalOcrRequest("What does this say?"))
        assertTrue(isLocalOcrRequest("Read what is written here"))
    }

    @Test
    fun explicitBengaliOcrRequestsRouteLocally() {
        assertTrue(isLocalOcrRequest("ছবির লেখা বের করো"))
        assertTrue(isLocalOcrRequest("ছবি থেকে লেখা পড়"))
        assertTrue(isLocalOcrRequest("এই ছবির লেখা পড়ে দাও"))
        assertTrue(isLocalOcrRequest("এখানে কী লেখা আছে"))
    }

    @Test
    fun generalVisualRequestsDoNotSilentlyBecomeOcr() {
        assertFalse(isLocalOcrRequest("Describe this image"))
        assertFalse(isLocalOcrRequest("What is happening in this picture?"))
    }
}
