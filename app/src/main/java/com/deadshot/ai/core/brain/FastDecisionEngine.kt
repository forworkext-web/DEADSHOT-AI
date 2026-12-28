package com.deadshot.ai.core.brain

/** Deterministic, zero-inference routing for high-confidence voice controls. */
enum class FastDecisionKind { INTERRUPT, DIRECT_SKILL, MODEL_REASONING, IGNORE }

data class FastDecision(
    val kind: FastDecisionKind,
    val normalizedTranscript: String,
    val reason: String
)

object FastDecisionEngine {
    private val interrupt = Regex(
        """^(?:stop|cancel|pause|abort|stop deadshot|cancel task|থামাও|থামো|বন্ধ করো|কাজ বন্ধ করো|বাতিল করো|ক্যানসেল করো)[.!\s]*$""",
        RegexOption.IGNORE_CASE
    )
    private val directSkillPrefixes = listOf(
        "run skill ", "execute skill ", "start skill ", "use skill ", "call skill ", "invoke skill ",
        "স্কিল চালাও ", "স্কিল চালু করো ", "স্কিল চালু কর ", "স্কিল কল করো ",
        "স্কিল ব্যবহার করো ", "চালাও স্কিল "
    )

    fun decide(transcript: String): FastDecision {
        val normalized = transcript.trim().replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) {
            return FastDecision(FastDecisionKind.IGNORE, "", "Empty speech transcript.")
        }
        if (interrupt.matches(normalized)) {
            return FastDecision(FastDecisionKind.INTERRUPT, normalized, "Exact stop or cancel command.")
        }
        if (directSkillPrefixes.any { normalized.startsWith(it, ignoreCase = true) }) {
            return FastDecision(FastDecisionKind.DIRECT_SKILL, normalized, "Explicit skill invocation prefix.")
        }
        return FastDecision(FastDecisionKind.MODEL_REASONING, normalized, "No safe deterministic fast-path match.")
    }
}
