package com.deadshot.ai

import com.deadshot.ai.core.providers.GeminiModelDiscovery
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelDiscoveryTest {

    @Test
    fun parsesModelIdsAndGenerationCapabilitiesFromGoogleCatalog() {
        val catalog = JSONObject(
            """
            {
              "models": [
                {
                  "name": "models/gemini-3.8-flash",
                  "displayName": "Gemini 3.8 Flash",
                  "supportedGenerationMethods": ["generateContent", "countTokens"],
                  "inputTokenLimit": 1048576,
                  "outputTokenLimit": 65536
                },
                {
                  "name": "models/text-embedding-latest",
                  "supportedGenerationMethods": ["embedContent"]
                },
                {
                  "name": "models/gemini-image-preview",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-audio-tts",
                  "supportedGenerationMethods": ["textToSpeech"]
                }
              ]
            }
            """.trimIndent()
        )

        val models = GeminiModelDiscovery.parseModelCatalog(catalog)

        assertEquals(listOf("gemini-3.8-flash", "gemini-image-preview"), models.map { it.id })
        assertEquals("Gemini 3.8 Flash", models.first().displayName)
        assertEquals(1048576L, models.first().inputTokenLimit)
        assertTrue(models.first().supportedMethods.contains("generateContent"))
    }

    @Test
    fun ignoresNonGenerativeEntriesAndAllowsCatalogVariantsWithoutMethodLists() {
        val catalog = JSONObject(
            """
            {
              "models": [
                {
                  "name": "models/gemini-3.8-flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-private-preview"
                },
                {
                  "name": "models/gemini-embedding-001",
                  "supportedGenerationMethods": ["embedContent"]
                },
                {
                  "name": "models/gemma-4"
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(
            listOf("gemini-3.8-flash", "gemini-private-preview"),
            GeminiModelDiscovery.parseModelCatalog(catalog).map { it.id }
        )
    }

    @Test
    fun prefersKnownGeneralPurposeFlashModelThenAvailableFlashAlternatives() {
        val catalog = JSONObject(
            """
            {
              "models": [
                { "name": "models/gemini-4-argon", "supportedGenerationMethods": ["generateContent"] },
                { "name": "models/gemini-3.5-flash-lite", "supportedGenerationMethods": ["generateContent"] },
                { "name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"] },
                { "name": "models/gemini-3.6-flash", "supportedGenerationMethods": ["generateContent"] }
              ]
            }
            """.trimIndent()
        )

        val models = GeminiModelDiscovery.parseModelCatalog(catalog)

        assertEquals(
            listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-3.6-flash", "gemini-4-argon"),
            GeminiModelDiscovery.rankedCandidateIds(models)
        )
    }

    @Test
    fun deduplicatesModelsAndReturnsEmptyForMissingCatalogEntries() {
        val catalog = JSONObject(
            """
            {
              "models": [
                { "name": "models/gemini-3.8-flash" },
                { "name": "models/gemini-3.8-flash" }
              ]
            }
            """.trimIndent()
        )
        assertEquals(
            listOf("gemini-3.8-flash"),
            GeminiModelDiscovery.parseModelCatalog(catalog).map { it.id }
        )
        assertTrue(GeminiModelDiscovery.rankedCandidateIds(emptyList()).isEmpty())
    }
}
