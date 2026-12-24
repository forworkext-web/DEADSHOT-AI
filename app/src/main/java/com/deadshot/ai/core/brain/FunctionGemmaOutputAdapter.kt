package com.deadshot.ai.core.brain

/** Bridges FunctionGemma native function calls into DEADSHOT's strict allowlisted parser. */
object FunctionGemmaOutputAdapter {
    private val escapeCall = Regex(
        """<start_function_call>\s*call:lookup_local_capabilities\s*\{\s*query\s*:\s*<escape>(.*?)<escape>\s*}\s*<end_function_call>""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )
    private val quotedCall = Regex(
        """<start_function_call>\s*call:lookup_local_capabilities\s*\{\s*query\s*:\s*["']((?:\\.|[^"'\\])*)["']\s*}\s*<end_function_call>"""
    )

    fun normalize(raw: String): String {
        val match = escapeCall.find(raw) ?: quotedCall.find(raw) ?: return raw
        val query = match.groupValues[1]
            .replace("\\n", " ")
            .replace("\\\"", "\"")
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
