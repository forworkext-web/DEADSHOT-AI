package com.deadshot.ai.core.brain

import org.junit.Assert.assertTrue
import org.junit.Test

class FunctionGemmaOutputAdapterTest {
    @Test
    fun convertsOnlyTheApprovedReadOnlyFunction() {
        val raw = """<start_function_call>call:lookup_local_capabilities{query:"screen capture"}<end_function_call>"""
        val normalized = FunctionGemmaOutputAdapter.normalize(raw)
        assertTrue(normalized.contains("<DEADSHOT_TOOL_CALL>"))
        assertTrue(normalized.contains("local_capability_catalog_search"))
        assertTrue(normalized.contains("screen capture"))
    }

    @Test
    fun convertsFunctionGemmaEscapeDelimitedQuery() {
        val raw = """<start_function_call>call:lookup_local_capabilities{query:<escape>স্থানীয় capability খুঁজে দাও<escape>}<end_function_call>"""
        val normalized = FunctionGemmaOutputAdapter.normalize(raw)
        assertTrue(normalized.contains("local_capability_catalog_search"))
        assertTrue(normalized.contains("স্থানীয় capability খুঁজে দাও"))
    }

    @Test
    fun leavesMultipleFunctionCallsUntouchedForFailClosedHandling() {
        val raw = """<start_function_call>call:lookup_local_capabilities{query:<escape>safe query<escape>}<end_function_call><start_function_call>call:delete_files{path:<escape>/<escape>}<end_function_call>"""
        assertTrue(FunctionGemmaOutputAdapter.normalize(raw) == raw)
    }

    @Test
    fun leavesOversizedFunctionOutputUntouched() {
        val raw = """<start_function_call>call:lookup_local_capabilities{query:<escape>${"x".repeat(8_001)}<escape>}<end_function_call>"""
        assertTrue(FunctionGemmaOutputAdapter.normalize(raw) == raw)
    }

    @Test
    fun leavesUnknownFunctionsUntouchedForFailClosedHandling() {
        val raw = """<start_function_call>call:delete_files{path:"/"}<end_function_call>"""
        assertTrue(FunctionGemmaOutputAdapter.normalize(raw) == raw)
    }
}
