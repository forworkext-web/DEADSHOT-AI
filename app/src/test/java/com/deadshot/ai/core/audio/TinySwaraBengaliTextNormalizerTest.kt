package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TinySwaraBengaliTextNormalizerTest {
    @Test fun normalizesCanonicalUnicodeWithoutChangingBengaliMeaning() {
        val decomposed = "কা\u09BEম"
        assertEquals("কাম", TinySwaraBengaliTextNormalizer.normalize(decomposed))
    }

    @Test fun collapsesWhitespaceAndTrimsBoundaries() {
        assertEquals(
            "আমি ভালো আছি।",
            TinySwaraBengaliTextNormalizer.normalize("  আমি\tভালো  আছি।\n")
        )
    }

    @Test fun preservesBengaliJoinControlsAndPunctuation() {
        val text = "ক্\u200Dষ! (বাংলা), ১২৩।"
        assertEquals(text, TinySwaraBengaliTextNormalizer.normalize(text))
    }

    @Test fun rejectsBlankText() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraBengaliTextNormalizer.normalize(" \n\t ")
        }
    }

    @Test fun rejectsNulAndUnsupportedControls() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraBengaliTextNormalizer.normalize("বাংলা\u0000")
        }
    }

    @Test fun rejectsOverlongInputBeforeG2p() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraBengaliTextNormalizer.normalize("ক".repeat(TinySwaraBengaliTextNormalizer.MAX_INPUT_CODE_POINTS + 1))
        }
    }
}
