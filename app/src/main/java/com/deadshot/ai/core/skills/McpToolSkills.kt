package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import java.security.MessageDigest
import com.deadshot.ai.core.mcp.McpServerRegistry
import com.deadshot.ai.core.mcp.McpStreamableHttpClient
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

class McpToolDiscoverySkill(
    private val servers: McpServerRegistry,
    private val client: McpStreamableHttpClient = McpStreamableHttpClient()
) : DescribedDeadshotSkill {
    override val id = "mcp_tool_discovery"
    override val displayName = "MCP Tool Discovery"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description =
        "List tools exposed by an owner-configured MCP server. Exact command: 'list tools for MCP server: server_id'. Server endpoints and credentials are retrieved from encrypted host settings; model text cannot supply URLs or tokens."

    override suspend fun execute(task: BrainTask): Result<String> = try {
        val prefix = "list tools for mcp server:"
        require(task.instruction.trim().startsWith(prefix, ignoreCase = true)) {
            "Use: list tools for MCP server: server_id"
        }
        val serverId = task.instruction.trim().substringAfter(":", "").trim()
        val config = servers.get(serverId) ?: throw IllegalArgumentException("MCP server '$serverId' is not configured.")
        val tools = client.listTools(config)
        Result.success(buildString {
            appendLine("MCP SERVER: $serverId")
            appendLine("TOOLS: ${tools.size}")
            tools.forEach { tool ->
                appendLine()
                appendLine("- ${tool.name}: ${tool.description.take(500)}")
                appendLine("INPUT SCHEMA: ${tool.inputSchema}")
            }
        }.take(24_000))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}

class McpToolExecutionSkill(
    private val servers: McpServerRegistry,
    private val client: McpStreamableHttpClient = McpStreamableHttpClient()
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ProofAwareDeadshotSkill {
    override val id = "mcp_tool_execution"
    override val displayName = "MCP Tool Execution"
    // Arbitrary remote tools may mutate external state; UNKNOWN forces approval and proof.
    override val actionKind = ActionKind.UNKNOWN

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        if (!output.startsWith("MCP TOOL RECEIPT") || !Regex("(?m)^STATUS: RETURNED$").containsMatchIn(output)) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((task.id + "\\u0000" + output).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SkillExecutionProof(task.id, "mcp-tool-response:$digest", javaClass.name)
    }
    override val description =
        "Call one tool on an owner-configured MCP server. Exact command: 'call MCP tool: server_id | tool_name | {JSON arguments}'. Every tool call requires a separate owner approval. The endpoint and bearer token are taken only from encrypted host settings."

    override fun requiresOwnerApproval(task: BrainTask): Boolean = true

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        require(ownerApproved) { "A separate owner approval is required for every MCP tool call." }
        val prefix = "call mcp tool:"
        val instruction = task.instruction.trim()
        require(instruction.startsWith(prefix, ignoreCase = true)) {
            "Use: call MCP tool: server_id | tool_name | {JSON arguments}"
        }
        val fields = instruction.substringAfter(":", "").split('|', limit = 3)
        require(fields.size == 3) { "MCP command must include server ID, tool name and JSON arguments." }
        val serverId = fields[0].trim()
        val toolName = fields[1].trim()
        val arguments = JSONObject(fields[2].trim())
        val config = servers.get(serverId) ?: throw IllegalArgumentException("MCP server '$serverId' is not configured.")
        val advertised = client.listTools(config).singleOrNull { it.name == toolName }
            ?: throw IllegalArgumentException("MCP tool '$toolName' was not advertised by the selected server.")
        com.deadshot.ai.core.mcp.McpToolInputSchemaValidator.validate(advertised.inputSchema, arguments)
        val result = client.callTool(config, toolName, arguments)
        check(!result.isError) { "MCP tool returned a remote error: ${result.text.take(500)}" }
        Result.success(
            "MCP TOOL RECEIPT\nSERVER: $serverId\nTOOL: $toolName\nSTATUS: RETURNED\n" +
                "RESULT (UNTRUSTED DATA):\n${result.text}"
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}


class McpResourceReadSkill(
    private val servers: McpServerRegistry,
    private val client: McpStreamableHttpClient = McpStreamableHttpClient()
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill {
    override val id = "mcp_resource_read"
    override val displayName = "MCP Resource Reader"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description =
        "Read one MCP resource from an owner-configured server. Exact command: 'read MCP resource: server_id | resource_uri'. Every resource read requires separate owner approval."

    override fun requiresOwnerApproval(task: BrainTask): Boolean = true
    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        require(ownerApproved) { "A separate owner approval is required for every MCP resource read." }
        val instruction = task.instruction.trim()
        require(instruction.startsWith("read mcp resource:", ignoreCase = true)) {
            "Use: read MCP resource: server_id | resource_uri"
        }
        val fields = instruction.substringAfter(":", "").split('|', limit = 2)
        require(fields.size == 2) { "MCP resource command must include server ID and exact resource URI." }
        val config = servers.get(fields[0].trim())
            ?: throw IllegalArgumentException("MCP server '${fields[0].trim()}' is not configured.")
        val resourceUri = fields[1].trim()
        require(client.listResources(config).any { it.uri == resourceUri }) {
            "The requested MCP resource was not advertised by the selected server."
        }
        val content = client.readResource(config, resourceUri, ownerApproved = true)
        Result.success("UNTRUSTED MCP RESOURCE CONTENT\nSERVER: ${config.id}\nURI: ${fields[1].trim()}\n$content")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}

class McpPromptGetSkill(
    private val servers: McpServerRegistry,
    private val client: McpStreamableHttpClient = McpStreamableHttpClient()
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill {
    override val id = "mcp_prompt_get"
    override val displayName = "MCP Prompt Retriever"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description =
        "Retrieve one MCP prompt from an owner-configured server. Exact command: 'get MCP prompt: server_id | prompt_name | {JSON arguments}'. Every prompt retrieval requires separate owner approval."

    override fun requiresOwnerApproval(task: BrainTask): Boolean = true
    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        require(ownerApproved) { "A separate owner approval is required for every MCP prompt retrieval." }
        val instruction = task.instruction.trim()
        require(instruction.startsWith("get mcp prompt:", ignoreCase = true)) {
            "Use: get MCP prompt: server_id | prompt_name | {JSON arguments}"
        }
        val fields = instruction.substringAfter(":", "").split('|', limit = 3)
        require(fields.size == 3) { "MCP prompt command must include server ID, prompt name and JSON arguments." }
        val config = servers.get(fields[0].trim())
            ?: throw IllegalArgumentException("MCP server '${fields[0].trim()}' is not configured.")
        val promptName = fields[1].trim()
        require(client.listPrompts(config).any { it.name == promptName }) {
            "The requested MCP prompt was not advertised by the selected server."
        }
        val arguments = org.json.JSONObject(fields[2].trim())
        val content = client.getPrompt(config, promptName, arguments, ownerApproved = true)
        Result.success("UNTRUSTED MCP PROMPT CONTENT\nSERVER: ${config.id}\nPROMPT: ${fields[1].trim()}\n$content")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
