package com.deadshot.ai.core.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Discovers Gemini models available to the owner's API key.
 *
 * The list is account-specific: a model being documented by Google does not
 * guarantee that a particular API key, region or billing tier can call it.
 * The app therefore discovers the account's actual model list and still
 * requires a real inference test before treating a model as connected.
 */
data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String,
    val inputTokenLimit: Long,
    val outputTokenLimit: Long
)

object GeminiModelCatalog {
    private const val MODELS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000

    /** Curated choices are shown before discovery; availability is not implied. */
    val suggested: List<GeminiModelOption> = listOf(
        GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon · Frontier reasoning", "Highest-depth reasoning and research candidate.", 1_048_576, 32_768),
        GeminiModelOption("gemini-4-argon", "Gemini 4 Argon · Agentic flagship", "Complex multi-step work, coding and science.", 1_048_576, 32_768),
        GeminiModelOption("gemini-4-neon", "Gemini 4 Neon · Advanced", "Advanced reasoning with strong task throughput.", 1_048_576, 65_536),
        GeminiModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen · Balanced", "Fast multimodal and agentic workflows.", 1_048_576, 65_536),
        GeminiModelOption("gemini-helium", "Gemini Helium · General purpose", "Google's current general-purpose default candidate.", 1_048_576, 65_536),
        GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash · Fast", "Lower-latency general-purpose alternative.", 1_048_576, 65_536),
        GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite · Efficient", "Lower-cost, high-frequency tasks.", 1_048_576, 65_536)
    )

    suspend fun discover(apiKey: String): List<GeminiModelOption> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        require(key.length >= 8) { "Enter a Gemini API key before loading available models." }
        val connection = (URL(MODELS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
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
            val array = JSONObject(body).optJSONArray("models")
                ?: throw IllegalStateException("Gemini returned an invalid model catalogue.")
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val name = item.optString("name").removePrefix("models/").trim()
                    val methods = item.optJSONArray("supportedGenerationMethods")
                    val supportsTextGeneration = methods == null || (0 until methods.length()).any {
                        methods.optString(it).equals("generateContent", ignoreCase = true) ||
                            methods.optString(it).equals("interactions", ignoreCase = true)
                    }
                    if (!name.startsWith("gemini-", ignoreCase = true) || !supportsTextGeneration) continue
                    add(
                        GeminiModelOption(
                            id = name,
                            displayName = item.optString("displayName").ifBlank { name },
                            description = item.optString("description"),
                            inputTokenLimit = item.optLong("inputTokenLimit", 0L),
                            outputTokenLimit = item.optLong("outputTokenLimit", 0L)
                        )
                    )
                }
            }.distinctBy { it.id }.sortedWith(
                compareBy<GeminiModelOption> { !it.id.contains("carbon", true) }
                    .thenBy { !it.id.contains("argon", true) }
                    .thenBy { it.id }
            )
        } finally {
            connection.disconnect()
        }
    }

    fun mergeSuggestions(discovered: List<GeminiModelOption>): List<GeminiModelOption> {
        val available = discovered.associateBy { it.id }
        val preferred = suggested.mapNotNull { available[it.id] }
        val remaining = discovered.filterNot { model -> preferred.any { it.id == model.id } }
        return preferred + remaining
    }
}
