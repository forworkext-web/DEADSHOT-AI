package com.deadshot.ai.core.device

sealed interface OwnerApprovedUiCommand {
    data class TapExactLabel(val label: String) : OwnerApprovedUiCommand
    data class TypeIntoFocusedField(val text: String) : OwnerApprovedUiCommand
}

/**
 * Narrow command grammar for owner-approved accessibility actions.
 * Coordinates, arbitrary gestures, submit/send and destructive commands are not accepted.
 */
object OwnerApprovedUiCommandParser {
    fun parse(instruction: String): OwnerApprovedUiCommand? {
        val value = instruction.trim()
        val tapPrefixes = listOf(
            "phone: tap exact visible text:",
            "tap exact visible text:",
            "tap button labeled:"
        )
        tapPrefixes.firstNotNullOfOrNull { prefix ->
            value.takeIf { it.startsWith(prefix, ignoreCase = true) }
                ?.substring(prefix.length)
                ?.trim()
                ?.trimSurroundingQuotes()
                ?.takeIf { it.isNotBlank() && it.length <= MAX_LABEL_CHARS && '\n' !in it && '\r' !in it }
                ?.let(OwnerApprovedUiCommand::TapExactLabel)
        }?.let { return it }

        val typePrefixes = listOf(
            "phone: type into focused field:",
            "type into focused field:"
        )
        typePrefixes.firstNotNullOfOrNull { prefix ->
            value.takeIf { it.startsWith(prefix, ignoreCase = true) }
                ?.substring(prefix.length)
                ?.trim()
                ?.trimSurroundingQuotes()
                ?.takeIf { it.isNotBlank() && it.length <= MAX_TEXT_CHARS && it.none { ch -> ch == '\u0000' || ch == '\u0008' } }
                ?.let(OwnerApprovedUiCommand::TypeIntoFocusedField)
        }?.let { return it }

        return null
    }

    private fun String.trimSurroundingQuotes(): String {
        val trimmed = trim()
        if (trimmed.length >= 2) {
            val first = trimmed.first()
            val last = trimmed.last()
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'') ||
                (first == '`' && last == '`')
            ) return trimmed.substring(1, trimmed.length - 1).trim()
        }
        return trimmed
    }

    private const val MAX_LABEL_CHARS = 120
    private const val MAX_TEXT_CHARS = 500
}
