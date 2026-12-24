package com.deadshot.ai.core.brain

import org.json.JSONObject

/**
 * Converts the one explicitly allowed Qwen3 text-tool envelope into DEADSHOT's
 * strict host-call marker. The model never receives direct execution authority.
 */
data class Qwen3SkillToolCall(val skillId: String, val instruction: String)

object Qwen3OutputAdapter {
    private val toolCall = Regex(
        """<tool_call>\s*(\{.*?\})\s*</tool_call>""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    fun normalize(raw: String): String {
        val matches = toolCall.findAll(raw).toList()
        if (matches.isEmpty()) return raw
        // Multiple tool calls are rejected as ambiguous; the caller/parser will
        // surface the unsupported request rather than partially executing it.
        if (matches.size != 1) return raw
        val match = matches.single()
        if (match.value.length > MAX_TOOL_CALL_CHARS) return raw

        val call = runCatching { JSONObject(match.groupValues[1]) }.getOrNull() ?: return raw
        if (keys(call) != setOf("name", "arguments")) return raw
        if (call.optString("name") != ALLOWED_TOOL) return raw
        val arguments = call.optJSONObject("arguments") ?: return raw
        if (keys(arguments) != setOf("query")) return raw
        val query = arguments.optString("query").trim()
            .takeIf { it.isNotBlank() && it.length <= MAX_QUERY_CHARS } ?: return raw

        val payload = JSONObject()
            .put("skill_id", "local_capability_catalog_search")
            .put("instruction", query)
            .toString()
        return raw.replaceRange(
            match.range,
            "<DEADSHOT_TOOL_CALL>$payload</DEADSHOT_TOOL_CALL>"
        )
    }


    /** A single, strictly shaped Qwen3 request to execute one host-registered skill. */
    fun parseSkillToolCall(raw: String): Qwen3SkillToolCall? {
        val matches = toolCall.findAll(raw).toList()
        if (matches.size != 1 || matches.single().value.length > MAX_TOOL_CALL_CHARS) return null
        val call = runCatching { JSONObject(matches.single().groupValues[1]) }.getOrNull() ?: return null
        if (keys(call) != setOf("name", "arguments")) return null
        if (call.optString("name") != EXECUTE_SKILL_TOOL) return null
        val arguments = call.optJSONObject("arguments") ?: return null
        if (keys(arguments) != setOf("skill_id", "instruction")) return null
        val skillId = arguments.optString("skill_id").trim()
            .takeIf { it.matches(Regex("^[a-z][a-z0-9_]{2,79}$")) } ?: return null
        val instruction = arguments.optString("instruction").trim()
            .takeIf { it.isNotBlank() && it.length <= MAX_INSTRUCTION_CHARS } ?: return null
        return Qwen3SkillToolCall(skillId, instruction)
    }

    private const val EXECUTE_SKILL_TOOL = "execute_skill"
    private const val MAX_INSTRUCTION_CHARS = 12_000

    private fun keys(json: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) result += iterator.next()
        return result
    }

    private const val ALLOWED_TOOL = "lookup_local_capabilities"
    private const val MAX_TOOL_CALL_CHARS = 2_000
    private const val MAX_QUERY_CHARS = 800
}
