package com.deadshot.ai.core.mcp

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject

data class McpToolDescriptor(
    val name: String,
    val description: String,
    val inputSchema: JSONObject
)

data class McpToolCallResult(
    val text: String,
    val isError: Boolean,
    val structuredContent: JSONObject?
)

data class McpResourceDescriptor(
    val uri: String,
    val name: String,
    val description: String,
    val mimeType: String?
)

data class McpPromptDescriptor(
    val name: String,
    val description: String,
    val argumentsSchema: JSONArray
)

/**
 * MCP Streamable HTTP client (JSON-RPC 2.0). Redirects are rejected so bearer
 * tokens cannot be forwarded to another origin. Request/response sizes and
 * operation time are bounded. Server results are returned as untrusted data.
 */
class McpStreamableHttpClient {
    private val requestIds = AtomicLong(1L)

    suspend fun listTools(config: McpServerConfig): List<McpToolDescriptor> = withContext(Dispatchers.IO) {
        val session = initialize(config)
        val collected = mutableListOf<McpToolDescriptor>()
        var cursor: String? = null
        var page = 0
        do {
            page++
            require(page <= MAX_TOOL_PAGES) { "MCP server exceeded the maximum tool-list page count." }
            val params = JSONObject()
            cursor?.let { params.put("cursor", it) }
            val result = request(config, session, "tools/list", params)
            val tools = result.optJSONArray("tools") ?: JSONArray()
            require(collected.size + tools.length() <= MAX_TOOLS) { "MCP server advertised too many tools." }
            for (index in 0 until tools.length()) {
                val tool = tools.optJSONObject(index) ?: continue
                val name = tool.optString("name")
                require(name.matches(Regex("^[A-Za-z0-9_.-]{1,100}$"))) { "MCP tool name is invalid." }
                val inputSchema = tool.optJSONObject("inputSchema")
                    ?: throw IllegalArgumentException("MCP tool '$name' did not provide its required input schema.")
                require(inputSchema.optString("type") == "object") {
                    "MCP tool '$name' input schema must declare type=object."
                }
                collected += McpToolDescriptor(
                    name = name,
                    description = tool.optString("description").take(2_000),
                    inputSchema = inputSchema
                )
            }
            cursor = result.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
        } while (cursor != null)
        collected
    }

    suspend fun listResources(config: McpServerConfig): List<McpResourceDescriptor> = withContext(Dispatchers.IO) {
        val session = initialize(config)
        val collected = mutableListOf<McpResourceDescriptor>()
        var cursor: String? = null
        var page = 0
        do {
            page++
            require(page <= MAX_TOOL_PAGES) { "MCP server exceeded the maximum resource-list page count." }
            val params = JSONObject()
            cursor?.let { params.put("cursor", it) }
            val result = request(config, session, "resources/list", params)
            val resources = result.optJSONArray("resources") ?: JSONArray()
            require(collected.size + resources.length() <= MAX_TOOLS) { "MCP server advertised too many resources." }
            for (index in 0 until resources.length()) {
                val item = resources.optJSONObject(index) ?: continue
                val uri = item.optString("uri").trim()
                val name = item.optString("name").trim()
                if (uri.isBlank() || name.isBlank() || uri.length > MAX_RESOURCE_URI_CHARS) continue
                collected += McpResourceDescriptor(
                    uri = uri,
                    name = name.take(160),
                    description = item.optString("description").take(2_000),
                    mimeType = item.optString("mimeType").takeIf { it.isNotBlank() }?.take(160)
                )
            }
            cursor = result.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
        } while (cursor != null)
        collected
    }

    suspend fun readResource(
        config: McpServerConfig,
        uri: String,
        ownerApproved: Boolean
    ): String = withContext(Dispatchers.IO) {
        require(ownerApproved) { "Reading an MCP resource requires explicit owner approval." }
        require(uri.isNotBlank() && uri.length <= MAX_RESOURCE_URI_CHARS) { "MCP resource URI is invalid." }
        val session = initialize(config)
        val result = request(config, session, "resources/read", JSONObject().put("uri", uri))
        val contents = result.optJSONArray("contents")
            ?: throw IllegalStateException("MCP resources/read returned no contents array.")
        buildString {
            for (index in 0 until contents.length()) {
                val item = contents.optJSONObject(index) ?: continue
                val text = item.optString("text")
                if (text.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(text.take(MAX_RESULT_CHARS))
                } else if (item.has("blob")) {
                    if (isNotEmpty()) append('\n')
                    append("[Binary MCP resource content omitted from this text view.]")
                }
            }
        }.take(MAX_RESULT_CHARS).ifBlank { "MCP resource returned no readable text." }
    }

    suspend fun listPrompts(config: McpServerConfig): List<McpPromptDescriptor> = withContext(Dispatchers.IO) {
        val session = initialize(config)
        val collected = mutableListOf<McpPromptDescriptor>()
        var cursor: String? = null
        var page = 0
        do {
            page++
            require(page <= MAX_TOOL_PAGES) { "MCP server exceeded the maximum prompt-list page count." }
            val params = JSONObject()
            cursor?.let { params.put("cursor", it) }
            val result = request(config, session, "prompts/list", params)
            val prompts = result.optJSONArray("prompts") ?: JSONArray()
            require(collected.size + prompts.length() <= MAX_TOOLS) { "MCP server advertised too many prompts." }
            for (index in 0 until prompts.length()) {
                val item = prompts.optJSONObject(index) ?: continue
                val name = item.optString("name").trim()
                if (!name.matches(Regex("^[A-Za-z0-9_.-]{1,100}$"))) continue
                collected += McpPromptDescriptor(
                    name = name,
                    description = item.optString("description").take(2_000),
                    argumentsSchema = item.optJSONArray("arguments") ?: JSONArray()
                )
            }
            cursor = result.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
        } while (cursor != null)
        collected
    }

    suspend fun getPrompt(
        config: McpServerConfig,
        promptName: String,
        arguments: JSONObject,
        ownerApproved: Boolean
    ): String = withContext(Dispatchers.IO) {
        require(ownerApproved) { "Retrieving an MCP prompt requires explicit owner approval." }
        require(promptName.matches(Regex("^[A-Za-z0-9_.-]{1,100}$"))) { "MCP prompt name is invalid." }
        require(arguments.toString().length <= MAX_REQUEST_CHARS) { "MCP prompt arguments exceed the request size limit." }
        val advertisedPrompt = listPrompts(config).singleOrNull { it.name == promptName }
            ?: throw IllegalArgumentException("MCP prompt is no longer advertised by the selected server.")
        validatePromptArguments(advertisedPrompt.argumentsSchema, arguments)
        val session = initialize(config)
        val result = request(
            config,
            session,
            "prompts/get",
            JSONObject().put("name", promptName).put("arguments", arguments)
        )
        val messages = result.optJSONArray("messages") ?: JSONArray()
        buildString {
            for (index in 0 until messages.length()) {
                val item = messages.optJSONObject(index) ?: continue
                val role = item.optString("role", "unknown").take(40)
                val content = item.optJSONObject("content")
                val text = content?.optString("text").orEmpty()
                if (isNotEmpty()) append('\n')
                append(role).append(": ").append(text.take(4_000))
            }
        }.take(MAX_RESULT_CHARS).ifBlank { "MCP prompt returned no text messages." }
    }

    suspend fun callTool(
        config: McpServerConfig,
        toolName: String,
        arguments: JSONObject
    ): McpToolCallResult = withContext(Dispatchers.IO) {
        require(toolName.matches(Regex("^[A-Za-z0-9_.-]{1,100}$"))) { "MCP tool name is invalid." }
        require(arguments.toString().length <= MAX_REQUEST_CHARS) { "MCP arguments exceed the request size limit." }
        val session = initialize(config)
        val result = request(config, session, "tools/call", JSONObject().put("name", toolName).put("arguments", arguments))
        val content = result.optJSONArray("content") ?: JSONArray()
        val rendered = buildString {
            for (index in 0 until content.length()) {
                val item = content.optJSONObject(index) ?: continue
                when (item.optString("type")) {
                    "text" -> {
                        if (isNotEmpty()) append('\n')
                        append(item.optString("text").take(12_000))
                    }
                    "image", "audio", "resource" -> {
                        if (isNotEmpty()) append('\n')
                        append("[Non-text MCP content omitted from this text receipt: ")
                        append(item.optString("type"))
                        append(']')
                    }
                }
            }
        }.take(MAX_RESULT_CHARS)
        McpToolCallResult(
            text = rendered.ifBlank { "MCP tool returned no text content." },
            isError = result.optBoolean("isError", false),
            structuredContent = result.optJSONObject("structuredContent")
        )
    }

    private suspend fun initialize(config: McpServerConfig): String? {
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", requestIds.getAndIncrement())
            .put("method", "initialize")
            .put("params", JSONObject()
                .put("protocolVersion", PROTOCOL_VERSION)
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "DEADSHOT-AI").put("version", CLIENT_VERSION)))
        val response = post(config, null, payload, allowAccepted = setOf(200))
        val json = parseJsonRpc(response.body)
        val result = json.optJSONObject("result") ?: throw IllegalStateException("MCP initialize returned no result.")
        require(result.optString("protocolVersion") == PROTOCOL_VERSION) {
            "MCP server did not negotiate the supported protocol version $PROTOCOL_VERSION."
        }
        val sessionId = response.sessionId
        val initialized = JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized")
        post(config, sessionId, initialized, allowAccepted = setOf(200, 202))
        return sessionId
    }

    private suspend fun request(config: McpServerConfig, sessionId: String?, method: String, params: JSONObject): JSONObject {
        val id = requestIds.getAndIncrement()
        val payload = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", method)
            .put("params", params)
        val response = post(config, sessionId, payload, allowAccepted = setOf(200))
        val json = parseJsonRpc(response.body)
        require(json.optLong("id", -1L) == id) { "MCP server returned a mismatched JSON-RPC request ID." }
        json.optJSONObject("error")?.let { error ->
            throw IllegalStateException("MCP $method failed: " + error.optString("message", "Remote tool error.").take(500))
        }
        return json.optJSONObject("result") ?: throw IllegalStateException("MCP $method returned no result.")
    }

    private suspend fun post(
        config: McpServerConfig,
        sessionId: String?,
        payload: JSONObject,
        allowAccepted: Set<Int>
    ): HttpResponse = runInterruptible {
        postBlocking(config, sessionId, payload, allowAccepted)
    }

    private fun postBlocking(
        config: McpServerConfig,
        sessionId: String?,
        payload: JSONObject,
        allowAccepted: Set<Int>
    ): HttpResponse {
        // Re-resolve the configured host on the IO dispatcher immediately before each request.
        McpServerRegistry.validateEndpoint(config.endpoint, config.allowLoopbackHttp)
        val connection = (URL(config.endpoint).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json, text/event-stream")
            setRequestProperty("MCP-Protocol-Version", PROTOCOL_VERSION)
            config.bearerToken?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            sessionId?.let { setRequestProperty("Mcp-Session-Id", it) }
        }
        try {
            val bytes = payload.toString().toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_REQUEST_CHARS) { "MCP request is too large." }
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status in 300..399) throw IllegalStateException("MCP endpoint redirects are blocked.")
            if (status == 202 && status in allowAccepted) {
                return HttpResponse("{}", connection.getHeaderField("Mcp-Session-Id"))
            }
            val stream = (if (status >= 400) connection.errorStream else connection.inputStream)
                ?: throw IllegalStateException("MCP server returned an empty response.")
            val body = stream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE_BYTES) { "MCP response exceeds the 1 MiB limit." }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
            require(status in allowAccepted) { "MCP server returned HTTP $status: ${body.take(300)}" }
            return HttpResponse(
                decodeEventStreamIfNeeded(body, connection.contentType),
                connection.getHeaderField("Mcp-Session-Id")
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun decodeEventStreamIfNeeded(body: String, contentType: String?): String {
        if (contentType?.contains("text/event-stream", ignoreCase = true) != true) return body
        val dataLines = body.lineSequence().filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .filter { it.isNotBlank() && it != "[DONE]" }
            .toList()
        return dataLines.lastOrNull() ?: throw IllegalStateException("MCP server returned an empty event stream.")
    }

    private fun parseJsonRpc(body: String): JSONObject {
        val json = JSONObject(body)
        json.optJSONObject("error")?.let {
            throw IllegalStateException("MCP JSON-RPC error: " + it.optString("message", "Unknown error.").take(500))
        }
        return json
    }

    private fun validatePromptArguments(schema: JSONArray, arguments: JSONObject) {
        val known = linkedSetOf<String>()
        for (index in 0 until schema.length()) {
            val item = schema.optJSONObject(index) ?: continue
            val name = item.optString("name").trim()
            if (name.isBlank()) continue
            known += name
            if (item.optBoolean("required", false)) {
                require(arguments.has(name) && !arguments.isNull(name)) {
                    "Required MCP prompt argument '$name' is missing."
                }
            }
        }
        val supplied = arguments.keys().asSequence().toSet()
        require(supplied.all { it in known }) {
            "MCP prompt arguments contain an undeclared property."
        }
    }

    private data class HttpResponse(val body: String, val sessionId: String?)

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        private const val CLIENT_VERSION = "1.0"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val MAX_REQUEST_CHARS = 64 * 1024
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private const val MAX_RESULT_CHARS = 24_000
        private const val MAX_TOOLS = 250
        private const val MAX_RESOURCE_URI_CHARS = 2_048
        private const val MAX_TOOL_PAGES = 20
    }
}
