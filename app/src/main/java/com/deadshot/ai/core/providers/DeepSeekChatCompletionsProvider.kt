package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Base64

internal const val DEEPSEEK_CHAT_COMPLETIONS_ENDPOINT = "https://api.deepseek.com/chat/completions"
private const val DEEPSEEK_MAX_RETRIES = 1
private const val DEEPSEEK_MAX_RETRY_DELAY_MS = 1_500L

/** Current DeepSeek-V4 Chat Completions payload with optional inline JPEG vision input and built-in public web tools. */
internal fun buildDeepSeekChatPayload(
    model: String,
    prompt: String,
    image: ModelImage? = null,
    stream: Boolean = false,
    maxTokens: Int = 4_096
): JSONObject {
    require(model.isNotBlank()) { "DeepSeek model ID cannot be blank." }
    require(prompt.isNotBlank()) { "Prompt cannot be blank." }
    require(maxTokens in 1..8_192) { "DeepSeek output token limit is invalid for this mobile client." }
    val userContent: Any = if (image == null) prompt else JSONArray()
        .put(JSONObject().put("type", "text").put("text", prompt))
        .put(
            JSONObject().put("type", "image_url").put(
                "image_url",
                JSONObject().put(
                    "url",
                    "data:${image.mimeType};base64,${Base64.getEncoder().encodeToString(image.bytes)}"
                ).put("detail", "auto")
            )
        )
    val tools = JSONArray()
        .put(JSONObject().put("type", "deepseek_web_search"))
        .put(JSONObject().put("type", "deepseek_read_url"))
    return JSONObject()
        .put("model", model)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", userContent)))
        .put("thinking", JSONObject().put("type", "enabled"))
        .put("safety_check", JSONObject().put("level", "high"))
        .put("tools", tools)
        .put("stream", stream)
        .put("max_tokens", maxTokens)
}

internal class DeepSeekHttpException(val statusCode: Int, val retryAfterMillis: Long?, message: String) : IOException(message)

internal fun extractDeepSeekChatText(root: JSONObject): String {
    val choices = root.optJSONArray("choices") ?: return ""
    return choices.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty().trim()
}

/** Reasoning deltas are deliberately excluded; only final answer content is streamed to chat. */
internal fun extractDeepSeekStreamDelta(event: JSONObject): String? {
    val choices = event.optJSONArray("choices") ?: return null
    return choices.optJSONObject(0)?.optJSONObject("delta")?.optString("content")?.takeIf { it.isNotEmpty() }
}

/** DeepSeek-V4 Flash text+vision provider; secrets are loaded from Android Keystore at request time. */
class DeepSeekChatCompletionsProvider(
    private val apiKey: () -> String?,
    private val modelId: () -> String = { DeepSeekConfigurationStore.DEFAULT_MODEL },
    private val onInferenceMeasured: (Long) -> Unit = {}
) : ModelProvider {
    override val id = "deepseek-chat-completions"
    override val supportsPersonalData: Boolean
        get() = runCatching { !apiKey().isNullOrBlank() }.getOrDefault(false)
    override val supportsImages = true
    override val isReady: Boolean
        get() = runCatching { !apiKey().isNullOrBlank() }.getOrDefault(false)

    @Volatile private var activeConnection: HttpURLConnection? = null
    override fun cancelCurrentGeneration() { activeConnection?.disconnect() }

    override suspend fun generate(request: ModelRequest): Result<ModelResponse> = withContext(Dispatchers.IO) {
        val result = runCatching {
            require(request.sensitivity != DataSensitivity.CONFIDENTIAL) {
                "Confidential data is not permitted to leave this device."
            }
            val secret = apiKey()?.trim().orEmpty()
            require(secret.isNotEmpty()) { "DeepSeek API key is not configured." }
            val model = modelId().trim()
            require(MODEL_ID.matches(model)) { "DeepSeek model ID is invalid." }
            require(request.prompt.isNotBlank() && request.prompt.length <= MAX_PROMPT_CHARS) {
                "DeepSeek prompt is blank or exceeds the mobile safety limit."
            }
            val startedAt = System.nanoTime()
            var retry = 0
            while (true) {
                try {
                    val response = if (request.onToken != null) executeStreaming(secret, model, request)
                        else executeNonStreaming(secret, model, request)
                    val elapsed = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
                    runCatching { onInferenceMeasured(elapsed) }
                    return@runCatching response
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: DeepSeekHttpException) {
                    if (error.statusCode !in RETRYABLE_CODES || retry >= DEEPSEEK_MAX_RETRIES) throw error
                    request.onStreamReset?.invoke()
                    delay((error.retryAfterMillis ?: 600L).coerceIn(0L, DEEPSEEK_MAX_RETRY_DELAY_MS))
                    retry++
                } catch (error: IOException) {
                    if (retry >= DEEPSEEK_MAX_RETRIES) throw error
                    request.onStreamReset?.invoke()
                    delay(500L)
                    retry++
                }
            }
            @Suppress("UNREACHABLE_CODE")
            ModelResponse("", id)
        }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        result
    }

    private fun executeNonStreaming(secret: String, model: String, request: ModelRequest): ModelResponse {
        val connection = openConnection(secret, false)
        activeConnection = connection
        try {
            writePayload(connection, buildDeepSeekChatPayload(model, request.prompt, request.image))
            val status = connection.responseCode
            val body = readResponse(connection, status)
            if (status !in 200..299) throw httpError(connection, status, body)
            val text = extractDeepSeekChatText(JSONObject(body))
            require(text.isNotBlank()) { "DeepSeek returned an empty completion." }
            return ModelResponse(text, id)
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun executeStreaming(secret: String, model: String, request: ModelRequest): ModelResponse {
        val connection = openConnection(secret, true)
        activeConnection = connection
        try {
            writePayload(connection, buildDeepSeekChatPayload(model, request.prompt, request.image, stream = true))
            val status = connection.responseCode
            if (status !in 200..299) throw httpError(connection, status, readResponse(connection, status))
            val output = StringBuilder()
            connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.length > MAX_SSE_LINE_CHARS) throw IOException("DeepSeek SSE event exceeded the mobile safety limit.")
                    if (!line.startsWith("data:")) continue
                    val data = line.substringAfter("data:").trim()
                    if (data.isBlank() || data == "[DONE]") continue
                    val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val delta = extractDeepSeekStreamDelta(event) ?: continue
                    require(output.length + delta.length <= MAX_RESPONSE_CHARS) {
                        "DeepSeek response exceeded the mobile output safety limit."
                    }
                    output.append(delta)
                    request.onToken?.invoke(delta)
                }
            }
            val text = output.toString().trim()
            require(text.isNotBlank()) { "DeepSeek streaming response contained no text deltas." }
            return ModelResponse(text, id)
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun openConnection(secret: String, stream: Boolean): HttpURLConnection =
        (URL(DEEPSEEK_CHAT_COMPLETIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", if (stream) "text/event-stream" else "application/json")
            setRequestProperty("Authorization", "Bearer $secret")
        }

    private fun writePayload(connection: HttpURLConnection, payload: JSONObject) {
        connection.outputStream.use { it.write(payload.toString().toByteArray(StandardCharsets.UTF_8)) }
    }

    private fun readBounded(stream: InputStream?): String {
        if (stream == null) return ""
        val output = StringBuilder()
        stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            val buffer = CharArray(8_192)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                require(output.length + count <= MAX_RESPONSE_CHARS) {
                    "DeepSeek HTTP response exceeded the mobile safety limit."
                }
                output.append(buffer, 0, count)
            }
        }
        return output.toString()
    }

    private fun readResponse(connection: HttpURLConnection, status: Int): String =
        readBounded(if (status in 200..299) connection.inputStream else connection.errorStream)

    private fun httpError(connection: HttpURLConnection, status: Int, body: String): DeepSeekHttpException {
        val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
            .getOrNull().orEmpty().ifBlank { "DeepSeek request failed with HTTP $status." }
        val retryAfter = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
            ?.let { (it.coerceAtLeast(0L) * 1_000L).coerceAtMost(DEEPSEEK_MAX_RETRY_DELAY_MS) }
        return DeepSeekHttpException(status, retryAfter, "DeepSeek API error (HTTP $status): ${message.take(500)}")
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_PROMPT_CHARS = 60_000
        private const val MAX_RESPONSE_CHARS = 512 * 1024
        private const val MAX_SSE_LINE_CHARS = 64 * 1024
        private val MODEL_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,79}$")
        private val RETRYABLE_CODES = setOf(408, 429, 500, 502, 503, 504)
    }
}
