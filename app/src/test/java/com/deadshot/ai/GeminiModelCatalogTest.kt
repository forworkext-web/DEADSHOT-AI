package com.deadshot.ai

import com.deadshot.ai.core.providers.GeminiModelCatalog
import com.deadshot.ai.core.providers.GeminiModelOption
import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiModelCatalogTest {
    @Test
    fun catalogContainsOnlyModelsReturnedByTheApiKeyDiscoveryResponse() {
        val discovered = listOf(
            GeminiModelOption("models/gemini-preview-x", "Preview X", "Account preview", 1000, 100),
            GeminiModelOption("gemini-fast-y", "Fast Y", "Fast generation", 2000, 200)
        )

        val listed = GeminiModelCatalog.prioritizeDiscovered(discovered)

        assertEquals(2, listed.size)
        assertEquals(setOf("models/gemini-preview-x", "gemini-fast-y"), listed.map { it.id }.toSet())
    }

    @Test
    fun higherCapabilityDescriptionIsListedBeforeFlashAndLiteVariants() {
        val discovered = listOf(
            GeminiModelOption("gemini-lite", "Lite", "Efficient lightweight model", 1000, 100),
            GeminiModelOption("gemini-pro", "Pro", "Advanced reasoning model", 1000, 100),
            GeminiModelOption("gemini-flash", "Flash", "Fast general-purpose model", 1000, 100)
        )

        val listed = GeminiModelCatalog.prioritizeDiscovered(discovered)

        assertEquals(listOf("gemini-pro", "gemini-flash", "gemini-lite"), listed.map { it.id })
    }

    @Test
    fun duplicateModelIdsAreRemoved() {
        val duplicate = GeminiModelOption("gemini-same", "Same", "Advanced", 1000, 100)

        val listed = GeminiModelCatalog.prioritizeDiscovered(listOf(duplicate, duplicate))

        assertEquals(1, listed.size)
    }
}
