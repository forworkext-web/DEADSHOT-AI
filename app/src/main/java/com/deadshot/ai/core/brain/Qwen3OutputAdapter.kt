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

    private const val MAX_TOOL_CALL_CHARS = 2_000
}
