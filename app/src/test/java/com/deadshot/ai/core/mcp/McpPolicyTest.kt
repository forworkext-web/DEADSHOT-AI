package com.deadshot.ai.core.mcp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.McpToolGatewaySkill
import kotlinx.coroutines.runBlocking
import org.junit.Test

class McpPolicyTest {
    @Test fun onlyExplicitNonDestructiveReadOnlyToolsAvoidApproval() {
        assertTrue(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = true, destructiveHint = false))
        assertFalse(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = true, destructiveHint = false, ownerTrustsReadOnlyAnnotations = true))
        assertTrue(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = false, destructiveHint = false))
        assertTrue(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = true, destructiveHint = true, ownerTrustsReadOnlyAnnotations = true))
    }

    @Test fun serverRegistrationRejectsPublicHttpAndPrivateNetworkEndpoints() {
        val manager = McpClientManager()
        assertTrue(runCatching {
            manager.registerServer(McpServerConfig("public_http", "http://example.com/mcp"))
        }.isFailure)
        assertTrue(runCatching {
            manager.registerServer(McpServerConfig("private_host", "https://192.168.1.10/mcp"))
        }.isFailure)
        assertTrue(runCatching {
            manager.registerServer(McpServerConfig("bad_loopback", "http://127.0.0.1:8765/mcp", allowLoopback = true))
        }.isFailure)
        manager.registerServer(
            McpServerConfig("local_sidecar", "http://localhost:8765/mcp", allowLoopback = true)
        )
        assertEquals(listOf("local_sidecar"), manager.registeredServerIds())
    }

    @Test fun gatewayRejectsNonObjectArgumentsBeforeNetworkAccess() = runBlocking {
        val skill = McpToolGatewaySkill(McpClientManager())
        val task = BrainTask(
            id = "mcp-invalid-001",
            instruction = """{"server_id":"missing_server","tool_name":"write","arguments":"not-an-object"}""",
            skillId = skill.id,
            actionKind = ActionKind.READ_CONNECTED_ACCOUNT
        )
        assertTrue(skill.executeWithOwnerApproval(task, ownerApproved = true).isFailure)
    }

    @Test fun schemaValidatorChecksRequiredFieldsAndTypes() {
        val schema = JSONObject()
            .put("type", "object")
            .put("required", JSONArray().put("query"))
            .put("additionalProperties", false)
            .put("properties", JSONObject().put("query", JSONObject().put("type", "string").put("maxLength", 40)))
        McpToolSchemaValidator.validate(schema, JSONObject().put("query", "public topic"))
        assertTrue(runCatching { McpToolSchemaValidator.validate(schema, JSONObject()) }.isFailure)
        assertTrue(runCatching { McpToolSchemaValidator.validate(schema, JSONObject().put("query", 42)) }.isFailure)
        assertTrue(runCatching { McpToolSchemaValidator.validate(schema, JSONObject().put("query", "ok").put("extra", true)) }.isFailure)
    }
}
