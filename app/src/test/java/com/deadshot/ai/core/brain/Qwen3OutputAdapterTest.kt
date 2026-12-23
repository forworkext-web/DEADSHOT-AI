package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Test

class Qwen3OutputAdapterTest {
    @Test fun convertsOnlyTheAllowedCapabilityLookup() {
        val source = """Find the tool.<tool_call>{"name":"lookup_local_capabilities","arguments":{"query":"voice engine Bengali"}}</tool_call>"""
        val result = Qwen3OutputAdapter.normalize(source)
        assertEquals(
            """Find the tool.<DEADSHOT_TOOL_CALL>{"skill_id":"local_capability_catalog_search","instruction":"voice engine Bengali"}</DEADSHOT_TOOL_CALL>""",
            result
        )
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
