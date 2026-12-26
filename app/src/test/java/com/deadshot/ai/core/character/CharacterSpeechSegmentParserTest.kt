package com.deadshot.ai.core.character

import org.junit.Assert.assertEquals
import org.junit.Test

class CharacterSpeechSegmentParserTest {
    @Test
    fun assignsNormalAndDarkRoundsTheirOwnVoiceProfiles() {
        val transcript = """
            # Debate
            **Topic:** test
            ## NORMAL — INDEPENDENT PROPOSAL
            Normal proposal.
            ## DARK — CRITICAL COUNTER-ANALYSIS
            Dark critique.
            ## NORMAL — RESPONSE AND REFINEMENT
            Normal refinement.
            ## JOINT COUNCIL — FINAL SYNTHESIS
            Shared synthesis.
            ## Verification note
            Verification remains pending.
        """.trimIndent()

        val segments = CharacterSpeechSegmentParser.parse(transcript, CharacterMode.NORMAL)

        assertEquals(
            listOf(
                CharacterMode.NORMAL,
                CharacterMode.NORMAL,
                CharacterMode.DARK,
                CharacterMode.NORMAL,
                CharacterMode.NORMAL,
                CharacterMode.NORMAL
            ),
            segments.map { it.mode }
        )
        assertEquals("Dark critique.", segments[2].text)
    }

    @Test
    fun unheadedTextUsesCurrentCharacter() {
        val segments = CharacterSpeechSegmentParser.parse("A plain response.", CharacterMode.DARK)
        assertEquals(1, segments.size)
        assertEquals(CharacterMode.DARK, segments.single().mode)
    }

    @Test
    fun emptyInputHasNoSegments() {
        assertEquals(emptyList<CharacterSpeechSegment>(), CharacterSpeechSegmentParser.parse("  ", CharacterMode.NORMAL))
    }
}
