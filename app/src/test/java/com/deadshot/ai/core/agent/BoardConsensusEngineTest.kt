package com.deadshot.ai.core.agent

import org.junit.Assert.assertTrue
import org.junit.Test

class BoardConsensusEngineTest {
    @Test fun promptIncludesDecisionEvidenceAndConfidenceSections() {
        val prompt = BoardConsensusEngine.prompt(
            BoardMode.NORMAL,
            "Choose a safe production workflow",
            listOf("N1" to "Research report", "N2" to "Engineering report", "N3" to "Publishing risk")
        )
        assertTrue(prompt.contains("AGREEMENTS"))
        assertTrue(prompt.contains("DISAGREEMENTS"))
        assertTrue(prompt.contains("EVIDENCE QUALITY"))
        assertTrue(prompt.contains("CONFIDENCE"))
        assertTrue(prompt.contains("N1"))
        assertTrue(prompt.contains("N2"))
        assertTrue(prompt.contains("N3"))
    }

    @Test fun fallbackNeverPretendsConsensusWasReached() {
        val fallback = BoardConsensusEngine.fallback(
            BoardMode.DARK,
            "Review supplied incident evidence",
            listOf("D1" to "Indicator report")
        )
        assertTrue(fallback.contains("SYNTHESIS_UNAVAILABLE"))
        assertTrue(fallback.contains("This is not an agreed decision."))
        assertTrue(fallback.contains("D1"))
    }

    @Test fun promptRejectsEmptyContributions() {
        assertTrue(runCatching {
            BoardConsensusEngine.prompt(BoardMode.NORMAL, "objective", emptyList())
        }.isFailure)
    }
}
