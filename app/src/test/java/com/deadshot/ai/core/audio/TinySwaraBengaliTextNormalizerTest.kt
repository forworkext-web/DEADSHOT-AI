package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class TinySwaraBengaliTextNormalizerTest {
    @Test fun appliesNfkcToMixedBengaliAndLatinText() {
        assertEquals("বাংলা é", TinySwaraBengaliTextNormalizer.normalize("বাংলা e\u0301"))
    }

    @Test fun collapsesWhitespaceAndTrimsBoundaries() {
        assertEquals(
            "আমি ভালো আছি।",
            TinySwaraBengaliTextNormalizer.normalize("  আমি\tভালো  আছি।\n")
        )
    }

    @Test fun preservesBengaliJoinControlsAndPunctuation() {
        val text = "ক্\u200Dষ! (বাংলা), ১২৩।"
        assertEquals("ক্\u200Dষ! (বাংলা), ১২৩.", TinySwaraBengaliTextNormalizer.normalize(text))
    }

    @Test fun preservesBengaliCombiningMarks() {
        val text = "ড়, য়, ক্ষ, জ্ঞ"
        assertEquals(text, TinySwaraBengaliTextNormalizer.normalize(text))
    }

    @Test fun rejectsBlankTextAndUnsupportedControls() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            TinySwaraBengaliTextNormalizer.normalize(" \n\t ")
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            TinySwaraBengaliTextNormalizer.normalize("বাংলা\u0000")
        }
    }

    @Test fun rejectsOverlongInputBeforeG2p() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            TinySwaraBengaliTextNormalizer.normalize("ক".repeat(TinySwaraBengaliTextNormalizer.MAX_INPUT_CODE_POINTS + 1))
        }
    }
}
