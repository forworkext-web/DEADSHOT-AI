package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CreatorNarrationEngineRouterTest {
    @Test fun autoRoutesBengaliToTinySwara() {
        assertEquals("tiny-swara", CreatorNarrationEngineRouter.resolve("auto", "bn"))
        assertEquals("tiny-swara", CreatorNarrationEngineRouter.resolve("auto", "bn-BD".substringBefore('-')))
    }

    @Test fun autoRoutesOtherMithiLanguagesToMithiTiny() {
        assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("auto", "hi"))
        assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("auto", "en"))
        assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("auto", "ta"))
    }

    @Test fun unsupportedLanguagesRemainOnOfflinePlatformRoute() {
        assertNull(CreatorNarrationEngineRouter.resolve("auto", "fr"))
        assertNull(CreatorNarrationEngineRouter.resolve("android-platform", "bn"))
    }

    @Test fun explicitMithiCanBeSelectedForBengali() {
        assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("mithi-tiny", "bn"))
    }

    @Test fun explicitEngineLanguageMismatchIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CreatorNarrationEngineRouter.resolve("tiny-swara", "hi")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CreatorNarrationEngineRouter.resolve("mithi-tiny", "fr")
        }
    }

    @Test fun unknownEngineIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            CreatorNarrationEngineRouter.resolve("fallback-maybe", "bn")
        }
    }
}
