package com.deadshot.ai

import com.deadshot.ai.core.brain.FunctionGemmaToolCallParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FunctionGemmaToolCallParserTest {
    private val contracts = mapOf(
        "search_web" to FunctionGemmaToolCallParser.ToolContract(
            allowedArguments = setOf("query"),
            requiredArguments = setOf("query")
        ),
        "set_alarm" to FunctionGemmaToolCallParser.ToolContract(
            allowedArguments = setOf("time", "label"),
            requiredArguments = setOf("time")
        )
    )

    @Test
    fun parsesOneEscapedStringArgumentAndKeepsOnlyVisibleText() {
        val raw = "Searching now. <start_function_call>call:search_web{query:<escape>latest Android 11 security updates<escape>}<end_function_call><start_function_response>"

        val parsed = FunctionGemmaToolCallParser.parse(raw, contracts)

        assertTrue(parsed is FunctionGemmaToolCallParser.Result.Call)
        parsed as FunctionGemmaToolCallParser.Result.Call
        assertEquals("search_web", parsed.toolName)
        assertEquals("latest Android 11 security updates", parsed.arguments["query"])
        assertEquals("Searching now.", parsed.visibleText)
    }

    @Test
    fun parsesMultipleAllowedArguments() {
        val raw = "<start_function_call>call:set_alarm{time:<escape>07:30<escape>, label:<escape>Wake up, please<escape>}<end_function_call>"

        val parsed = FunctionGemmaToolCallParser.parse(raw, contracts)

        assertTrue(parsed is FunctionGemmaToolCallParser.Result.Call)
        parsed as FunctionGemmaToolCallParser.Result.Call
        assertEquals("07:30", parsed.arguments["time"])
        assertEquals("Wake up, please", parsed.arguments["label"])
    }

    @Test
    fun rejectsUnknownToolAndUnknownArguments() {
        val unknownTool = FunctionGemmaToolCallParser.parse(
            "<start_function_call>call:delete_everything{query:<escape>all<escape>}<end_function_call>",
            contracts
        )
        val unknownArgument = FunctionGemmaToolCallParser.parse(
            "<start_function_call>call:search_web{query:<escape>news<escape>, shell:<escape>rm -rf<escape>}<end_function_call>",
            contracts
        )

        assertTrue(unknownTool is FunctionGemmaToolCallParser.Result.Rejected)
        assertTrue(unknownArgument is FunctionGemmaToolCallParser.Result.Rejected)
    }

    @Test
    fun rejectsMissingRequiredArgumentAndRepeatedCalls() {
        val missing = FunctionGemmaToolCallParser.parse(
            "<start_function_call>call:search_web{}<end_function_call>",
            contracts
        )
        val repeated = FunctionGemmaToolCallParser.parse(
            "<start_function_call>call:search_web{query:<escape>one<escape>}<end_function_call><start_function_call>call:search_web{query:<escape>two<escape>}<end_function_call>",
            contracts
        )

        assertTrue(missing is FunctionGemmaToolCallParser.Result.Rejected)
        assertTrue(repeated is FunctionGemmaToolCallParser.Result.Rejected)
    }

    @Test
    fun returnsOrdinaryTextWhenNoToolCallExists() {
        val parsed = FunctionGemmaToolCallParser.parse("No tool is needed.<end_of_turn>", contracts)

        assertTrue(parsed is FunctionGemmaToolCallParser.Result.NoCall)
        assertEquals("No tool is needed.<end_of_turn>", (parsed as FunctionGemmaToolCallParser.Result.NoCall).visibleText)
    }
}
