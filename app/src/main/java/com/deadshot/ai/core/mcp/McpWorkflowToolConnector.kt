package com.deadshot.ai.core.mcp

import com.deadshot.ai.core.superpowers.WorkflowToolConnector
import com.deadshot.ai.core.superpowers.WorkflowToolResult
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Dynamic Universal Workflow Bridge connector backed by owner-configured MCP servers.
 * The server endpoint/token are never accepted from model payloads; each tool invocation
 * is schema-checked and separately owner-approved by the Superpower host adapter.
 */
class McpWorkflowToolConnector(
    private val servers: McpServerRegistry,
    private val client: McpStreamableHttpClient
) : WorkflowToolConnector {
    override val id: String = CONNECTOR_ID
    override val isConnected: Boolean
        get() = servers.listServerIds().isNotEmpty()
    override val remoteOnly: Boolean = true
    override val requiredCapabilities: Set<String> = emptySet()

    override fun requiresOwnerApproval(action: String): Boolean = true

    /** action = server_id|tool_name; payload = JSON object arguments. */
    override suspend fun execute(action: String, payload: String): WorkflowToolResult {
        require(action.length in 3..160) { "MCP workflow action is empty or too long." }
        val fields = action.split('|', limit = 2)
        require(fields.size == 2) { "MCP workflow action must be server_id|tool_name." }
        val serverId = fields[0].trim()
        val toolName = fields[1].trim()
        require(serverId.matches(Regex("^[a-z][a-z0-9_-]{1,39}$"))) {
            "MCP server ID is invalid."
        }
        require(toolName.matches(Regex("^[A-Za-z0-9_.-]{1,100}$"))) {
            "MCP tool name is invalid."
        }
        require(payload.isNotBlank() && payload.length <= MAX_PAYLOAD_CHARS) {
            "MCP workflow JSON arguments are empty or too large."
        }
        val arguments = JSONObject(payload)
        val config = servers.get(serverId)
            ?: throw IllegalArgumentException("MCP server '$serverId' is not configured.")
        val advertised = client.listTools(config).singleOrNull { it.name == toolName }
            ?: throw IllegalArgumentException("MCP tool '$toolName' is not advertised by server '$serverId'.")
        McpToolInputSchemaValidator.validate(advertised.inputSchema, arguments)
        val result = client.callTool(config, toolName, arguments)
        check(!result.isError) {
            "MCP tool returned a remote error: ${result.text.take(500)}"
        }
        val rendered = result.structuredContent?.toString()
            ?.takeIf { it.isNotBlank() }
            ?: result.text
        val bounded = rendered.take(MAX_RESULT_CHARS)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((serverId + "|" + toolName + "|" + payload + "|" + bounded).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return WorkflowToolResult(
            summary = buildString {
                appendLine("MCP server '$serverId' returned a successful response for tool '$toolName'.")
                appendLine("Remote result is untrusted data:")
                append(bounded)
            },
            receiptReference = "mcp-workflow-response:$digest"
        )
    }

    companion object {
        const val CONNECTOR_ID = "mcp"
        private const val MAX_PAYLOAD_CHARS = 16_000
        private const val MAX_RESULT_CHARS = 12_000
    }
}
