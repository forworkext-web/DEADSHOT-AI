package com.deadshot.ai.core.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Account-aware Gemini model discovery. A model shown in public documentation
 * is not necessarily enabled for a particular API key, region or billing tier.
 * Suggested IDs only rank models after the API key actually returns them.
 */
data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String,
    val inputTokenLimit: Long,
    val outputTokenLimit: Long
)

object GeminiModelCatalog {
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val PAGE_SIZE = 100
    private const val MAX_PAGES = 10

    /** Ordering hints only. These are never shown as account-available without discovery. */
    val suggested = listOf(
        GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon · Frontier reasoning", "Highest-depth reasoning and research candidate.", 0, 0),
        GeminiModelOption("gemini-4-argon", "Gemini 4 Argon · Agentic flagship", "Complex multi-step work, coding and science.", 0, 0),
        GeminiModelOption("gemini-4-neon", "Gemini 4 Neon · Advanced", "Advanced reasoning with strong task throughput.", 0, 0),
        GeminiModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen · Balanced", "Fast multimodal and agentic workflows.", 0, 0),
        GeminiModelOption("gemini-helium", "Gemini Helium · General purpose", "General-purpose model candidate.", 0, 0),
        GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash · Fast", "Lower-latency general-purpose alternative.", 0, 0),
        GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite · Efficient", "Lower-cost, high-frequency tasks.", 0, 0)
    )

    suspend fun discover(apiKey: String): List<GeminiModelOption> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        require(key.length >= 8) { "Enter a Gemini API key before loading available models." }
        val discovered = linkedMapOf<String, GeminiModelOption>()
        var pageToken: String? = null
        var page = 0
        do {
            val query = buildString {
                append("?pageSize=").append(PAGE_SIZE)
                pageToken?.let { append("&pageToken=").append(URLEncoder.encode(it, "UTF-8")) }
            }
            val connection = (URL(ENDPOINT + query).openConnection() as HttpURLConnection).apply {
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
                parseGeminiModelsResponse(body).forEach { discovered[it.id] = it }
                pageToken = JSONObject(body).optString("nextPageToken").takeIf { it.isNotBlank() && it != "null" }
            } finally {
                connection.disconnect()
            }
            page++
        } while (pageToken != null && page < MAX_PAGES)

        check(pageToken == null) {
            "Gemini returned more model pages than this mobile client safely loads. Retry later."
        }
        mergeSuggestions(discovered.values.toList())
    }

    /** Puts strongest known candidates first, but never invents account availability. */
    fun mergeSuggestions(discovered: List<GeminiModelOption>): List<GeminiModelOption> {
        val unique = discovered.distinctBy { it.id }
        val available = unique.associateBy { it.id }
        val preferred = suggested.mapNotNull { available[it.id] }
        val remaining = unique.filterNot { model -> preferred.any { it.id == model.id } }
            .sortedWith(
                compareBy<GeminiModelOption> { capabilityRank(it) }
                    .thenByDescending { it.outputTokenLimit }
                    .thenBy { it.displayName.lowercase() }
            )
        return preferred + remaining
    }

    private fun capabilityRank(model: GeminiModelOption): Int {
        val label = "${model.displayName} ${model.description}".lowercase()
        return when {
            Regex("\\b(ultra|frontier|reasoning|thinking|pro|advanced)\\b").containsMatchIn(label) -> 0
            Regex("\\b(flash|fast|balanced)\\b").containsMatchIn(label) -> 1
            Regex("\\b(lite|small|nano|efficient)\\b").containsMatchIn(label) -> 2
            else -> 1
        }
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
            val methods = item.optJSONArray("supportedGenerationMethods") ?: continue
            val supportsText = (0 until methods.length()).any {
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
