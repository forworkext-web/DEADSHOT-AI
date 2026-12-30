package com.deadshot.ai.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryToolsTest {
    @Test
    fun exactPhraseMatchRanksAboveLooseTokenOverlap() {
        val entries = listOf(
            MemoryEntry("a", "The project uses a local assistant and offline voice.", 10L, "general"),
            MemoryEntry("b", "DEADSHOT Master Brain must remain Qwen 3 1.7B.", 1L, "project")
        )
        val result = rankMemoryEntries(entries, "Qwen 3 1.7B", limit = 2, nowEpochMs = 20L)
        assertEquals("b", result.first().id)
    }

    @Test
    fun supportsBengaliAndEnglishTokensWithoutVectorModels() {
        val entries = listOf(
            MemoryEntry("bn", "ডেডশটের লোকাল মাস্টার ব্রেইন Qwen 3 থাকবে।", 10L, "প্রকল্প"),
            MemoryEntry("other", "Voice assistant uses offline speech recognition.", 20L, "audio")
        )
        val result = rankMemoryEntries(entries, "ডেডশট মাস্টার ব্রেইন", limit = 2, nowEpochMs = 30L)
        assertEquals("bn", result.first().id)
    }

    @Test
    fun outputRespectsCountAndCharacterBudgets() {
        val entries = listOf(
            MemoryEntry("a", "DEADSHOT uses Qwen master brain.", 10L, "project"),
            MemoryEntry("b", "DEADSHOT uses local voice.", 9L, "project")
        )
        val result = rankMemoryEntries(entries, "DEADSHOT", limit = 5, maxCharacters = 12, nowEpochMs = 20L)
        assertEquals(1, result.size)
        assertTrue(result.sumOf { it.text.length } <= 12)
    }

    @Test
    fun emptyAndStopWordOnlyQueriesReturnNoResults() {
        val entries = listOf(MemoryEntry("a", "DEADSHOT project", 10L, "project"))
        assertTrue(rankMemoryEntries(entries, "", nowEpochMs = 20L).isEmpty())
        assertTrue(rankMemoryEntries(entries, "the and for", nowEpochMs = 20L).isEmpty())
    }
}
