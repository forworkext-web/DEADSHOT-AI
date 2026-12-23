package com.deadshot.ai.core.brain

/**
 * Converts FunctionGemma's native function-call text into the app's existing
 * strict, allowlisted read-only skill envelope. Unknown calls are never executed.
 */
object FunctionGemmaOutputAdapter {
    private val callPattern = Regex(
        """<start_function_call>\s*call:lookup_local_capabilities\s*\{\s*query\s*:\s*["']((?:\\.|[^"'\\])*)["']\s*}\s*<end_function_call>"""
    )

    fun normalize(raw: String): String {
        val match = callPattern.find(raw) ?: return raw
        val query = match.groupValues[1]
            .replace("\\\"", "\"")
            .replace("\\n", " ")
            .replace("\\\\", "\\")
            .trim()
            .takeIf { it.isNotBlank() && it.length <= 800 } ?: return raw
        val payload = org.json.JSONObject()
            .put("skill_id", "local_capability_catalog_search")
            .put("instruction", query)
            .toString()
        return raw.replaceRange(match.range, "<DEADSHOT_TOOL_CALL>$payload</DEADSHOT_TOOL_CALL>")
    }
}
