package com.deadshot.ai.core.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Account-aware Gemini model discovery. A model shown in public documentation
 * is not necessarily enabled for a particular API key, region or billing tier.
 */
data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String,
    val inputTokenLimit: Long,
    val outputTokenLimit: Long
)

object GeminiModelCatalog {
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"

    val suggested = listOf(
        GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon · Frontier reasoning", "Highest-depth reasoning and research candidate.", 1_048_576, 32_768),
        GeminiModelOption("gemini-4-argon", "Gemini 4 Argon · Agentic flagship", "Complex multi-step work, coding and science.", 1_048_576, 32_768),
        GeminiModelOption("gemini-4-neon", "Gemini 4 Neon · Advanced", "Advanced reasoning with strong task throughput.", 1_048_576, 65_536),
        GeminiModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen · Balanced", "Fast multimodal and agentic workflows.", 1_048_576, 65_536),
        GeminiModelOption("gemini-helium", "Gemini Helium · General purpose", "General-purpose model candidate.", 1_048_576, 65_536),
        GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash · Fast", "Lower-latency general-purpose alternative.", 1_048_576, 65_536),
        GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite · Efficient", "Lower-cost, high-frequency tasks.", 1_048_576, 65_536)
    )

    suspend fun discover(apiKey: String): List<GeminiModelOption> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        require(key.length >= 8) { "Enter a Gemini API key before loading available models." }
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", key)
        }
        try {
            val status = connection.responseCode
            val body = if (status in 200..299) {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                val errorBody = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val message = runCatching {
                    JSONObject(errorBody).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw IllegalStateException(
                    if (message.isNotBlank()) "Gemini model discovery failed (HTTP $status): ${message.take(300)}"
                    else "Gemini model discovery failed (HTTP $status). Check the API key and Google AI API access."
                )
            }
            parseGeminiModelsResponse(body)
        } finally {
            connection.disconnect()
        }
    }

    /** Puts strongest suggested models first, but never invents account availability. */
    fun mergeSuggestions(discovered: List<GeminiModelOption>): List<GeminiModelOption> {
        val available = discovered.associateBy { it.id }
        val preferred = suggested.mapNotNull { available[it.id] }
        return preferred + discovered.filterNot { model -> preferred.any { it.id == model.id } }
    }
}

/** Pure parser kept separate so API response handling can be unit-tested without network access. */
internal fun parseGeminiModelsResponse(body: String): List<GeminiModelOption> {
    val array = JSONObject(body).optJSONArray("models")
        ?: throw IllegalStateException("Gemini returned an invalid model catalogue.")
    return buildList {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("name").removePrefix("models/").trim()
            val methods = item.optJSONArray("supportedGenerationMethods")
            val supportsText = methods == null || (0 until methods.length()).any {
                methods.optString(it).equals("generateContent", true) ||
                    methods.optString(it).equals("interactions", true)
            }
            if (!id.startsWith("gemini-", true) || !supportsText) continue
            add(
                GeminiModelOption(
                    id = id,
                    displayName = item.optString("displayName").ifBlank { id },
                    description = item.optString("description"),
                    inputTokenLimit = item.optLong("inputTokenLimit", 0L),
                    outputTokenLimit = item.optLong("outputTokenLimit", 0L)
                )
            )
        }
    }.distinctBy { it.id }
}
