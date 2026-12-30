package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.mcp.McpServerRegistry
import com.deadshot.ai.core.mcp.McpStreamableHttpClient
import com.deadshot.ai.core.mcp.McpToolInputSchemaValidator
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Bridges configured Streamable HTTP MCP servers into the Workflow Bridge Superpower.
 * Server identity and credentials come only from encrypted host settings. The caller
 * must approve every invocation; advertised tools are re-discovered and schema-checked
 * immediately before execution. MCP output is untrusted remote data.
 */
class McpWorkflowToolConnector(
    private val servers: McpServerRegistry,
    private val client: McpStreamableHttpClient
) : WorkflowToolConnector {
    override val id: String = CONNECTOR_ID
    override val remoteOnly: Boolean = true
    override val requiresVerifiedCloudProviderForPrivateData: Boolean = false
    override val requiredCapabilities: Set<String> = emptySet()
    override val isConnected: Boolean
        get() = runCatching { servers.listServerIds().any { servers.get(it)?.enabled == true } }.getOrDefault(false)

    override fun requiresOwnerApproval(action: String): Boolean = true

    override suspend fun execute(action: String, payload: String): WorkflowToolResult {
        require(action.length <= MAX_ACTION_CHARS) { "MCP connector action is too long." }
        val fields = action.split('|', limit = 2)
        require(fields.size == 2) { "MCP action must contain server_id|tool_name." }
        val serverId = fields[0].trim()
        val toolName = fields[1].trim()
        require(serverId.matches(Regex("^[a-z][a-z0-9_-]{1,39}$"))) { "MCP server ID is invalid." }
        require(toolName.matches(Regex("^[A-Za-z0-9_.-]{1,100}$"))) { "MCP tool name is invalid." }
        require(payload.isNotBlank() && payload.length <= MAX_PAYLOAD_CHARS) {
            "MCP tool arguments must be a non-empty JSON object no larger than 16,000 characters."
        }
        val arguments = JSONObject(payload)
        val config = servers.get(serverId)
            ?: throw IllegalArgumentException("MCP server '$serverId' is not configured.")
        require(config.enabled) { "MCP connector '$serverId' is disabled." }
        val advertised = client.listTools(config).singleOrNull { it.name == toolName }
            ?: throw IllegalArgumentException("MCP tool '$toolName' is not currently advertised by server '$serverId'.")
        McpToolInputSchemaValidator.validate(advertised.inputSchema, arguments)
        val result = client.callTool(config, toolName, arguments)
        val status = if (result.isError) "REMOTE_ERROR" else "RETURNED"
        val receiptInput = "$serverId|$toolName|$status|${result.text}"
        val receipt = MessageDigest.getInstance("SHA-256")
            .digest(receiptInput.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            .take(24)
        return WorkflowToolResult(
            summary = "MCP $status from $serverId/$toolName (untrusted remote result):\n" + result.text.take(MAX_RESULT_CHARS),
            receiptReference = "mcp:$receipt"
        )
    }

    companion object {
        const val CONNECTOR_ID = "mcp"
        private const val MAX_ACTION_CHARS = 160
        private const val MAX_PAYLOAD_CHARS = 16_000
        private const val MAX_RESULT_CHARS = 12_000
    }
}
