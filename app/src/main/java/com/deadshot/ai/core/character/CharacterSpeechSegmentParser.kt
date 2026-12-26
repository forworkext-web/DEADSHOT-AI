package com.deadshot.ai.core.character

/** A bounded speech segment tagged with the character that authored its debate round. */
data class CharacterSpeechSegment(
    val mode: CharacterMode,
    val text: String
)

/**
 * Splits the explicit headings emitted by DualCharacterDebateSkill.
 * Joint synthesis and verification use the caller's current character voice.
 */
object CharacterSpeechSegmentParser {
    private val heading = Regex("^##\\s+(NORMAL|DARK|JOINT COUNCIL|VERIFICATION NOTE)\\b.*$", RegexOption.IGNORE_CASE)

    fun parse(markdown: String, fallback: CharacterMode): List<CharacterSpeechSegment> {
        if (markdown.isBlank()) return emptyList()
        val segments = mutableListOf<CharacterSpeechSegment>()
        var currentMode = fallback
        val content = StringBuilder()

        fun flush() {
            val text = content.toString().trim()
            if (text.isNotBlank()) segments += CharacterSpeechSegment(currentMode, text)
            content.setLength(0)
        }

        markdown.lineSequence().forEach { line ->
            val match = heading.matchEntire(line.trim())
            if (match != null) {
                flush()
                currentMode = when (match.groupValues[1].uppercase()) {
                    "NORMAL" -> CharacterMode.NORMAL
                    "DARK" -> CharacterMode.DARK
                    else -> fallback
                }
            } else {
                content.appendLine(line)
            }
        }
        flush()
        return segments
    }
}
