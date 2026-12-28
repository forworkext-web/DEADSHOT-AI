package com.deadshot.ai.core.mcp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpPolicyTest {
    @Test fun onlyExplicitNonDestructiveReadOnlyToolsAvoidApproval() {
        assertTrue(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = true, destructiveHint = false))
        assertFalse(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = true, destructiveHint = false, ownerTrustsReadOnlyAnnotations = true))
        assertTrue(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = false, destructiveHint = false))
        assertTrue(McpApprovalPolicy.requiresOwnerApproval(readOnlyHint = true, destructiveHint = true, ownerTrustsReadOnlyAnnotations = true))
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
