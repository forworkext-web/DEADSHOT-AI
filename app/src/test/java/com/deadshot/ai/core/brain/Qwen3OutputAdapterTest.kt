package com.deadshot.ai.core.brain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Qwen3OutputAdapterTest {
    @Test fun convertsOnlyTheAllowedCapabilityLookup() {
        val source = """Find the tool.<tool_call>{"name":"lookup_local_capabilities","arguments":{"query":"voice engine Bengali"}}</tool_call>"""
        val result = Qwen3OutputAdapter.normalize(source)
        val startMarker = "<DEADSHOT_TOOL_CALL>"
        val endMarker = "</DEADSHOT_TOOL_CALL>"
        val start = result.indexOf(startMarker)
        val end = result.indexOf(endMarker)
        assertTrue(start >= 0 && end > start)
        assertEquals("Find the tool.", result.substring(0, start))
        val payload = JSONObject(result.substring(start + startMarker.length, end))
        assertEquals("local_capability_catalog_search", payload.getString("skill_id"))
        assertEquals("voice engine Bengali", payload.getString("instruction"))
        assertEquals("", result.substring(end + endMarker.length))
    }

    @Test fun rejectsUnknownToolNames() {
        val source = """<tool_call>{"name":"delete_files","arguments":{"query":"all"}}</tool_call>"""
        assertEquals(source, Qwen3OutputAdapter.normalize(source))
    }

    @Test fun rejectsMultipleCallsRatherThanExecutingAValidSubset() {
        val source = """<tool_call>{"name":"lookup_local_capabilities","arguments":{"query":"a"}}</tool_call><tool_call>{"name":"lookup_local_capabilities","arguments":{"query":"b"}}</tool_call>"""
        assertEquals(source, Qwen3OutputAdapter.normalize(source))
    }

    @Test fun leavesOrdinaryTextUnchanged() {
        val source = "Hello from Qwen3."
        assertEquals(source, Qwen3OutputAdapter.normalize(source))
    }
}
