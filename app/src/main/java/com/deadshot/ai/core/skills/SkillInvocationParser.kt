package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import org.json.JSONObject
import java.util.UUID

data class ParsedSkillOutput(
    val visibleText: String,
    val task: BrainTask? = null,
    val warning: String? = null
)

/**
 * Strict, fail-closed parser for the one read-only tool currently executable
 * by the runtime. Model output never selects arbitrary commands, action kinds,
 * permission levels, file paths, URLs or executable code.
 */
object SkillInvocationParser {
    const val START = "<DEADSHOT_TOOL_CALL>"
    const val END = "</DEADSHOT_TOOL_CALL>"
    const val READ_ONLY_SKILL_ID = "local_capability_catalog_search"
    private const val MAX_PAYLOAD_CHARS = 2_500
    private const val MAX_QUERY_CHARS = 800

    fun parse(raw: String, registry: SkillRegistry): ParsedSkillOutput {
        // FunctionGemma native format is accepted only for the one local read-only
        // catalogue function currently registered by this application.
        val functionStart = "<start_function_call>"
        val functionEnd = "<end_function_call>"
        val functionStarts = raw.windowed(functionStart.length).count { it == functionStart }
        val functionEnds = raw.windowed(functionEnd.length).count { it == functionEnd }
        if (functionStarts > 0 || functionEnds > 0) {
            val startIndex = raw.indexOf(functionStart)
            val endIndex = raw.indexOf(functionEnd)
            val visibleText = if (startIndex >= 0 && endIndex >= startIndex) {
                (raw.substring(0, startIndex) + raw.substring(endIndex + functionEnd.length)).trim()
            } else raw.replace(functionStart, "").replace(functionEnd, "").trim()
            fun functionRejected(reason: String) = ParsedSkillOutput(
                visibleText = visibleText.ifBlank { "I could not run the requested offline action." },
                warning = reason
            )
            if (functionStarts != 1 || functionEnds != 1 || startIndex < 0 ||
                endIndex < startIndex + functionStart.length
            ) {
                return functionRejected("Malformed or repeated FunctionGemma call markers were ignored. No action was executed.")
            }
            val callBody = raw.substring(startIndex + functionStart.length, endIndex).trim()
            val callMatch = Regex(
                """^call:local_capability_catalog_search\\{query:<escape>(.*?)<escape>\\}$""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            ).matchEntire(callBody)
                ?: return functionRejected("FunctionGemma requested an unsupported or malformed function. No action was executed.")
            val query = callMatch.groupValues[1].trim()
            if (query.isBlank() || query.length > MAX_QUERY_CHARS) {
                return functionRejected("The FunctionGemma search query was empty or too long. No action was executed.")
            }
            val payload = JSONObject()
                .put("skill_id", READ_ONLY_SKILL_ID)
                .put("instruction", query)
                .toString()
            val validated = parse(START + payload + END, registry)
            return validated.copy(
                visibleText = visibleText.ifBlank { "Checking DEADSHOT's local capability catalogue…" }
            )
        }

        val starts = raw.windowed(START.length).count { it == START }
        val ends = raw.windowed(END.length).count { it == END }
        if (starts == 0 && ends == 0) return ParsedSkillOutput(raw.trim())

        val start = raw.indexOf(START)
        val end = raw.indexOf(END)
        val visible = stripToolBlock(raw, start, end)

        fun rejected(reason: String) = ParsedSkillOutput(
            visibleText = visible.ifBlank { "I could not run the requested local tool." },
            warning = reason
        )

        if (starts != 1 || ends != 1 || start < 0 || end < start + START.length) {
            return rejected("Malformed or repeated tool-call markers were ignored. No tool was executed.")
        }

        val payload = raw.substring(start + START.length, end).trim()
        if (payload.isBlank() || payload.length > MAX_PAYLOAD_CHARS) {
            return rejected("The tool request was empty or exceeded its size limit. No tool was executed.")
        }

        val json = try {
            JSONObject(payload)
        } catch (_: Exception) {
            return rejected("The tool request was not valid JSON. No tool was executed.")
        }

        val keys = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) keys += iterator.next()
        if (keys != setOf("skill_id", "instruction")) {
            return rejected("The tool request contained unsupported fields. No tool was executed.")
        }

        val skillId = json.optString("skill_id").trim()
        if (skillId != READ_ONLY_SKILL_ID || registry.find(skillId) == null) {
            return rejected("The requested skill is not in the read-only execution allowlist. No tool was executed.")
        }

        val instruction = json.optString("instruction").trim()
        if (instruction.isBlank() || instruction.length > MAX_QUERY_CHARS) {
            return rejected("The local catalogue query was empty or too long. No tool was executed.")
        }

        val task = BrainTask(
            id = UUID.randomUUID().toString(),
            instruction = instruction,
            skillId = READ_ONLY_SKILL_ID,
            actionKind = ActionKind.READ_LOCAL_FILE,
            requiresApproval = false
        )
        return ParsedSkillOutput(
            visibleText = visible.ifBlank { "Checking DEADSHOT's local capability catalogue…" },
            task = task
        )
    }

    private fun stripToolBlock(raw: String, start: Int, end: Int): String {
        if (start < 0) return raw.replace(END, "").trim()
        if (end < start) return raw.substring(0, start).trim()
        return (raw.substring(0, start) + raw.substring(end + END.length)).trim()
    }
}
