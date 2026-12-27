package com.deadshot.ai.core.audio

import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CreatorNarrationEngineRouterTest {
    @Test fun automaticBengaliNarrationUsesAndroidSystemTts() {
        assertNull(CreatorNarrationEngineRouter.resolve("auto", "bn"))
    }

    @Test fun automaticMultilingualNarrationUsesAndroidSystemTts() {
        listOf("en", "hi", "ta", "fr").forEach { language ->
            assertNull(CreatorNarrationEngineRouter.resolve("auto", language))
        }
    }

    @Test fun explicitAndroidPlatformRouteIsAccepted() {
        assertNull(CreatorNarrationEngineRouter.resolve("android-platform", "bn"))
    }

    @Test fun retiredNeuralEnginesAreRejected() {
        listOf("tiny-swara", "mithi-tiny").forEach { engine ->
            assertThrows(IllegalArgumentException::class.java) {
                CreatorNarrationEngineRouter.resolve(engine, "bn")
            }
        }
    }

    @Test fun unknownEngineIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CreatorNarrationEngineRouter.resolve("fallback-maybe", "bn")
        }
    }

    @Test fun blankLanguageIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CreatorNarrationEngineRouter.resolve("auto", "")
        }
    }
}
