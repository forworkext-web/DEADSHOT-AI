package com.deadshot.ai.core.workflow

data class CreatorCommandIntent(
    val format: String,
    val topic: String
)

/**
 * Converts explicit natural-language creation commands into Creator Studio jobs.
 * It deliberately requires both a creation verb and an explicit topic marker;
 * ordinary questions about videos/documentaries are not background jobs.
 */
object CreatorCommandIntentParser {
    private val creationVerb = Regex(
        """(?i)(?:\b(?:create|make|produce|generate|start|prepare)\b|তৈরি\s*করো|বানাও|তৈরি\s*করুন)"""
    )
    private val englishTopicMarker = Regex(
        """(?i)\b(?:about|on|regarding)\b\s+(.+)$"""
    )
    private val bengaliTopicMarker = Regex("""(?i)(.+?)(?:নিয়ে|সম্পর্কে)""")
    private val batchShorts = Regex(
        """(?i)(?:\b3\b|\bthree\b|৩)\s*(?:youtube\s*)?shorts?\b|(?:তিনটি|৩টি|৩টা|তিনটা)\s*(?:ইউটিউব\s*)?শর্টস"""
    )
    private val anyShorts = Regex("""(?i)\bshorts?\b|শর্টস""")
    private val documentary = Regex("""(?i)\bdocumentar(?:y|ies)\b|ডকুমেন্টারি""")

    fun parse(command: String): CreatorCommandIntent? {
        val normalized = command.replace(Regex("\\s+"), " ").trim()
        if (normalized.isBlank() || normalized.length > 4_000) return null
        // Questions and how-to requests must never enqueue autonomous production.
        if (Regex("""(?i)^(?:how\s+(?:do|can|could|would|should)\s+i|what|why|when|where|which|who|কীভাবে|কেন|কখন)\b""").containsMatchIn(normalized)) return null
        if (!creationVerb.containsMatchIn(normalized)) return null
        val cleanedBengaliCommand = normalized
            .replace(creationVerb, " ")
            .replace(batchShorts, " ")
            .replace(anyShorts, " ")
            .replace(documentary, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val topic = englishTopicMarker.find(normalized)?.groupValues?.getOrNull(1)
            ?.trim()?.trimEnd('.', '!', '?', '।')
            ?: bengaliTopicMarker.find(cleanedBengaliCommand)?.groupValues?.getOrNull(1)?.trim()
            ?.trimEnd('.', '!', '?', '।')
            ?.take(300)
            .orEmpty()
        if (topic.isBlank()) return null

        val format = when {
            batchShorts.containsMatchIn(normalized) -> "Three YouTube Shorts"
            anyShorts.containsMatchIn(normalized) -> "YouTube Shorts"
            documentary.containsMatchIn(normalized) -> "YouTube Documentary"
            else -> return null
        }
        return CreatorCommandIntent(format = format, topic = topic)
    }
}
