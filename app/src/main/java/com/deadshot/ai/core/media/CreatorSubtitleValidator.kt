package com.deadshot.ai.core.media

enum class CreatorSubtitleFormat { SRT, WEBVTT }
data class CreatorSubtitleIssue(val code: String, val cueIndex: Int, val message: String)
data class CreatorSubtitleCue(val index: Int, val startMillis: Long, val endMillis: Long, val text: String)
data class CreatorSubtitleValidationReport(val cues: List<CreatorSubtitleCue>, val issues: List<CreatorSubtitleIssue>) {
    val errors get() = issues.filter { it.code !in WARNING_CODES }
    val warnings get() = issues.filter { it.code in WARNING_CODES }
    val passed get() = errors.isEmpty() && cues.isNotEmpty()
    companion object { private val WARNING_CODES = setOf("CUE_GAP_LONG", "CUE_TEXT_LONG") }
}

/** Deterministic SRT/WebVTT syntax and timing QC; does not assess translation quality. */
object CreatorSubtitleValidator {
    private val full = Regex("""^\s*(\d{2,}):(\d{2}):(\d{2})[,.](\d{3})\s+-->\s+(\d{2,}):(\d{2}):(\d{2})[,.](\d{3})(?:\s+.*)?$""")
    private val short = Regex("""^\s*(\d{2}):(\d{2})[.](\d{3})\s+-->\s+(\d{2}):(\d{2})[.](\d{3})(?:\s+.*)?$""")

    fun validate(content: String, format: CreatorSubtitleFormat, expectedDurationMillis: Long? = null): CreatorSubtitleValidationReport {
        val issues = mutableListOf<CreatorSubtitleIssue>()
        val cues = mutableListOf<CreatorSubtitleCue>()
        fun issue(code: String, index: Int, message: String) { issues += CreatorSubtitleIssue(code, index, message) }
        if (content.isBlank()) {
            issue("SUBTITLE_EMPTY", 0, "Subtitle file is empty.")
            return CreatorSubtitleValidationReport(emptyList(), issues)
        }
        if (expectedDurationMillis != null && expectedDurationMillis <= 0L) {
            issue("EXPECTED_DURATION_INVALID", 0, "Expected media duration must be positive.")
            return CreatorSubtitleValidationReport(emptyList(), issues)
        }
        val lines = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').lines()
        var cursor = 0
        if (format == CreatorSubtitleFormat.WEBVTT) {
            if (lines.firstOrNull()?.trim()?.startsWith("WEBVTT") != true) issue("WEBVTT_HEADER_MISSING", 0, "WebVTT must begin with WEBVTT.")
            else cursor = 1
        }
        var index = 0
        while (cursor < lines.size) {
            while (cursor < lines.size && lines[cursor].isBlank()) cursor++
            if (cursor >= lines.size) break
            if (format == CreatorSubtitleFormat.WEBVTT && (lines[cursor].startsWith("NOTE") || lines[cursor] == "STYLE" || lines[cursor] == "REGION")) {
                while (cursor < lines.size && lines[cursor].isNotBlank()) cursor++
                continue
            }
            val currentLine = lines[cursor].trim()
            val currentIsTiming = full.matches(currentLine) ||
                (format == CreatorSubtitleFormat.WEBVTT && short.matches(currentLine))
            val nextLine = lines.getOrNull(cursor + 1)?.trim().orEmpty()
            val nextIsTiming = full.matches(nextLine) ||
                (format == CreatorSubtitleFormat.WEBVTT && short.matches(nextLine))
            // SRT commonly uses numeric cue indexes; WebVTT permits any cue identifier.
            // Skip an identifier only when the following line is a valid timestamp.
            if (currentLine.matches(Regex("\\d+")) ||
                (format == CreatorSubtitleFormat.WEBVTT && !currentIsTiming && nextIsTiming)
            ) cursor++
            if (cursor >= lines.size) { issue("CUE_TIMING_MISSING", index + 1, "Cue has no timing line."); break }
            val line = lines[cursor].trim()
            val m = full.matchEntire(line)
            val sm = if (format == CreatorSubtitleFormat.WEBVTT) short.matchEntire(line) else null
            if (m == null && sm == null) {
                issue("CUE_TIMING_INVALID", index + 1, "Invalid ${format.name} timestamp line.")
                while (cursor < lines.size && lines[cursor].isNotBlank()) cursor++
                continue
            }
            cursor++; index++
            val start: Long
            val end: Long
            try {
                if (m != null) {
                    start = toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                    end = toMillis(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
                } else {
                    val x = requireNotNull(sm)
                    start = toMillis("0", x.groupValues[1], x.groupValues[2], x.groupValues[3])
                    end = toMillis("0", x.groupValues[4], x.groupValues[5], x.groupValues[6])
                }
            } catch (_: ArithmeticException) {
                issue("TIMESTAMP_OVERFLOW", index, "Timestamp exceeds supported range.")
                while (cursor < lines.size && lines[cursor].isNotBlank()) cursor++
                continue
            } catch (_: IllegalArgumentException) {
                issue("TIMESTAMP_INVALID", index, "Minutes and seconds must be between 00 and 59.")
                while (cursor < lines.size && lines[cursor].isNotBlank()) cursor++
                continue
            }
            val textLines = mutableListOf<String>()
            while (cursor < lines.size && lines[cursor].isNotBlank()) textLines += lines[cursor++]
            val cueText = textLines.joinToString("\n").trim()
            if (end <= start) issue("CUE_DURATION_INVALID", index, "Cue end must be after cue start.")
            if (cueText.isBlank()) issue("CUE_TEXT_EMPTY", index, "Cue text is empty.")
            if (cueText.length > 500) issue("CUE_TEXT_LONG", index, "Cue exceeds 500 characters; review readability.")
            if (expectedDurationMillis != null && end > expectedDurationMillis) issue("CUE_OUTSIDE_MEDIA", index, "Cue ends after media duration.")
            cues += CreatorSubtitleCue(index, start, end, cueText)
        }
        if (cues.isEmpty()) issue("NO_VALID_CUES", 0, "No valid subtitle cues found.")
        cues.zipWithNext().forEach { (a, b) ->
            if (b.startMillis < a.startMillis) issue("CUE_ORDER_INVALID", b.index, "Cue starts are not chronological.")
            if (b.startMillis < a.endMillis) issue("CUE_OVERLAP", b.index, "Cue overlaps the previous cue.")
            if (b.startMillis - a.endMillis > 10_000L) issue("CUE_GAP_LONG", b.index, "Subtitle gap exceeds 10 seconds.")
        }
        return CreatorSubtitleValidationReport(cues, issues)
    }

    private fun toMillis(h: String, m: String, s: String, ms: String): Long {
        val hours = h.toLong(); val minutes = m.toLong(); val seconds = s.toLong()
        require(minutes in 0..59 && seconds in 0..59)
        val totalSeconds = Math.addExact(Math.addExact(Math.multiplyExact(hours, 60L), minutes), seconds)
        return Math.addExact(Math.multiplyExact(totalSeconds, 1_000L), ms.toLong())
    }
}
