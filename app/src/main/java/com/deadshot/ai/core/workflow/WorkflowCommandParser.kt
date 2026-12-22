package com.deadshot.ai.core.workflow

data class WorkflowCommandIntent(
    val isExplicitCommand: Boolean,
    val request: String? = null,
    val error: String? = null
)

/**
 * Recognises the owner's explicit /workflow command. The payload remains natural
 * language and is converted to a strict skill allowlist plan by the Master Brain;
 * this parser never executes code or interprets shell syntax.
 */
object WorkflowCommandParser {
    private const val PREFIX = "/workflow"
    private const val MAX_REQUEST_CHARS = 4_000

    fun parse(input: String): WorkflowCommandIntent {
        val trimmed = input.trim()
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) {
            return WorkflowCommandIntent(isExplicitCommand = false)
        }
        val boundary = trimmed.getOrNull(PREFIX.length)
        if (boundary != null && !boundary.isWhitespace()) {
            return WorkflowCommandIntent(isExplicitCommand = false)
        }
        val request = trimmed.substring(PREFIX.length).trim()
        if (request.isBlank()) {
            return WorkflowCommandIntent(
                isExplicitCommand = true,
                error = "Usage: /workflow <describe the workflow you want DEADSHOT to run>."
            )
        }
        if (request.length > MAX_REQUEST_CHARS) {
            return WorkflowCommandIntent(
                isExplicitCommand = true,
                error = "Workflow command exceeds the $MAX_REQUEST_CHARS-character request limit."
            )
        }
        return WorkflowCommandIntent(isExplicitCommand = true, request = request)
    }
}
