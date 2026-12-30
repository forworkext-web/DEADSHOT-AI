package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.CancellationException
import kotlin.math.ceil
import kotlin.math.sqrt

/** Deterministic, on-device descriptive analytics for an explicitly supplied CSV table. */
class IntelligentDataAnalystSkill : DeadshotSkill {
    override val id: String = "intelligent_data_analyst"
    override val displayName: String = "Intelligent Data Analyst"
    override val actionKind: ActionKind = ActionKind.CREATE_LOCAL_DRAFT

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Intelligent Data Analyst." }
        require(task.instruction.length <= MAX_INSTRUCTION_CHARS) { "Analysis request exceeds the safe input limit." }
        val csv = extractCsv(task.instruction)
        require(csv.length <= MAX_DATA_CHARS) { "CSV dataset exceeds the 12 KB analysis limit." }
        val table = parseCsv(csv)
        require(table.size >= 2) { "CSV must contain a header and at least one data row." }

        val headers = table.first().map { it.trim() }
        require(headers.isNotEmpty() && headers.size <= MAX_COLUMNS) { "CSV must contain between 1 and " + MAX_COLUMNS + " columns." }
        require(headers.all { it.isNotBlank() }) { "Every CSV column must have a non-empty header." }
        require(headers.map { it.lowercase() }.distinct().size == headers.size) { "CSV contains duplicate column headers." }

        val rows = table.drop(1).filter { row -> row.any { it.isNotBlank() } }
        require(rows.isNotEmpty()) { "CSV contains no non-empty data rows." }
        require(rows.size <= MAX_ROWS) { "CSV exceeds the " + MAX_ROWS + " data-row limit." }
        require(rows.all { it.size <= headers.size }) { "At least one CSV row has more values than the header." }

        val normalizedRows = rows.map { row -> List(headers.size) { index -> row.getOrNull(index)?.trim().orEmpty() } }
        val duplicateRows = normalizedRows.size - normalizedRows.map { it.joinToString("\u001f") }.distinct().size

        val report = buildString {
            appendLine("DEADSHOT LOCAL DATA ANALYSIS")
            appendLine("Rows: " + normalizedRows.size)
            appendLine("Columns: " + headers.size)
            appendLine("Duplicate data rows: " + duplicateRows)
            appendLine()

            headers.forEachIndexed { columnIndex, header ->
                val values = normalizedRows.map { it[columnIndex] }
                val present = values.filterNot(::isMissing)
                val numbers = present.mapNotNull(::parseFiniteNumber)
                val numericThreshold = ceil(present.size * NUMERIC_COLUMN_RATIO).toInt()
                appendLine("COLUMN: " + header)
                appendLine("  Non-empty: " + present.size + "/" + values.size)
                appendLine("  Missing: " + (values.size - present.size))

                if (present.isNotEmpty() && numbers.size >= numericThreshold && numbers.isNotEmpty()) {
                    val sorted = numbers.sorted()
                    val mean = numbers.average()
                    val variance = numbers.sumOf { (it - mean) * (it - mean) } / numbers.size
                    val median = if (sorted.size % 2 == 0) {
                        (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
                    } else sorted[sorted.size / 2]
                    val q1 = percentile(sorted, 0.25)
                    val q3 = percentile(sorted, 0.75)
                    val lowerFence = q1 - 1.5 * (q3 - q1)
                    val upperFence = q3 + 1.5 * (q3 - q1)
                    val outliers = sorted.count { it < lowerFence || it > upperFence }
                    appendLine("  Type: numeric")
                    appendLine("  Numeric values: " + numbers.size)
                    appendLine("  Min: " + format(sorted.first()))
                    appendLine("  Max: " + format(sorted.last()))
                    appendLine("  Mean: " + format(mean))
                    appendLine("  Median: " + format(median))
                    appendLine("  Population SD: " + format(sqrt(variance)))
                    appendLine("  IQR outlier candidates: " + outliers)
                } else {
                    val frequencies = present.groupingBy { it }.eachCount()
                        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    appendLine("  Type: categorical/text")
                    appendLine("  Distinct values: " + frequencies.size)
                    if (frequencies.isNotEmpty()) {
                        appendLine("  Most frequent: " + frequencies.take(MAX_CATEGORY_VALUES)
                            .joinToString("; ") { it.key.take(80) + " (" + it.value + ")" })
                    }
                }
                appendLine()
            }
            appendLine("INTERPRETATION LIMITS")
            appendLine("- This is deterministic descriptive analysis of the supplied rows only.")
            appendLine("- Correlation, causation, representativeness and data accuracy are not established.")
            appendLine("- Missing cells are counted; values are not silently imputed.")
            append("Processed on-device by DEADSHOT. No network request or arbitrary file access was performed.")
        }
        Result.success(report)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun extractCsv(instruction: String): String {
        val startMarker = "DATA_BEGIN"
        val endMarker = "DATA_END"
        val start = instruction.indexOf(startMarker)
        val end = instruction.indexOf(endMarker)
        require(start >= 0 && end > start) {
            "Supply CSV between DATA_BEGIN and DATA_END markers."
        }
        require(instruction.indexOf(startMarker, start + startMarker.length) < 0 &&
            instruction.indexOf(endMarker, end + endMarker.length) < 0) {
            "CSV data markers must appear exactly once."
        }
        return instruction.substring(start + startMarker.length, end)
            .trim()
            .removeSurrounding("```csv", "```")
            .trim()
    }

    /** Bounded RFC-4180-style parser supporting quoted commas, newlines and escaped quotes. */
    private fun parseCsv(csv: String): List<List<String>> {
        require(csv.isNotBlank()) { "CSV data is empty." }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < csv.length) {
            val char = csv[index]
            when (char) {
                '"' -> {
                    if (quoted && index + 1 < csv.length && csv[index + 1] == '"') {
                        field.append('"')
                        index++
                    } else if (!quoted && field.isNotEmpty()) {
                        throw IllegalArgumentException("Unexpected quote in an unquoted CSV field.")
                    } else quoted = !quoted
                }
                ',' -> if (quoted) field.append(char) else {
                    row += field.toString()
                    field.setLength(0)
                }
                '\n' -> if (quoted) field.append(char) else {
                    row += field.toString()
                    field.setLength(0)
                    rows += row
                    row = mutableListOf()
                }
                '\r' -> if (quoted) field.append(char) else {
                    row += field.toString()
                    field.setLength(0)
                    rows += row
                    row = mutableListOf()
                    if (index + 1 < csv.length && csv[index + 1] == '\n') index++
                }
                else -> field.append(char)
            }
            index++
        }
        require(!quoted) { "CSV contains an unterminated quoted field." }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows
    }

    private fun isMissing(value: String): Boolean =
        value.isBlank() || value.trim().lowercase() in MISSING_VALUES

    private fun parseFiniteNumber(value: String): Double? =
        value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun percentile(sorted: List<Double>, fraction: Double): Double {
        if (sorted.size == 1) return sorted.first()
        val position = (sorted.size - 1) * fraction
        val lower = position.toInt()
        val upper = ceil(position).toInt()
        if (lower == upper) return sorted[lower]
        val weight = position - lower
        return sorted[lower] * (1.0 - weight) + sorted[upper] * weight
    }

    private fun format(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else "%.3f".format(java.util.Locale.US, value)

    private companion object {
        const val MAX_INSTRUCTION_CHARS = 16_000
        const val MAX_DATA_CHARS = 12_000
        const val MAX_ROWS = 1_500
        const val MAX_COLUMNS = 64
        const val MAX_CATEGORY_VALUES = 5
        const val NUMERIC_COLUMN_RATIO = 0.8
        val MISSING_VALUES = setOf("", "na", "n/a", "null", "none", "—")
    }
}
