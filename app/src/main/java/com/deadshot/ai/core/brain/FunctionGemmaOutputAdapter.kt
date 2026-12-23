package com.deadshot.ai.core.brain

import org.json.JSONObject

/**
 * Converts FunctionGemma's native function-call text into the app's existing
 * strict, allowlisted read-only skill envelope. Unknown calls are never executed.
 */
object FunctionGemmaOutputAdapter {
    private val callPattern = Regex(
        """<start_function_call>\\s*call:lookup_local_capabilities\\s*\\{\\s*query\\s*:\\s*["']((?:\\\\.|[^"'\\\\])*)["']\\s*}\\s*<end_function_call>"""
    )

    fun normalize(raw: String): String {
        val match = callPattern.find(raw) ?: return raw
        val query = runCatching {
            val escaped = match.groupValues[1]
            JSONObject("{\"value\":\"$escaped\"}").optString("value").trim()
        }.getOrNull()?.takeIf { it.isNotBlank() && it.length <= 800 } ?: return raw
        val payload = JSONObject()
            .put("skill_id", "local_capability_catalog_search")
            .put("instruction", query)
            .toString()
        return raw.replaceRange(
            match.range,
            SkillCallMarkers.START + payload + SkillCallMarkers.END
        )
    }
}

private object SkillCallMarkers {
    const val START = "<DEADSHOT_TOOL_CALL>"
    const val END = "</DEADSHOT_TOOL_CALL>"
}
