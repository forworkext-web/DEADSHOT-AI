package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Qwen3OutputAdapterTest {
    @Test fun parsesOnlyOneStrictRegisteredSkillCallEnvelope() {
        val source = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_story_architect","instruction":"Create a concise story arc."}}</tool_call>"""
        val call = Qwen3OutputAdapter.parseSkillToolCall(source)
        assertEquals("documentary_story_architect", call?.skillId)
        assertEquals("Create a concise story arc.", call?.instruction)
    }

    @Test fun rejectsExtraArgumentsAndMultipleSkillCalls() {
        val extra = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_story_architect","instruction":"Draft","ownerApproved":true}}</tool_call>"""
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(extra))
        val multiple = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_story_architect","instruction":"a"}}</tool_call><tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_scriptwriter","instruction":"b"}}</tool_call>"""
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(multiple))
    }

    @Test fun rejectsUnknownToolNamesAndUnexpectedFields() {
        val unknownName = """<tool_call>{"name":"lookup_local_capabilities","arguments":{"query":"voice"}}</tool_call>"""
        val extraRoot = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_story_architect","instruction":"Draft"},"mode":"automatic"}</tool_call>"""
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(unknownName))
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(extraRoot))
    }

    @Test fun rejectsBlankOrOversizedInstructionsAndMalformedIds() {
        val blank = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_story_architect","instruction":" "}}</tool_call>"""
        val badId = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"../secret","instruction":"Draft"}}</tool_call>"""
        val instruction = "x".repeat(12_001)
        val large = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"documentary_story_architect","instruction":"$instruction"}}</tool_call>"""
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(blank))
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(badId))
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(large))
    }

    @Test fun ordinaryTextAndLegacyCallsAreNotConverted() {
        assertNull(Qwen3OutputAdapter.parseSkillToolCall("Hello from Qwen3."))
        assertNull(Qwen3OutputAdapter.parseSkillToolCall(
            """<tool_call>{"name":"lookup_local_capabilities","arguments":{"query":"voice"}}</tool_call>"""
        ))
    }
}