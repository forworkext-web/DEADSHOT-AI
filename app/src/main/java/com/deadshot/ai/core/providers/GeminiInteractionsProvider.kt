package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.deadshot.ai.core.telemetry.ExecutionClockStage
import com.deadshot.ai.core.telemetry.ExecutionTelemetry
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Current official Gemini Interactions REST endpoint. */
internal const val GEMINI_INTERACTIONS_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions"
private const val GEMINI_MAX_TRANSIENT_RETRIES = 1
private const val GEMINI_MAX_RETRY_DELAY_MS = 1_500L
private val GEMINI_RETRYABLE_HTTP_CODES = setOf(429, 500, 502, 503, 504)

/**
 * Builds the documented Gemini Interactions request. The REST API expects
 * input as a sequence of typed user_input items, not a bare string.
 */
internal fun buildGeminiInteractionsPayload(
    model: String,
    prompt: String,
    image: ModelImage? = null,
    stream: Boolean = false
): JSONObject {
    require(model.isNotBlank()) { "Gemini model ID cannot be blank." }
    require(prompt.isNotBlank()) { "Prompt cannot be blank." }
    val content = JSONArray()
    image?.let { frame ->
        content.put(
            JSONObject()
                .put("type", "image")
                .put("mime_type", frame.mimeType)
                .put("data", Base64.getEncoder().encodeToString(frame.bytes))
        )
    }
    content.put(JSONObject().put("type", "text").put("text", prompt))
    val userInput = JSONObject()
        .put("type", "user_input")
        .put("content", content)
    return JSONObject()
        .put("model", model)
        .put("input", JSONArray().put(userInput))
        .put("store", false)
        .apply { if (stream) put("stream", true) }
}

/** A retryable HTTP failure carries only the bounded server retry hint. */
internal class GeminiHttpException(
    val statusCode: Int,
    val retryAfterMillis: Long?,
    message: String
) : IOException(message)

/**
 * Retry only explicit transient provider responses. One bounded retry keeps
 * chat responsive; permanent auth/model/validation errors fail immediately.
 */
internal suspend fun <T> withGeminiTransientRetry(
    maxRetries: Int = GEMINI_MAX_TRANSIENT_RETRIES,
    retryDelayMillis: (attempt: Int, serverHintMillis: Long?) -> Long = { attempt, serverHint ->
        (serverHint ?: (450L + attempt * 450L)).coerceIn(0L, GEMINI_MAX_RETRY_DELAY_MS)
    },
    onRetry: (() -> Unit)? = null,
    request: suspend () -> T
): T {
    require(maxRetries >= 0) { "Retry count cannot be negative." }
    var retryIndex = 0
    while (true) {
        try {
            return request()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: GeminiHttpException) {
            val retryable = error.statusCode in GEMINI_RETRYABLE_HTTP_CODES
            if (!retryable || retryIndex >= maxRetries) {
                if (retryable && retryIndex > 0) {
                    throw GeminiHttpException(
                        error.statusCode,
                        error.retryAfterMillis,
                        "${error.message} (after ${retryIndex + 1} attempts)"
                    )
                }
                throw error
            }
            onRetry?.invoke()
            val waitMillis = retryDelayMillis(retryIndex, error.retryAfterMillis)
                .coerceIn(0L, GEMINI_MAX_RETRY_DELAY_MS)
            delay(waitMillis)
            retryIndex += 1
        } catch (error: IOException) {
            if (retryIndex >= maxRetries) throw error
            onRetry?.invoke()
            val waitMillis = retryDelayMillis(retryIndex, null)
                .coerceIn(0L, GEMINI_MAX_RETRY_DELAY_MS)
            delay(waitMillis)
            retryIndex += 1
        }
    }
}

/**
 * Optional online provider using Google's stateless Interactions REST API.
 * The API key is obtained from the encrypted store at request time and is never
 * written to logs. store=false opts out of server-side interaction retention.
 */
class GeminiInteractionsProvider(
    private val apiKey: () -> String?,
    private val allowPersonalData: () -> Boolean,
    private val modelId: () -> String,
    private val onInferenceMeasured: (latencyMillis: Long) -> Unit = {}
) : ModelProvider {
    override val id: String = "google-gemini-interactions"
    override val supportsPersonalData: Boolean
        get() = allowPersonalData()

    override val supportsImages: Boolean = true

    override val isReady: Boolean
        get() = runCatching { !apiKey().isNullOrBlank() }.getOrDefault(false)

    @Volatile private var activeConnection: HttpURLConnection? = null

    override fun cancelCurrentGeneration() {
        activeConnection?.disconnect()
    }

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = withContext(Dispatchers.IO) {
        val result = runCatching {
            require(request.sensitivity == DataSensitivity.PUBLIC || allowPersonalData()) {
                "A configured Gemini API key is required for sensitive cloud requests."
            }
            val secret = apiKey()?.trim().orEmpty()
            require(secret.isNotEmpty()) { "Gemini API key is not configured." }
            val model = modelId().trim()
            require(MODEL_ID.matches(model)) { "Gemini model ID is invalid." }
            require(request.prompt.isNotBlank()) { "Prompt cannot be blank." }
            require(request.prompt.length <= MAX_PROMPT_CHARS) { "Prompt is too long for this mobile client." }

            val startedAt = System.nanoTime()
            withGeminiTransientRetry(
                onRetry = { request.onStreamReset?.invoke() }
            ) {
                if (request.onToken != null) executeStreamingRequest(secret, model, request)
                else executeRequest(secret, model, request)
            }.also {
                val elapsedMillis = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
                runCatching { onInferenceMeasured(elapsedMillis) }
            }
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
        }
        result
    }

    /** REST Server-Sent Events path for Gemini Interactions API. */
    private fun executeStreamingRequest(secret: String, model: String, request: ModelRequest): ModelResponse {
        val transportStartedAt = System.nanoTime()
        val connection = (URL(GEMINI_INTERACTIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("x-goog-api-key", secret)
        }
        activeConnection = connection
        try {
            val payload = buildGeminiInteractionsPayload(model, request.prompt, request.image, stream = true)
            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(StandardCharsets.UTF_8))
                stream.flush()
            }
            val status = connection.responseCode
            ExecutionTelemetry.record(
                ExecutionClockStage.TRANSPORT,
                ((System.nanoTime() - transportStartedAt) / 1_000_000L).coerceAtLeast(0L)
            )
            if (status !in 200..299) {
                val body = connection.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val message = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                val detail = if (message.isNotBlank()) {
                    "Gemini API error (HTTP $status): ${message.take(500)}"
                } else {
                    "Gemini streaming request failed with HTTP $status. Check model access, quota and network."
                }
                throw GeminiHttpException(status, parseRetryAfterMillis(connection.getHeaderField("Retry-After")), detail)
            }

            val output = StringBuilder()
            connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.substringAfter("data:").trim()
                    if (data.isBlank() || data == "[DONE]") continue
                    val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val eventType = event.optString("event_type", event.optString("type"))
                    extractGeminiStreamTextDelta(event)?.let { textDelta ->
                        output.append(textDelta)
                        request.onToken?.invoke(textDelta)
                    }
                    if (eventType == "interaction.failed" || eventType == "error") {
                        val errorText = event.optJSONObject("error")?.optString("message")
                            ?: event.optString("message")
                        throw IOException(errorText.ifBlank { "Gemini interaction failed during streaming." })
                    }
                }
            }
            val answer = output.toString().trim()
            require(answer.isNotBlank()) { "Gemini streaming response contained no text deltas." }
            return ModelResponse(answer, id)
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun executeRequest(secret: String, model: String, request: ModelRequest): ModelResponse {
        val connection = (URL(GEMINI_INTERACTIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-goog-api-key", secret)
        }

        activeConnection = connection
        try {
            val payload = buildGeminiInteractionsPayload(model, request.prompt, request.image)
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
                val detail = if (message.isNotBlank()) {
                    "Gemini API error (HTTP $status): ${message.take(500)}"
                } else {
                    "Gemini API request failed with HTTP $status. Check model access, free-tier quota and network."
                }
                throw GeminiHttpException(status, parseRetryAfterMillis(connection.getHeaderField("Retry-After")), detail)
            }

            val answer = extractGeminiOutputText(JSONObject(responseText))
            require(answer.isNotBlank()) { "Gemini returned no text output." }
            return ModelResponse(answer, id)
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun parseRetryAfterMillis(raw: String?): Long? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(0L) * 1000L).coerceAtMost(GEMINI_MAX_RETRY_DELAY_MS)
        }
        return runCatching {
            val retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
            (retryAt - System.currentTimeMillis()).coerceIn(0L, GEMINI_MAX_RETRY_DELAY_MS)
        }.getOrNull()
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_PROMPT_CHARS = 60_000
        val MODEL_ID = Regex("^[A-Za-z0-9][A-Za-z0-9.-]{1,79}$")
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

/** Only user-visible model text deltas are forwarded; thought/tool events stay private. */
internal fun extractGeminiStreamTextDelta(event: JSONObject): String? {
    val eventType = event.optString("event_type", event.optString("type"))
    if (eventType != "step.delta") return null
    val delta = event.optJSONObject("delta") ?: return null
    if (delta.optString("type") != "text") return null
    return delta.optString("text").takeIf { it.isNotEmpty() }
}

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
