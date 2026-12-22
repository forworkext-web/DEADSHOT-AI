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
 * Strict, fail-closed parser for FunctionGemma calls. A call is executable only
 * when its exact skill ID is registered AND the adapter explicitly implements
 * FunctionCallableSkill. Model output cannot choose risk, permissions or action type.
 */
object SkillInvocationParser {
    const val START = "<DEADSHOT_TOOL_CALL>"
    const val END = "</DEADSHOT_TOOL_CALL>"
    const val READ_ONLY_SKILL_ID = "local_capability_catalog_search"
    private const val MAX_PAYLOAD_CHARS = 2_500
    private const val MAX_QUERY_CHARS = 800

    fun parse(raw: String, registry: SkillRegistry): ParsedSkillOutput {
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

            fun rejected(reason: String) = ParsedSkillOutput(
                visibleText = visibleText.ifBlank { "I could not run the requested offline action." },
                warning = reason
            )
            if (functionStarts != 1 || functionEnds != 1 || startIndex < 0 ||
                endIndex < startIndex + functionStart.length
            ) {
                return rejected("Malformed or repeated FunctionGemma call markers were ignored. No action was executed.")
            }

            val callBody = raw.substring(startIndex + functionStart.length, endIndex).trim()
            val genericCall = Regex(
                """^call:deadshot_run_local_skill\{skill_id:<escape>([A-Za-z0-9._-]{1,100})<escape>,instruction:<escape>([\s\S]*?)<escape>\}$"""
            ).matchEntire(callBody)
            val legacyCatalogCall = Regex(
                """^call:local_capability_catalog_search\{query:<escape>([\s\S]*?)<escape>\}$"""
            ).matchEntire(callBody)

            val skillId: String
            val instruction: String
            if (genericCall != null) {
                skillId = genericCall.groupValues[1].trim()
                instruction = genericCall.groupValues[2].trim()
            } else if (legacyCatalogCall != null) {
                skillId = READ_ONLY_SKILL_ID
                instruction = legacyCatalogCall.groupValues[1].trim()
            } else {
                return rejected("FunctionGemma requested an unsupported or malformed function. No action was executed.")
            }

            val callable = registry.find(skillId) as? FunctionCallableSkill
                ?: return rejected("The requested function is not a registered offline-callable skill. No action was executed.")
            val contract = callable.functionToolContract
            if (instruction.isBlank() || instruction.length > contract.maxInstructionChars) {
                return rejected("The function instruction was empty or exceeded this skill's size limit. No action was executed.")
            }

            val task = BrainTask(
                id = UUID.randomUUID().toString(),
                instruction = instruction,
                skillId = skillId,
                actionKind = contract.actionKind,
                requiresApproval = contract.requiresApproval
            )
            return ParsedSkillOutput(
                visibleText = visibleText.ifBlank { "Preparing " + callable.displayName + "…" },
                task = task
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
        val json = try { JSONObject(payload) } catch (_: Exception) {
            return rejected("The tool request was not valid JSON. No tool was executed.")
        }
        val keys = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) keys += iterator.next()
        if (keys != setOf("skill_id", "instruction")) {
            return rejected("The tool request contained unsupported fields. No tool was executed.")
        }
        val skillId = json.optString("skill_id").trim()
        val callable = registry.find(skillId) as? FunctionCallableSkill
            ?: return rejected("The requested skill is not in the offline-callable allowlist. No tool was executed.")
        val instruction = json.optString("instruction").trim()
        if (instruction.isBlank() || instruction.length > callable.functionToolContract.maxInstructionChars ||
            instruction.length > MAX_QUERY_CHARS
        ) {
            return rejected("The local tool instruction was empty or too long. No tool was executed.")
        }
        val contract = callable.functionToolContract
        return ParsedSkillOutput(
            visibleText = visible.ifBlank { "Preparing " + callable.displayName + "…" },
            task = BrainTask(
                id = UUID.randomUUID().toString(),
                instruction = instruction,
                skillId = skillId,
                actionKind = contract.actionKind,
                requiresApproval = contract.requiresApproval
            )
        )
    }

    private fun stripToolBlock(raw: String, start: Int, end: Int): String {
        if (start < 0) return raw.replace(END, "").trim()
        if (end < start) return raw.substring(0, start).trim()
        return (raw.substring(0, start) + raw.substring(end + END.length)).trim()
    }
}
