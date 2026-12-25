package com.deadshot.ai.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileIntelligenceTextExtractorTest {
    @Test
    fun cleanTextRemovesHtmlAndPreservesBengaliAndEnglish() {
        val cleaned = FileIntelligenceTextExtractor.cleanHtml(
            "<html><style>secret{display:none}</style><body>বাংলা report &amp; English</body></html>"
        )
        assertTrue(cleaned.contains("বাংলা"))
        assertTrue(cleaned.contains("report & English"))
        assertTrue(!cleaned.contains("display:none"))
    }

    @Test
    fun plainTextPreservesCodeLikeMarkup() {
        val cleaned = FileIntelligenceTextExtractor.cleanText("Use List<T> and Map<String, Int> in Kotlin.")
        assertTrue(cleaned.contains("List<T>"))
        assertTrue(cleaned.contains("Map<String, Int>"))
    }

    @Test
    fun relevanceScoreRewardsMatchedTermsAndFrequency() {
        val focused = FileIntelligenceTextExtractor.score("invoice payment", "invoice payment invoice paid")
        val weak = FileIntelligenceTextExtractor.score("invoice payment", "invoice unrelated words")
        assertTrue(focused > weak)
        assertEquals(0, FileIntelligenceTextExtractor.score("missing phrase", "nothing relevant here"))
    }

    @Test
    fun excerptContainsMatchingTermAndIsBounded() {
        val text = ("unrelated text ".repeat(50)) + "invoice due date 2026-12-25 " + ("tail ".repeat(100))
        val excerpt = FileIntelligenceTextExtractor.excerpt("invoice", text)
        assertTrue(excerpt.contains("invoice"))
        assertTrue(excerpt.length <= 704)
    }

    @Test
    fun emptyQueryDoesNotProduceFalseRelevance() {
        assertEquals(0, FileIntelligenceTextExtractor.score("   ", "any document content"))
    }
}
