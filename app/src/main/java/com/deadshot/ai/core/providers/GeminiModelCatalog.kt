package com.deadshot.ai.core.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Discovers only models actually returned for the owner's Gemini API key.
 * No hard-coded model IDs are presented as available: access and lifecycle
 * vary by project, region, API version and account tier.
 */
data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String,
    val inputTokenLimit: Long,
    val outputTokenLimit: Long
)

object GeminiModelCatalog {
    private const val MODELS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val PAGE_SIZE = 100
    private const val MAX_PAGES = 10
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000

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
            val connection = (URL(MODELS_ENDPOINT + query).openConnection() as HttpURLConnection).apply {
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
                val root = JSONObject(body)
                val array = root.optJSONArray("models")
                    ?: throw IllegalStateException("Gemini returned an invalid model catalogue.")
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("name").removePrefix("models/").trim()
                    if (!id.startsWith("gemini-", ignoreCase = true)) continue
                    val methods = item.optJSONArray("supportedGenerationMethods") ?: continue
                    val canGenerate = (0 until methods.length()).any { indexInMethods ->
                        val method = methods.optString(indexInMethods)
                        method.equals("generateContent", ignoreCase = true) ||
                            method.equals("interactions", ignoreCase = true)
                    }
                    if (!canGenerate) continue
                    discovered[id] = GeminiModelOption(
                        id = id,
                        displayName = item.optString("displayName").ifBlank { id },
                        description = item.optString("description"),
                        inputTokenLimit = item.optLong("inputTokenLimit", 0L),
                        outputTokenLimit = item.optLong("outputTokenLimit", 0L)
                    )
                }
                pageToken = root.optString("nextPageToken").takeIf { it.isNotBlank() && it != "null" }
            } finally {
                connection.disconnect()
            }
            page++
        } while (pageToken != null && page < MAX_PAGES)

        check(pageToken == null) {
            "Gemini returned more model pages than this mobile client safely loads. Narrow the catalogue or retry later."
        }
        prioritizeDiscovered(discovered.values.toList())
    }

    /**
     * A transparent heuristic, not a claim about Google's internal benchmark:
     * descriptions/names that explicitly advertise Pro, reasoning or advanced
     * capability are listed before speed/efficiency variants. All choices still
     * come from the API-key-specific discovery response.
     */
    fun prioritizeDiscovered(discovered: List<GeminiModelOption>): List<GeminiModelOption> =
        discovered.distinctBy { it.id }.sortedWith(
            compareBy<GeminiModelOption> { capabilityRank(it) }
                .thenByDescending { it.outputTokenLimit }
                .thenBy { it.displayName.lowercase() }
                .thenBy { it.id }
        )

    private fun capabilityRank(model: GeminiModelOption): Int {
        val description = "${model.displayName} ${model.description}".lowercase()
        return when {
            Regex("\\b(ultra|frontier|reasoning|thinking|pro|advanced)\\b").containsMatchIn(description) -> 0
            Regex("\\b(flash|fast|balanced)\\b").containsMatchIn(description) -> 1
            Regex("\\b(lite|small|nano|efficient)\\b").containsMatchIn(description) -> 2
            else -> 1
        }
    }
}
