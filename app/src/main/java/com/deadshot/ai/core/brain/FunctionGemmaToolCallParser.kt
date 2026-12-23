package com.deadshot.ai.core.brain

/**
 * Strict parser for FunctionGemma's native text-form function calls.
 *
 * This parser only converts model text into a validated proposal. It never
 * executes tools or grants permissions. The caller must pass the current
 * allowlisted tool/argument contract and route the proposal through the normal
 * SkillRegistry, risk policy and approval manager.
 */
object FunctionGemmaToolCallParser {
    const val START_CALL = "<start_function_call>"
    const val END_CALL = "<end_function_call>"
    const val ESCAPE = "<escape>"
    const val START_RESPONSE = "<start_function_response>"

    private const val MAX_OUTPUT_CHARS = 8_000
    private const val MAX_ARGUMENTS = 16
    private val TOOL_NAME = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
    private val ARGUMENT_NAME = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
    private val ESCAPED_ARGUMENT = Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*<escape>(.*?)<escape>", setOf(RegexOption.DOT_MATCHES_ALL))

    data class ToolContract(
        val allowedArguments: Set<String>,
        val requiredArguments: Set<String> = emptySet()
    ) {
        init {
            require(requiredArguments.all { it in allowedArguments }) {
                "Required FunctionGemma arguments must be part of the allowlist."
            }
        }
    }

    sealed class Result {
        data class NoCall(val visibleText: String) : Result()
        data class Call(
            val toolName: String,
            val arguments: Map<String, String>,
            val visibleText: String
        ) : Result()
        data class Rejected(val visibleText: String, val reason: String) : Result()
    }

    fun parse(rawOutput: String, contracts: Map<String, ToolContract>): Result {
        if (rawOutput.length > MAX_OUTPUT_CHARS) {
            return Result.Rejected("", "FunctionGemma output exceeded the parser size limit.")
        }
        val starts = rawOutput.windowed(START_CALL.length).count { it == START_CALL }
        val ends = rawOutput.windowed(END_CALL.length).count { it == END_CALL }
        if (starts == 0 && ends == 0) {
            return Result.NoCall(rawOutput.replace(START_RESPONSE, "").trim())
        }

        val start = rawOutput.indexOf(START_CALL)
        val end = rawOutput.indexOf(END_CALL)
        val visible = stripCall(rawOutput, start, end)
        fun reject(reason: String) = Result.Rejected(visible, reason)

        if (starts != 1 || ends != 1 || start < 0 || end < start + START_CALL.length) {
            return reject("Malformed or repeated FunctionGemma call markers. No tool was proposed.")
        }

        val callText = rawOutput.substring(start + START_CALL.length, end).trim()
        val nameMatch = Regex("^call:([A-Za-z_][A-Za-z0-9_]{0,63})\\s*\\{(.*)}$", setOf(RegexOption.DOT_MATCHES_ALL))
            .matchEntire(callText) ?: return reject("FunctionGemma call did not match the expected call:name{arguments} format.")
        val toolName = nameMatch.groupValues[1]
        if (!TOOL_NAME.matches(toolName)) return reject("FunctionGemma proposed an invalid tool name.")
        val contract = contracts[toolName] ?: return reject("FunctionGemma proposed a tool outside the current allowlist.")

        val argumentBody = nameMatch.groupValues[2].trim()
        if (argumentBody.isBlank()) {
            if (contract.requiredArguments.isNotEmpty()) {
                return reject("FunctionGemma omitted required tool arguments.")
            }
            return Result.Call(toolName, emptyMap(), visible)
        }

        val matches = ESCAPED_ARGUMENT.findAll(argumentBody).toList()
        if (matches.isEmpty() || matches.size > MAX_ARGUMENTS) {
            return reject("FunctionGemma arguments were missing, malformed or exceeded the argument limit.")
        }
        val remainder = buildString {
            var cursor = 0
            for (match in matches) {
                append(argumentBody.substring(cursor, match.range.first))
                cursor = match.range.last + 1
            }
            append(argumentBody.substring(cursor))
        }.replace(",", "").trim()
        if (remainder.isNotEmpty()) {
            return reject("FunctionGemma included unsupported or non-string argument syntax.")
        }

        val arguments = linkedMapOf<String, String>()
        for (match in matches) {
            val key = match.groupValues[1]
            val value = match.groupValues[2].trim()
            if (!ARGUMENT_NAME.matches(key) || key in arguments) {
                return reject("FunctionGemma repeated or malformed an argument name.")
            }
            if (key !in contract.allowedArguments) {
                return reject("FunctionGemma proposed an argument outside the tool schema.")
            }
            if (value.isBlank() || value.length > 2_000) {
                return reject("FunctionGemma supplied an empty or oversized argument.")
            }
            arguments[key] = value
        }
        if (!arguments.keys.containsAll(contract.requiredArguments)) {
            return reject("FunctionGemma omitted one or more required tool arguments.")
        }
        return Result.Call(toolName, arguments, visible)
    }

    private fun stripCall(raw: String, start: Int, end: Int): String {
        if (start < 0) return raw.replace(END_CALL, "").replace(START_RESPONSE, "").trim()
        if (end < start) return raw.substring(0, start).replace(START_RESPONSE, "").trim()
        return (raw.substring(0, start) + raw.substring(end + END_CALL.length))
            .replace(START_RESPONSE, "")
            .trim()
    }
}
