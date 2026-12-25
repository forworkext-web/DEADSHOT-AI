package com.deadshot.ai

import com.deadshot.ai.core.audio.CreatorNarrationText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorNarrationTextTest {
    @Test
    fun removesCommonMarkdownFormattingWithoutDroppingSpokenText() {
        val actual = CreatorNarrationText.normalize(
            "# Chapter One\n\n- Venus is hot.\n**Its atmosphere is dense.**"
        )
        assertTrue(actual.contains("Chapter One"))
        assertTrue(actual.contains("Venus is hot."))
        assertTrue(actual.contains("Its atmosphere is dense."))
        assertFalse(actual.contains("**"))
    }

    @Test
    fun chunksLongScriptWithinRequestedLimitAndPreservesContent() {
        val sentence = "Venus has a very dense atmosphere. "
        val input = sentence.repeat(250)
        val chunks = CreatorNarrationText.chunk(input, 300)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 300 })
        assertEquals(input.trim(), chunks.joinToString(" "))
    }

    @Test
    fun normalizesUnicodeToCanonicalNfc() {
        val decomposed = "Cafe\\u0301"
        assertEquals("Café", CreatorNarrationText.normalize(decomposed))
    }

    @Test
    fun chunksBengaliAtDandaAndNeverSplitSurrogatePairs() {
        val bengali = "বাংলা বাক্য সম্পূর্ণ। ".repeat(30)
        val chunks = CreatorNarrationText.chunk(bengali, 120)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 120 })
        assertEquals(bengali.trim(), chunks.joinToString(" "))

        val supplementary = "A".repeat(99) + "😀" + " word.".repeat(40)
        val unicodeChunks = CreatorNarrationText.chunk(supplementary, 100)
        assertTrue(unicodeChunks.all { chunk ->
            chunk.indices.all { index ->
                val current = chunk[index]
                (!Character.isHighSurrogate(current) ||
                    (index + 1 < chunk.length && Character.isLowSurrogate(chunk[index + 1]))) &&
                    (!Character.isLowSurrogate(current) ||
                        (index > 0 && Character.isHighSurrogate(chunk[index - 1])))
            }
        })
        assertEquals(supplementary.trim(), unicodeChunks.joinToString(" "))
    }

    @Test
    fun emptyTextProducesNoChunksAndInvalidChunkSizeIsRejected() {
        assertTrue(CreatorNarrationText.chunk("  ", 300).isEmpty())
        try {
            CreatorNarrationText.chunk("Valid text.", 20)
            throw AssertionError("Small chunk sizes must be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("too small"))
        }
    }
}
