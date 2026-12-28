package com.deadshot.ai.core.audio

enum class BoardMeetingCommand { START_NORMAL, START_DARK, PAUSE, RESUME, END }

object BoardMeetingCommandParser {
    private val aliases = mapOf(
        BoardMeetingCommand.START_NORMAL to setOf(
            "normal board meeting শুরু করো", "normal board meeting চালু করো",
            "start normal board meeting", "begin normal board meeting",
            "normal board meeting start", "নরমাল বোর্ড মিটিং শুরু করো", "নরমাল বোর্ড মিটিং চালু করো"
        ),
        BoardMeetingCommand.START_DARK to setOf(
            "dark board meeting শুরু করো", "dark board meeting চালু করো",
            "start dark board meeting", "begin dark board meeting",
            "dark board meeting start", "ডার্ক বোর্ড মিটিং শুরু করো", "ডার্ক বোর্ড মিটিং চালু করো"
        ),
        BoardMeetingCommand.PAUSE to setOf(\n            "pause meeting", "pause board meeting", "meeting pause করো", "মিটিং সাময়িক বন্ধ করো", "মিটিং থামাও"\n        ),\n        BoardMeetingCommand.RESUME to setOf(\n            "resume meeting", "resume board meeting", "meeting resume করো", "মিটিং আবার শুরু করো", "মিটিং চালু করো"\n        ),\n        BoardMeetingCommand.END to setOf(
            "meeting শেষ করো", "end meeting", "stop meeting", "close meeting",
            "বোর্ড মিটিং শেষ করো", "মিটিং শেষ করো", "মিটিং বন্ধ করো"
        )
    )

    fun parse(utterance: String): BoardMeetingCommand? {
        val normalized = utterance.lowercase()
            .replace(Regex("\\s+"), " ")
            .replace(Regex("^(deadshot|ডেডশট)[,،]?\\s*"), "")
            .trim()
            .trimEnd('.', '!', '?', '।')
        return aliases.entries.firstOrNull { normalized in it.value }?.key
    }
}
