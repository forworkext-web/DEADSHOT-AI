package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Optional online provider using Google's stateless Interactions REST API.
 * Model discovery is metadata-only; generation access is verified only by a real
 * generation response. Candidate selection is restricted to low-cost Flash models.
 */
class GeminiInteractionsProvider(
    private val apiKey: () -> String?,
    private val allowPersonalData: () -> Boolean
) : ModelProvider {
    override val id: String = "google-gemini-interactions"
    override val supportsPersonalData: Boolean
        get() = allowPersonalData()
    override val supportsImages: Boolean = true

    @Volatile private var cachedModels: List<String> = emptyList()
    @Volatile private var modelsCachedUntilMillis: Long = 0L
    @Volatile var lastSuccessfulModelId: String? = null
        private set

    override val isReady: Boolean
        get() = runCatching { !apiKey().isNullOrBlank() }.getOrDefault(false)

    /** Lists candidate models visible to this API key without spending generation tokens. */
    suspend fun discoverModels(forceRefresh: Boolean = false): List<String> = withContext(Dispatchers.IO) {
        val secret = apiKey()?.trim().orEmpty()
        require(secret.isNotEmpty()) { "Gemini API key is not configured." }
        discoverModelsBlocking(secret, forceRefresh)
    }

    /** Sends one tiny, non-personal request to verify real inference access (uses the normal API quota). */
    suspend fun verifyGenerationAccess(): String {
        val response = generate(
            ModelRequest(
                prompt = "Reply with exactly: DEADSHOT-GEMINI-OK",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.CLOUD_ONLY
            )
        ).getOrThrow()
        return response.text
    }

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = withContext(Dispatchers.IO) {
        val result = runCatching {
            require(request.sensitivity != DataSensitivity.CONFIDENTIAL) {
                "Confidential data is never sent to an online provider."
            }
            require(request.sensitivity != DataSensitivity.PERSONAL || allowPersonalData()) {
                "Personal-data transfer is disabled. Mark only non-personal prompts as public or enable the privacy setting."
            }
            val secret = apiKey()?.trim().orEmpty()
            require(secret.isNotEmpty()) { "Gemini API key is not configured." }
            require(request.prompt.isNotBlank()) { "Prompt cannot be blank." }
            require(request.prompt.length <= MAX_PROMPT_CHARS) { "Prompt is too long for this mobile client." }

            val candidates = discoverModelsBlocking(secret)
            require(candidates.isNotEmpty()) {
                "This API key exposes no supported low-cost Gemini Flash model. Check Google AI Studio model access."
            }
            var lastRetryableError: Exception? = null
            for (model in candidates.take(MAX_MODEL_ATTEMPTS)) {
                try {
                    return@runCatching generateWithModel(request, secret, model)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (!isFallbackEligible(error)) throw error
                    lastRetryableError = error
                }
            }
            throw lastRetryableError ?: IOException("No accessible Gemini Flash model completed the request.")
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
        }
        result
    }

    private fun discoverModelsBlocking(secret: String, forceRefresh: Boolean): List<String> {
        if (!forceRefresh && System.currentTimeMillis() < modelsCachedUntilMillis && cachedModels.isNotEmpty()) {
            return cachedModels
        }
        val connection = (URL(MODELS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", secret)
        }
        val discovered = try {
            val status = connection.responseCode
            if (status !in 200..299) {
                val body = connection.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
                throw IllegalStateException(
                    if (message.isNotBlank()) "Gemini model discovery failed (HTTP $status): ${message.take(400)}"
                    else "Gemini model discovery failed with HTTP $status. Check the API key and network."
                )
            }
            val root = JSONObject(connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() })
            selectLowCostGeminiModels(root)
        } finally {
            connection.disconnect()
        }
        cachedModels = discovered
        modelsCachedUntilMillis = System.currentTimeMillis() + MODEL_CACHE_TTL_MS
        return discovered
    }

    private fun generateWithModel(request: ModelRequest, secret: String, model: String): ModelResponse {
        val connection = (URL(INTERACTIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", secret)
        }
        try {
            val input = if (request.image == null) {
                request.prompt
            } else {
                JSONArray()
                    .put(JSONObject().put("type", "text").put("text", request.prompt))
                    .put(JSONObject()
                        .put("type", "image")
                        .put("mime_type", request.image.mimeType)
                        .put("data", android.util.Base64.encodeToString(request.image.bytes, android.util.Base64.NO_WRAP)))
            }
            val payload = JSONObject()
                .put("model", model)
                .put("input", input)
                .put("store", false)
            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(StandardCharsets.UTF_8))
                stream.flush()
            }

            val status = connection.responseCode
            val responseText = if (status in 200..299) {
                connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } else {
                val body = connection.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val message = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                throw GeminiHttpException(status, message.ifBlank { "Check model access, free-tier quota and network." })
            }
            val answer = extractGeminiOutputText(JSONObject(responseText))
            require(answer.isNotBlank()) { "Gemini returned no text output." }
            lastSuccessfulModelId = model
            return ModelResponse(answer, id)
        } finally {
            connection.disconnect()
        }
    }

    private fun isFallbackEligible(error: Exception): Boolean {
        if (error !is GeminiHttpException) return false
        if (error.status in setOf(404, 429, 500, 502, 503, 504)) return true
        return shouldFallbackGeminiModel(error.status, error.message.orEmpty())
    }

    private class GeminiHttpException(val status: Int, detail: String) :
        IOException("Gemini API error (HTTP $status): ${detail.take(500)}")

    private companion object {
        const val INTERACTIONS_ENDPOINT = "https://generativelanguage.googleapis.com/v1/interactions"
        const val MODELS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 90_000
        const val MAX_PROMPT_CHARS = 60_000
        const val MAX_MODEL_ATTEMPTS = 3
        const val MODEL_CACHE_TTL_MS = 30L * 60L * 1000L
    }
}

/**
 * Handles the actual REST response shape: output_text convenience field or
 * a steps timeline containing model_output/content/text blocks.
 */
internal fun extractGeminiOutputText(root: JSONObject): String {
    root.optString("output_text").trim().takeIf { it.isNotEmpty() }?.let { return it }
    val output = root.opt("steps") ?: root.opt("output") ?: root.opt("outputs")
    val chunks = mutableListOf<String>()
    collectGeminiOutputText(output, chunks)
    return chunks.joinToString("\n").trim()
}

private val LOW_COST_FLASH_CANDIDATES = setOf(
    "gemini-3.5-flash-lite",
    "gemini-3.8-flash",
    "gemini-3.1-flash-lite"
)
private val GEMINI_MODEL_PREFERENCE = listOf(
    "gemini-3.5-flash-lite",
    "gemini-3.8-flash",
    "gemini-3.1-flash-lite"
)

/** Pure model-catalogue selection; metadata visibility is not treated as generation proof. */
internal fun selectLowCostGeminiModels(root: JSONObject): List<String> {
    val models = root.optJSONArray("models") ?: JSONArray()
    val available = mutableSetOf<String>()
    for (index in 0 until models.length()) {
        val model = models.optJSONObject(index) ?: continue
        // Models.list exposes a versioned resource name and an unversioned baseModelId;
        // Interactions requests must use the base model identifier.
        val name = model.optString("baseModelId").ifBlank {
            model.optString("name").removePrefix("models/")
        }
        val methods = model.optJSONArray("supportedGenerationMethods") ?: JSONArray()
        val supportsGeneration = (0 until methods.length()).any { methods.optString(it) == "generateContent" }
        if (name in LOW_COST_FLASH_CANDIDATES && supportsGeneration) available += name
    }
    return GEMINI_MODEL_PREFERENCE.filter { it in available }
}

/** Retry only when a different discovered model may resolve the provider response. */
internal fun shouldFallbackGeminiModel(status: Int, message: String): Boolean =
    status in setOf(404, 429, 500, 502, 503, 504) ||
        (status == 400 && (
            message.contains("model", ignoreCase = true) ||
                message.contains("unsupported", ignoreCase = true)
            ))

private fun collectGeminiOutputText(value: Any?, target: MutableList<String>) {
    when (value) {
        is JSONArray -> for (index in 0 until value.length()) collectGeminiOutputText(value.opt(index), target)
        is JSONObject -> {
            val type = value.optString("type")
            if (type == "model_output" || type == "text" || type.isBlank()) {
                val direct = value.optString("text").trim()
                if (direct.isNotEmpty()) target += direct
                else {
                    collectGeminiOutputText(value.opt("content"), target)
                    collectGeminiOutputText(value.opt("parts"), target)
                }
            }
        }
    }
}
