package com.deadshot.ai.core.character

/** Speech segment attributed to a character or a named Board member. */
data class CharacterSpeechSegment(
    val mode: CharacterMode,
    val text: String,
    val speakerId: String? = null
)

/**
 * Parses Normal/Dark debate headings and stable Board member IDs.
 * If only one offline TTS voice is installed, AudioSpeechOutput uses stable
 * role-specific pitch/rate profiles so members remain distinguishable.
 */
object CharacterSpeechSegmentParser {
    private val characterHeading = Regex("^##\\s+(NORMAL|DARK|JOINT COUNCIL|VERIFICATION NOTE|BOARD CONSENSUS)\\b.*$", RegexOption.IGNORE_CASE)
    private val agentHeading = Regex("^##\\s+(N[1-3]|D[1-3])\\s*(?:[|·—-].*)?$", RegexOption.IGNORE_CASE)

    fun parse(markdown: String, fallback: CharacterMode): List<CharacterSpeechSegment> {
        if (markdown.isBlank()) return emptyList()
        val segments = mutableListOf<CharacterSpeechSegment>()
        var currentMode = fallback
        var currentSpeakerId: String? = null
        val content = StringBuilder()

        fun flush() {
            val text = content.toString().trim()
            if (text.isNotBlank()) segments += CharacterSpeechSegment(currentMode, text, currentSpeakerId)
            content.setLength(0)
        }

        markdown.lineSequence().forEach { line ->
            val normalized = line.trim()
            val agent = agentHeading.matchEntire(normalized)
            val character = characterHeading.matchEntire(normalized)
            when {
                agent != null -> {
                    flush()
                    currentSpeakerId = agent.groupValues[1].uppercase()
                    currentMode = if (currentSpeakerId!!.startsWith("D")) CharacterMode.DARK else CharacterMode.NORMAL
                }
                character != null -> {
                    flush()
                    currentSpeakerId = null
                    currentMode = when (character.groupValues[1].uppercase()) {
                        "NORMAL" -> CharacterMode.NORMAL
                        "DARK" -> CharacterMode.DARK
                        else -> fallback
                    }
                }
                else -> content.appendLine(line)
            }
        }
        flush()
        return segments
    }
}