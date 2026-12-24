package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.skills.IntelligentDataAnalystSkill
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligentDataAnalystSkillTest {
    private val skill = IntelligentDataAnalystSkill()

    private fun task(data: String) = BrainTask(
        id = "data-analysis-test",
        instruction = "ACTION: ANALYZE_CSV\nDATA_BEGIN\n" + data + "\nDATA_END",
        skillId = skill.id
    )

    @Test
    fun computesNumericAndCategoricalStatisticsLocally() = runBlocking {
        val result = skill.execute(task(
            "region,visitors,revenue\nNorth,10,100\nSouth,20,200\nNorth,30,300\nSouth,,400"
        )).getOrThrow()
        assertTrue(result.contains("Rows: 4"))
        assertTrue(result.contains("Columns: 3"))
        assertTrue(result.contains("COLUMN: visitors"))
        assertTrue(result.contains("Mean: 20"))
        assertTrue(result.contains("Median: 20"))
        assertTrue(result.contains("Missing: 1"))
        assertTrue(result.contains("North (2)"))
        assertTrue(result.contains("No network request"))
    }

    @Test
    fun supportsQuotedCommasAndEscapedQuotes() = runBlocking {
        val result = skill.execute(task(
            "place,score\n\"North, district\",4\n\"The \"\"best\"\" area\",8"
        )).getOrThrow()
        assertTrue(result.contains("North, district (1)"))
        assertTrue(result.contains("The \"best\" area (1)"))
        assertTrue(result.contains("Mean: 6"))
    }

    @Test
    fun rejectsMissingMarkersAndMalformedQuotedFields() = runBlocking {
        val noMarkers = skill.execute(
            BrainTask("missing", "Analyze this CSV: a,b\n1,2", skill.id)
        )
        val malformed = skill.execute(task("name,value\n\"unfinished,2"))
        assertTrue(noMarkers.isFailure)
        assertTrue(malformed.isFailure)
    }

    @Test
    fun rejectsDuplicateHeadersAndRowsBeyondTheBound() = runBlocking {
        val duplicateHeaders = skill.execute(task("value,VALUE\n1,2"))
        val tooManyRows = buildString {
            appendLine("value")
            repeat(1_501) { appendLine(it.toString()) }
        }.let { skill.execute(task(it)) }
        assertTrue(duplicateHeaders.isFailure)
        assertTrue(tooManyRows.isFailure)
    }

    @Test
    fun explainsThatTheReportIsDescriptiveNotCausal() = runBlocking {
        val report = skill.execute(task("a,b\n1,\n2,5")).getOrThrow()
        assertTrue(report.contains("causation"))
        assertTrue(report.contains("not silently imputed"))
        assertFalse(report.contains("caused"))
    }
}
