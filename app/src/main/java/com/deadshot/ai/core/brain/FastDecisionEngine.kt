package com.deadshot.ai.core.brain

import java.util.Locale

enum class FastDecisionAction { STOP, PAUSE, RESUME, DIRECT_SKILL, NEEDS_PLANNER }

data class FastDecision(
    val action: FastDecisionAction,
    val normalizedCommand: String,
    val reason: String
)

/**
 * Constant-time, on-device intent shortcuts for commands that should not wait
 * for an LLM. It never authorizes a device side effect; the host controllers
 * still enforce approval and action-risk policy.
 */
object FastDecisionEngine {
    fun classify(transcript: String): FastDecision {
        val normalized = transcript.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) {
            return FastDecision(FastDecisionAction.NEEDS_PLANNER, "", "Empty input.")
        }
        if (matches(normalized, "stop", "stop deadshot", "cancel task", "cancel current task", "থামো", "বন্ধ করো", "কাজ বন্ধ করো", "ক্যানসেল করো")) {
            return FastDecision(FastDecisionAction.STOP, normalized, "Explicit stop/cancel phrase.")
        }
        if (matches(normalized, "pause meeting", "pause board", "মিটিং থামাও", "বোর্ড থামাও", "পজ করো")) {
            return FastDecision(FastDecisionAction.PAUSE, normalized, "Explicit pause phrase.")
        }
        if (matches(normalized, "resume meeting", "resume board", "মিটিং চালু করো", "আবার শুরু করো", "রিজিউম করো")) {
            return FastDecision(FastDecisionAction.RESUME, normalized, "Explicit resume phrase.")
        }
        if (listOf(
                "run skill ", "execute skill ", "start skill ", "use skill ",
                "স্কিল চালাও ", "স্কিল চালু করো ", "স্কিল চালু কর ",
                "স্কিল ব্যবহার করো ", "চালাও স্কিল "
            ).any { normalized.startsWith(it) }
        ) {
            return FastDecision(FastDecisionAction.DIRECT_SKILL, normalized, "Explicit registered-skill prefix.")
        }
        return FastDecision(FastDecisionAction.NEEDS_PLANNER, normalized, "Requires the Master Brain or a registered command parser.")
    }

    private fun matches(value: String, vararg phrases: String): Boolean =
        phrases.any { value == it || value.startsWith("$it ") }
}
