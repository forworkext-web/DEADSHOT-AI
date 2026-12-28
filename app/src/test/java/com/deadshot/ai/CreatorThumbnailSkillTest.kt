package com.deadshot.ai

import com.deadshot.ai.core.skills.ThumbnailCopyFactory
import com.deadshot.ai.core.skills.ThumbnailVisualStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorThumbnailSkillTest {
    @Test
    fun fallbackProducesExactlyThreeDistinctLocalDesignConcepts() {
        val concepts = ThumbnailCopyFactory.fallback("How the Sundarbans protects coastal communities")

        assertEquals(3, concepts.size)
        assertEquals(
            listOf(
                ThumbnailVisualStyle.ORBITAL,
                ThumbnailVisualStyle.EDITORIAL,
                ThumbnailVisualStyle.SIGNAL
            ),
            concepts.map { it.style }
        )
        assertEquals(3, concepts.map { it.headline }.distinct().size)
        assertTrue(concepts.all { it.subtitle.contains("Sundarbans") })
    }

    @Test
    fun validQwenCopyIsBoundedAndUsesThreeDistinctHeadlines() {
        val raw = """{"title":"Inside the Sundarbans","description":"A documentary about coastal resilience.","hashtags":["#Sundarbans","#Science"],"concepts":[{"headline":"THE GREEN SHIELD","subtitle":"How mangroves protect the coast"},{"headline":"WHEN THE SEA RISES","subtitle":"A closer look at coastal resilience"},{"headline":"NATURE'S DEFENCE","subtitle":"The hidden power of mangrove forests"}]}"""

        val (metadata, concepts) = ThumbnailCopyFactory.parseOrFallback(
            raw,
            "How the Sundarbans protects coastal communities"
        )

        assertEquals(3, concepts.size)
        assertEquals("Inside the Sundarbans", metadata.optString("title"))
        assertEquals(3, concepts.map { it.headline }.distinct().size)
        assertTrue(concepts.all { it.headline.length <= 54 && it.subtitle.length <= 84 })
    }

    @Test
    fun malformedOrDuplicateModelCopyUsesSafeFallbackWithoutInventingMetrics() {
        val (metadata, concepts) = ThumbnailCopyFactory.parseOrFallback(
            """{"title":"Topic","concepts":[{"headline":"SAME","subtitle":"One"},{"headline":"SAME","subtitle":"Two"},{"headline":"Third","subtitle":"Three"}]}""",
            "The history of the Sundarbans"
        )

        assertEquals(3, concepts.size)
        assertEquals(3, concepts.map { it.headline }.distinct().size)
        assertTrue(metadata.has("copy_fallback_reason"))
        assertTrue(!metadata.has("ctr"))
        assertTrue(!metadata.has("competitor_score"))
    }
}
