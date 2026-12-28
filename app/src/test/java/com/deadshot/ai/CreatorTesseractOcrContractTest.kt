package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorTesseractDataStore
import org.junit.Assert.assertThrows
import org.junit.Test

class CreatorTesseractOcrContractTest {
    @Test
    fun acceptsSingleAndCombinedThreeLetterLanguageCodes() {
        CreatorTesseractDataStore.validateLanguage("eng")
        CreatorTesseractDataStore.validateLanguage("ben")
        CreatorTesseractDataStore.validateLanguage("eng+ben")
    }

    @Test
    fun rejectsPathsShellTextAndMalformedLanguageCodes() {
        listOf("../eng", "eng+../ben", "english", "ENG", "eng+", "+ben", "eng;rm").forEach { code ->
            assertThrows(IllegalArgumentException::class.java) {
                CreatorTesseractDataStore.validateLanguage(code)
            }
        }
    }
}
