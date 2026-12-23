package com.deadshot.ai.core.providers

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal data class GeminiApiModel(
    val id: String,
    val displayName: String,
    val supportedMethods: Set<String>,
    val inputTokenLimit: Long,
    val outputTokenLimit: Long
)

/**
 * Discovers models available to the supplied key. Catalog membership is only
 * a candidate signal: the runtime still sends a real Interactions API probe
 * before saving a model as verified.
 */
internal object GeminiModelDiscovery {
    const val MODELS_ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models"

    private const val PAGE_SIZE = 100
    private const val MAX_PAGES = 5
    private const val MAX_MODELS = 500
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    fun parseModelCatalog(root: JSONObject): List<GeminiApiModel> {
        val array = root.optJSONArray("models")
            ?: throw IOException("Gemini model catalog response did not contain a models array.")
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val rawName = item.optString("name").trim()
                val id = rawName.removePrefix("models/")
                if (!id.startsWith("gemini-", ignoreCase = true)) continue
                if (listOf("embedding", "tts", "image", "veo", "audio")
                        .any { id.contains(it, ignoreCase = true) }
                ) continue

                val methods = item.optJSONArray("supportedGenerationMethods").toStringSet()
                // Some catalog variants omit the method list. Those entries are
                // candidates only; a live Interactions probe is still mandatory.
                if (methods.isNotEmpty() &&
                    methods.none { it.equals("generateContent", true) || it.equals("interactions", true) }
                ) continue

                add(
                    GeminiApiModel(
                        id = id,
                        displayName = item.optString("displayName", id).ifBlank { id },
                        supportedMethods = methods,
                        inputTokenLimit = item.optLong("inputTokenLimit", 0L).coerceAtLeast(0L),
                        outputTokenLimit = item.optLong("outputTokenLimit", 0L).coerceAtLeast(0L)
                    )
                )
                if (size >= MAX_MODELS) break
            }
        }.distinctBy { it.id }
    }

    /**
     * Prefer the current general-purpose Flash model, then other Flash models.
     * The live probe below rejects any model not actually usable through the
     * Interactions endpoint for this particular key/project.
     */
    fun rankedCandidateIds(models: List<GeminiApiModel>): List<String> {
        fun priority(model: GeminiApiModel): Int = when {
            model.id.equals("gemini-3.8-flash", ignoreCase = true) -> 0
            model.id.contains("flash", ignoreCase = true) &&
                model.id.contains("lite", ignoreCase = true) -> 1
            model.id.contains("flash", ignoreCase = true) -> 2
            model.id.contains("pro", ignoreCase = true) -> 3
            else -> 4
        }

        return models
            .sortedWith(
                compareBy<GeminiApiModel> { priority(it) }
                    .thenByDescending { it.outputTokenLimit }
                    .thenBy { it.id }
            )
            .map { it.id }
            .distinct()
    }

    fun discover(apiKey: String): List<GeminiApiModel> {
        require(apiKey.isNotBlank()) { "Gemini API key is not configured." }
        val discovered = linkedMapOf<String, GeminiApiModel>()
        var pageToken: String? = null

        repeat(MAX_PAGES) {
            val page = requestPage(apiKey, pageToken)
            parseModelCatalog(page).forEach { model ->
                if (!discovered.containsKey(model.id)) discovered[model.id] = model
            }
            if (discovered.size >= MAX_MODELS) return discovered.values.take(MAX_MODELS)
            pageToken = page.optString("nextPageToken").takeIf { it.isNotBlank() }
            if (pageToken == null) return discovered.values.toList()
        }

        return discovered.values.take(MAX_MODELS)
    }

    private fun requestPage(apiKey: String, pageToken: String?): JSONObject {
        val query = buildString {
            append("?pageSize=")
            append(PAGE_SIZE)
            pageToken?.let {
                append("&pageToken=")
                append(URLEncoder.encode(it, StandardCharsets.UTF_8.name()))
            }
        }
        val connection = (URL(MODELS_ENDPOINT + query).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doInput = true
            useCaches = false
            setRequestProperty("Accept", "application/json")
            // Never put the API key in the URL, app logs, or a persisted model catalog.
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE_BYTES) {
                        "Gemini model catalog response exceeded the mobile safety limit."
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            val body = String(bytes, StandardCharsets.UTF_8)
            if (status !in 200..299) {
                val detail = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw GeminiHttpException(
                    status,
                    null,
                    detail.ifBlank { "Gemini model discovery failed with HTTP $status." }.take(500)
                )
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        return buildSet {
            for (index in 0 until length()) {
                val value = optString(index).trim()
                if (value.isNotBlank()) add(value)
            }
        }
    }
}
