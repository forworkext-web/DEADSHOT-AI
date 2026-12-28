package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.mcp.McpClientManager
import com.deadshot.ai.core.mcp.McpOwnerApprovalRequiredException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

class McpToolDiscoverySkill(private val manager: McpClientManager) : DescribedDeadshotSkill {
    override val id = "mcp_discover_tools"
    override val displayName = "MCP Tool Discovery"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description = "Discover untrusted tool metadata from an owner-configured MCP server. Discovery never executes tools."

    override suspend fun execute(task: BrainTask): Result<String> = try {
        val json = JSONObject(task.instruction)
        require(json.keys().asSequence().toSet() == setOf("server_id")) { "MCP discovery accepts only server_id." }
        val tools = manager.listTools(json.getString("server_id"))
        Result.success("UNTRUSTED MCP TOOL METADATA — validate each tool and its arguments before use.\n" + tools.joinToString("\n") {
            "${it.name} · readOnly=${it.readOnly} · destructive=${it.destructive} · ${it.description}"
        }.ifBlank { "The MCP server exposed no tools." })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}

class McpToolGatewaySkill(private val manager: McpClientManager) :
    DescribedDeadshotSkill, ApprovalAwareDeadshotSkill {
    override val id = "mcp_tool_gateway"
    override val displayName = "MCP Tool Gateway"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description =
        "Call a previously discovered MCP tool on an owner-configured server. Read-only annotations are trusted only when the owner explicitly enables that server's read-only trust setting; otherwise every tool call requires owner approval. Destructive tools always require approval. Arguments are validated against the discovered input schema."

    override fun requiresOwnerApproval(task: BrainTask): Boolean {
        val json = parse(task.instruction)
        return manager.requiresOwnerApproval(json.getString("server_id"), json.getString("tool_name"))
    }

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        val json = parse(task.instruction)
        val args = json.optJSONObject("arguments") ?: JSONObject()
        val result = manager.callTool(
            serverId = json.getString("server_id"),
            toolName = json.getString("tool_name"),
            arguments = args,
            ownerApproved = ownerApproved
        )
        Result.success(result)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: McpOwnerApprovalRequiredException) {
        Result.failure(SkillExecutionStatusException(TaskStatus.NEEDS_APPROVAL, error.message ?: "MCP tool needs owner approval."))
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun parse(raw: String): JSONObject {
        require(raw.isNotBlank() && raw.length <= 36_000) { "MCP tool request is empty or too large." }
        val json = JSONObject(raw)
        val keys = json.keys()
        val allowed = setOf("server_id", "tool_name", "arguments")
        while (keys.hasNext()) require(keys.next() in allowed) { "MCP request contains an unsupported field." }
        require(json.has("server_id") && json.has("tool_name")) { "MCP request needs server_id and tool_name." }
        return json
    }
}
