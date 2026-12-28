package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelFileAttachment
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
import java.net.URI
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

internal const val DEEPSEEK_CHAT_COMPLETIONS_ENDPOINT = "https://api.deepseek.com/chat/completions"
internal const val DEEPSEEK_FILES_ENDPOINT = "https://api.deepseek.com/files"
private const val MAX_HISTORY_MESSAGES = 8
private const val MAX_HISTORY_MESSAGE_CHARS = 128_000
private const val MAX_HISTORY_TOTAL_CHARS = 512_000
private const val DEEPSEEK_MAX_RETRIES = 1
private const val DEEPSEEK_MAX_RETRY_DELAY_MS = 1_500L

/** Current DeepSeek-V4.1 Flash Chat Completions payload with optional inline JPEG vision input and built-in public web tools. */
internal fun buildDeepSeekChatPayload(
    model: String,
    prompt: String,
    image: ModelImage? = null,
    stream: Boolean = false,
    maxTokens: Int = 4_096,
    fileIds: List<String> = emptyList(),
    conversationHistory: List<String> = emptyList()
): JSONObject {
    require(model.isNotBlank()) { "DeepSeek model ID cannot be blank." }
    require(prompt.isNotBlank()) { "Prompt cannot be blank." }
    require(maxTokens in 1..8_192) { "DeepSeek output token limit is invalid for this mobile client." }
    require(fileIds.size <= 4 && fileIds.all { it.matches(Regex("^file-api-[A-Za-z0-9_-]{8,128}$")) }) {
        "DeepSeek file references are invalid or exceed the per-turn limit."
    }
    require(conversationHistory.size <= MAX_HISTORY_MESSAGES && conversationHistory.size % 2 == 0) {
        "DeepSeek conversation history exceeds the mobile turn limit or contains an incomplete turn."
    }
    require(conversationHistory.sumOf { it.length } <= MAX_HISTORY_TOTAL_CHARS) {
        "DeepSeek conversation history exceeds the mobile context safety limit."
    }
    val messages = JSONArray()
    conversationHistory.forEachIndexed { index, rawMessage ->
        require(rawMessage.length <= MAX_HISTORY_MESSAGE_CHARS) {
            "A previous DeepSeek message exceeds the mobile history safety limit."
        }
        val message = JSONObject(rawMessage)
        val role = message.optString("role")
        val expectedRole = if (index % 2 == 0) "user" else "assistant"
        require(role == expectedRole && message.has("content")) {
            "DeepSeek history must alternate complete user and assistant messages."
        }
        if (role == "assistant" && message.has("server_tool_calls") && !message.isNull("server_tool_calls")) {
            require(message.optJSONArray("server_tool_calls") != null) {
                "A prior DeepSeek server-tool message is malformed."
            }
        }
        messages.put(message)
    }
    val userContent: Any = if (image == null && fileIds.isEmpty()) prompt else JSONArray().apply {
        fileIds.forEach { fileId -> put(JSONObject().put("type", "file").put("file_id", fileId)) }
        put(JSONObject().put("type", "text").put("text", prompt))
        if (image != null) {
            put(
                JSONObject().put("type", "image_url").put(
                    "image_url",
                    JSONObject().put(
                        "url",
                        "data:${image.mimeType};base64,${Base64.getEncoder().encodeToString(image.bytes)}"
                    ).put("detail", "auto")
                )
            )
        }
    }
    val tools = JSONArray()
        .put(JSONObject().put("type", "deepseek_web_search"))
        .put(JSONObject().put("type", "deepseek_read_url"))
    messages.put(JSONObject().put("role", "user").put("content", userContent))
    return JSONObject()
        .put("model", model)
        .put("messages", messages)
        .put("thinking", JSONObject().put("type", "enabled"))
        .put("safety_check", JSONObject().put("level", "high"))
        .put("tools", tools)
        .put("stream", stream)
        .put("max_tokens", maxTokens)
}

internal fun mergeDeepSeekAnnotations(target: JSONArray, incoming: JSONArray) {
    val seen = mutableSetOf<String>()
    for (index in 0 until target.length()) {
        val existing = target.optJSONObject(index) ?: continue
        val citation = existing.optJSONObject("url_citation")
        val key = citation?.optString("url")?.takeIf { it.isNotBlank() } ?: existing.toString()
        seen += key
    }
    for (index in 0 until incoming.length()) {
        val annotation = incoming.optJSONObject(index) ?: continue
        val citation = annotation.optJSONObject("url_citation")
        val key = citation?.optString("url")?.takeIf { it.isNotBlank() } ?: annotation.toString()
        if (seen.add(key)) target.put(annotation)
    }
}

internal fun mergeDeepSeekServerToolCalls(target: JSONArray, incoming: JSONArray) {
    for (incomingStepIndex in 0 until incoming.length()) {
        val incomingStep = incoming.optJSONObject(incomingStepIndex) ?: continue
        val stepIndex = incomingStep.optInt("index", incomingStepIndex)
        var targetStepIndex = -1
        for (index in 0 until target.length()) {
            if (target.optJSONObject(index)?.optInt("index", index) == stepIndex) {
                targetStepIndex = index
                break
            }
        }
        if (targetStepIndex < 0) {
            target.put(incomingStep)
            continue
        }
        val mergedStep = JSONObject(target.getJSONObject(targetStepIndex).toString())
        val keys = incomingStep.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key != "calls") {
                mergedStep.put(key, incomingStep.get(key))
                continue
            }
            val incomingCalls = incomingStep.optJSONArray("calls") ?: continue
            val mergedCalls = mergedStep.optJSONArray("calls") ?: JSONArray()
            for (incomingCallIndex in 0 until incomingCalls.length()) {
                val incomingCall = incomingCalls.optJSONObject(incomingCallIndex) ?: continue
                val callIndex = incomingCall.optInt("index", incomingCallIndex)
                var targetCallIndex = -1
                for (index in 0 until mergedCalls.length()) {
                    if (mergedCalls.optJSONObject(index)?.optInt("index", index) == callIndex) {
                        targetCallIndex = index
                        break
                    }
                }
                if (targetCallIndex < 0) {
                    mergedCalls.put(incomingCall)
                } else {
                    val mergedCall = JSONObject(mergedCalls.getJSONObject(targetCallIndex).toString())
                    val callKeys = incomingCall.keys()
                    while (callKeys.hasNext()) {
                        val callKey = callKeys.next()
                        mergedCall.put(callKey, incomingCall.get(callKey))
                    }
                    mergedCalls.put(targetCallIndex, mergedCall)
                }
            }
            mergedStep.put("calls", mergedCalls)
        }
        target.put(targetStepIndex, mergedStep)
    }
}

internal class DeepSeekHttpException(val statusCode: Int, val retryAfterMillis: Long?, message: String) : IOException(message)

internal data class DeepSeekCitation(val title: String, val url: String)

private fun collectDeepSeekCitations(block: JSONObject, target: LinkedHashMap<String, DeepSeekCitation>) {
    val annotations = block.optJSONArray("annotations")
    if (annotations != null) for (i in 0 until annotations.length()) {
        val annotation = annotations.optJSONObject(i) ?: continue
        val citation = annotation.optJSONObject("url_citation") ?: annotation
        addDeepSeekCitation(
            target,
            citation.optString("title").orEmpty(),
            citation.optString("url").orEmpty()
        )
    }
    val steps = block.optJSONArray("server_tool_calls")
    if (steps != null) for (i in 0 until steps.length()) {
        val calls = steps.optJSONObject(i)?.optJSONArray("calls") ?: continue
        for (j in 0 until calls.length()) {
            val call = calls.optJSONObject(j) ?: continue
            val page = call.optJSONObject("page")
            if (page != null) addDeepSeekCitation(
                target,
                page.optString("title").orEmpty(),
                page.optString("url").orEmpty()
            )
            val sources = call.optJSONArray("sources") ?: continue
            for (k in 0 until sources.length()) {
                val source = sources.optJSONObject(k) ?: continue
                addDeepSeekCitation(
                    target,
                    source.optString("title").orEmpty().ifBlank { source.optString("site_name").orEmpty() },
                    source.optString("url").orEmpty()
                )
            }
        }
    }
}

private fun addDeepSeekCitation(
    target: LinkedHashMap<String, DeepSeekCitation>,
    title: String,
    url: String
) {
    val normalized = url.trim()
    val safe = runCatching { URI(normalized) }.getOrNull() ?: return
    if (safe.scheme?.lowercase() !in setOf("https", "http") || safe.host.isNullOrBlank() || safe.userInfo != null) return
    if (target.size >= 20 || normalized.length > 2_048) return
    val safeTitle = title.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(180).ifBlank { normalized }
    if (!target.containsKey(normalized)) target[normalized] = DeepSeekCitation(safeTitle, normalized)
}

internal fun appendDeepSeekCitations(text: String, citations: Collection<DeepSeekCitation>): String {
    if (citations.isEmpty()) return text.trim()
    return buildString {
        append(text.trim())
        append("\n\nSources:")
        citations.forEach { citation ->
            append("\n• ")
            append(citation.title)
            append(" — ")
            append(citation.url)
        }
    }
}

internal fun extractDeepSeekChatText(root: JSONObject): String {
    val choices = root.optJSONArray("choices") ?: return ""
    val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return ""
    val citations = LinkedHashMap<String, DeepSeekCitation>()
    collectDeepSeekCitations(message, citations)
    val content = (message.opt("content") as? String).orEmpty().trim()
    if (content.isBlank()) return ""
    return appendDeepSeekCitations(content, citations.values)
}

/** Reasoning deltas are deliberately excluded; only final answer content is streamed to chat. */
internal fun extractDeepSeekStreamDelta(event: JSONObject): String? {
    val choices = event.optJSONArray("choices") ?: return null
    val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: return null
    return (delta.opt("content") as? String)?.takeIf { it.isNotEmpty() }
}

internal fun extractDeepSeekStreamCitations(event: JSONObject): List<DeepSeekCitation> {
    val choices = event.optJSONArray("choices") ?: return emptyList()
    val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: return emptyList()
    val citations = LinkedHashMap<String, DeepSeekCitation>()
    collectDeepSeekCitations(delta, citations)
    return citations.values.toList()
}

/** DeepSeek-V4.1 Flash text+vision provider; secrets are loaded from Android Keystore at request time. */
class DeepSeekChatCompletionsProvider(
    private val apiKey: () -> String?,
    private val modelId: () -> String = { DeepSeekConfigurationStore.DEFAULT_MODEL },
    private val onInferenceMeasured: (Long) -> Unit = {}
) : ModelProvider {
    override val id = "deepseek-chat-completions"
    override val supportsPersonalData: Boolean
        get() = runCatching { !apiKey().isNullOrBlank() }.getOrDefault(false)
    override val supportsImages = true
    override val supportsFiles = true
    override val isReady: Boolean
        get() = runCatching { !apiKey().isNullOrBlank() }.getOrDefault(false)

    @Volatile private var activeConnection: HttpURLConnection? = null
    private data class CachedFile(val id: String, val expiresAtMillis: Long)
    private val uploadedFileCache = LinkedHashMap<String, CachedFile>()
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
            require(request.fileAttachments.size <= 4) { "At most four DeepSeek documents may be uploaded per turn." }
            if (request.fileAttachments.isNotEmpty()) {
                require(request.providerMode == com.deadshot.ai.core.brain.ProviderMode.CLOUD_ONLY &&
                    request.requiredProviderId == id) {
                    "DeepSeek file uploads require explicit CLOUD_ONLY routing pinned to DeepSeek."
                }
            }
            val fileIds = try {
                request.fileAttachments.map { getOrUploadFile(secret, it) }
            } finally {
                request.fileAttachments.forEach { it.bytes.fill(0) }
            }
            val startedAt = System.nanoTime()
            var retry = 0
            while (true) {
                try {
                    val response = if (request.onToken != null) executeStreaming(secret, model, request, fileIds)
                        else executeNonStreaming(secret, model, request, fileIds)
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
        request.fileAttachments.forEach { it.bytes.fill(0) }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        result
    }

    private fun executeNonStreaming(secret: String, model: String, request: ModelRequest, fileIds: List<String>): ModelResponse {
        val connection = openConnection(secret, false, if (fileIds.isNotEmpty()) FILE_CHAT_READ_TIMEOUT_MS else READ_TIMEOUT_MS)
        activeConnection = connection
        try {
            writePayload(connection, buildDeepSeekChatPayload(model, request.prompt, request.image, fileIds = fileIds, conversationHistory = request.deepSeekConversationHistory))
            val status = connection.responseCode
            val body = readResponse(connection, status)
            if (status !in 200..299) throw httpError(connection, status, body)
            val root = JSONObject(body)
            val apiError = root.optJSONObject("error")
            if (apiError != null) {
                throw IOException("DeepSeek generation failed: " + apiError.optString("message").take(500))
            }
            val choice = root.optJSONArray("choices")?.optJSONObject(0)
            val message = choice?.optJSONObject("message")
                ?: throw IOException("DeepSeek response is missing the assistant message.")
            val finishReason = choice?.opt("finish_reason") as? String
            if (finishReason == "content_filter") {
                throw IOException("DeepSeek content safety review blocked this response.")
            }
            val text = extractDeepSeekChatText(root)
            require(text.isNotBlank()) { "DeepSeek returned an empty completion." }
            val finalText = if (finishReason == "length") {
                text + "\n\n[DeepSeek reached its output token limit; this response may be incomplete.]"
            } else text
            val assistantMessageJson = message.toString().takeIf { it.length <= MAX_HISTORY_MESSAGE_CHARS }
            return ModelResponse(finalText, id, deepSeekAssistantMessageJson = assistantMessageJson)
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun executeStreaming(secret: String, model: String, request: ModelRequest, fileIds: List<String>): ModelResponse {
        val connection = openConnection(secret, true, if (fileIds.isNotEmpty()) FILE_CHAT_READ_TIMEOUT_MS else READ_TIMEOUT_MS)
        activeConnection = connection
        try {
            writePayload(connection, buildDeepSeekChatPayload(model, request.prompt, request.image, stream = true, fileIds = fileIds, conversationHistory = request.deepSeekConversationHistory))
            val status = connection.responseCode
            if (status !in 200..299) throw httpError(connection, status, readResponse(connection, status))
            val output = StringBuilder()
            val citations = LinkedHashMap<String, DeepSeekCitation>()
            val reasoningContent = StringBuilder()
            var finalAnnotations: JSONArray? = null
            var finalServerToolCalls: JSONArray? = null
            var finalTitle: String? = null
            var sawDone = false
            var finishReason: String? = null
            connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.length > MAX_SSE_LINE_CHARS) throw IOException("DeepSeek SSE event exceeded the mobile safety limit.")
                    if (!line.startsWith("data:")) continue
                    val data = line.substringAfter("data:").trim()
                    if (data.isBlank()) continue
                    if (data == "[DONE]") {
                        sawDone = true
                        break
                    }
                    val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val choice = event.optJSONArray("choices")?.optJSONObject(0)
                    finishReason = (choice?.opt("finish_reason") as? String) ?: finishReason
                    val deltaObject = choice?.optJSONObject("delta")
                    if (deltaObject != null) {
                        (deltaObject.opt("reasoning_content") as? String)?.let { reasoningDelta ->
                            if (reasoningContent.length + reasoningDelta.length <= MAX_HISTORY_MESSAGE_CHARS) reasoningContent.append(reasoningDelta)
                        }
                        deltaObject.optJSONArray("annotations")?.let { incomingAnnotations ->
                            val accumulated = finalAnnotations ?: JSONArray().also { finalAnnotations = it }
                            mergeDeepSeekAnnotations(accumulated, incomingAnnotations)
                        }
                        deltaObject.optJSONArray("server_tool_calls")?.let { incomingToolCalls ->
                            val accumulated = finalServerToolCalls ?: JSONArray().also { finalServerToolCalls = it }
                            mergeDeepSeekServerToolCalls(accumulated, incomingToolCalls)
                        }
                        (deltaObject.opt("title") as? String)?.let { finalTitle = it }
                    }
                    val apiError = event.optJSONObject("error")
                    if (apiError != null) {
                        throw IOException("DeepSeek streaming generation failed: " + apiError.optString("message").take(500))
                    }
                    extractDeepSeekStreamCitations(event).forEach { citations[it.url] = it }
                    val delta = extractDeepSeekStreamDelta(event) ?: continue
                    require(output.length + delta.length <= MAX_RESPONSE_CHARS) {
                        "DeepSeek response exceeded the mobile output safety limit."
                    }
                    output.append(delta)
                    request.onToken?.invoke(delta)
                }
            }
            check(sawDone) { "DeepSeek stream ended before the completion marker; partial output was discarded." }
            if (finishReason == "content_filter") {
                throw IOException("DeepSeek content safety review blocked this response.")
            }
            val answerText = output.toString().trim()
            require(answerText.isNotBlank()) { "DeepSeek streaming response contained no text deltas." }
            var text = appendDeepSeekCitations(answerText, citations.values)
            if (finishReason == "length") {
                text += "\n\n[DeepSeek reached its output token limit; this response may be incomplete.]"
            }
            require(text.length <= MAX_RESPONSE_CHARS) { "DeepSeek response and citations exceeded the mobile output safety limit." }
            val assistantMessage = JSONObject().put("role", "assistant").put("content", answerText)
            if (reasoningContent.isNotBlank()) assistantMessage.put("reasoning_content", reasoningContent.toString())
            finalAnnotations?.let { assistantMessage.put("annotations", it) }
            finalServerToolCalls?.let { assistantMessage.put("server_tool_calls", it) }
            finalTitle?.let { assistantMessage.put("title", it) }
            val assistantMessageJson = assistantMessage.toString().takeIf { it.length <= MAX_HISTORY_MESSAGE_CHARS }
            return ModelResponse(text, id, deepSeekAssistantMessageJson = assistantMessageJson)
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun getOrUploadFile(secret: String, file: ModelFileAttachment): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(secret.toByteArray(StandardCharsets.UTF_8))
        digest.update(0.toByte())
        digest.update(file.fileName.toByteArray(StandardCharsets.UTF_8))
        digest.update(0.toByte())
        digest.update(file.mimeType.toByteArray(StandardCharsets.UTF_8))
        digest.update(0.toByte())
        digest.update(file.purpose.toByteArray(StandardCharsets.UTF_8))
        digest.update(0.toByte())
        val key = digest.digest(file.bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        synchronized(uploadedFileCache) {
            val now = System.currentTimeMillis()
            val iterator = uploadedFileCache.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().value.expiresAtMillis <= now) iterator.remove()
            }
            uploadedFileCache[key]?.let { return it.id }
            val fileId = uploadFile(secret, file)
            uploadedFileCache[key] = CachedFile(fileId, now + FILE_CACHE_TTL_MS)
            while (uploadedFileCache.size > MAX_CACHED_FILES) {
                val oldest = uploadedFileCache.entries.iterator()
                if (oldest.hasNext()) {
                    oldest.next()
                    oldest.remove()
                }
            }
            return fileId
        }
    }

    private fun uploadFile(secret: String, file: ModelFileAttachment): String {
        require(file.bytes.isNotEmpty() && file.bytes.size <= ModelFileAttachment.MAX_BYTES) {
            "DeepSeek document exceeds the 16 MiB mobile upload limit."
        }
        val boundary = "----Deadshot${UUID.randomUUID().toString().replace("-", "")}"
        val connection = (URL(DEEPSEEK_FILES_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = FILE_UPLOAD_TIMEOUT_MS
            doOutput = true
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $secret")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        activeConnection = connection
        try {
            connection.outputStream.use { output ->
                fun writeText(value: String) {
                    output.write(value.toByteArray(StandardCharsets.UTF_8))
                }
                writeText("--$boundary\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\n${file.purpose}\r\n")
                writeText("--$boundary\r\nContent-Disposition: form-data; name=\"expires_after[anchor]\"\r\n\r\ncreated_at\r\n")
                writeText("--$boundary\r\nContent-Disposition: form-data; name=\"expires_after[seconds]\"\r\n\r\n86400\r\n")
                writeText("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.fileName}\"\r\n")
                writeText("Content-Type: ${file.mimeType}\r\n\r\n")
                output.write(file.bytes)
                writeText("\r\n--$boundary--\r\n")
            }
            val status = connection.responseCode
            val body = readResponse(connection, status)
            if (status !in 200..299) throw httpError(connection, status, body)
            val fileId = JSONObject(body).optString("id").orEmpty()
            require(fileId.matches(Regex("^file-api-[A-Za-z0-9_-]{8,128}$"))) {
                "DeepSeek returned an invalid file reference."
            }
            return fileId
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection.disconnect()
        }
    }

    private fun openConnection(secret: String, stream: Boolean, readTimeoutMs: Int = READ_TIMEOUT_MS): HttpURLConnection =
        (URL(DEEPSEEK_CHAT_COMPLETIONS_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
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
        const val FILE_UPLOAD_TIMEOUT_MS = 250_000
        const val FILE_CHAT_READ_TIMEOUT_MS = 120_000
        private const val FILE_CACHE_TTL_MS = 23 * 60 * 60 * 1_000L
        private const val MAX_CACHED_FILES = 32
        const val MAX_PROMPT_CHARS = 60_000
        private const val MAX_RESPONSE_CHARS = 512 * 1024
        private const val MAX_SSE_LINE_CHARS = 64 * 1024
        private val MODEL_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,79}$")
        private val RETRYABLE_CODES = setOf(408, 429, 500, 502, 503, 504)
    }
}
