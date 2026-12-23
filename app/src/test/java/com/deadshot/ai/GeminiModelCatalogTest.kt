package com.deadshot.ai

import com.deadshot.ai.core.providers.GeminiModelCatalog
import com.deadshot.ai.core.providers.GeminiModelOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelCatalogTest {
    @Test
    fun mergeSuggestionsOnlyReturnsModelsActuallyDiscoveredForTheAccount() {
        val discovered = listOf(
            GeminiModelOption("gemini-helium", "Helium", "Available", 1000, 100),
            GeminiModelOption("gemini-custom-preview", "Custom", "Account preview", 2000, 200)
        )

        val merged = GeminiModelCatalog.mergeSuggestions(discovered)

        assertEquals(listOf("gemini-helium", "gemini-custom-preview"), merged.map { it.id })
        assertTrue(merged.none { it.id == "gemini-4-carbon" })
    }

    @Test
    fun mergeSuggestionsPrioritizesStrongestModelsThatAreActuallyAvailable() {
        val discovered = listOf(
            GeminiModelOption("gemini-helium", "Helium", "", 1, 1),
            GeminiModelOption("gemini-4-argon", "Argon", "", 1, 1),
            GeminiModelOption("gemini-4-carbon", "Carbon", "", 1, 1)
        )

        val merged = GeminiModelCatalog.mergeSuggestions(discovered)

        assertEquals("gemini-4-carbon", merged.first().id)
        assertEquals("gemini-4-argon", merged[1].id)
    }
}
