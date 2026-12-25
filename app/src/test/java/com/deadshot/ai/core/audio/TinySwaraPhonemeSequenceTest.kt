package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TinySwaraPhonemeSequenceTest {
    @Test fun acceptsAlignedTokensAndStress() {
        val sequence = TinySwaraPhonemeSequence(
            tokenIds = longArrayOf(1, 62, 23, 64, 6, 2),
            stress = longArrayOf(0, 1, 0, 0, 0, 0)
        )
        assertEquals(6, sequence.tokenIds.size)
        assertEquals(sequence.tokenIds.size, sequence.stress.size)
    }

    @Test fun snapshotsMutableInputArrays() {
        val tokens = longArrayOf(1, 62, 2)
        val stress = longArrayOf(0, 1, 0)
        val sequence = TinySwaraPhonemeSequence(tokens, stress)

        tokens[1] = 77
        stress[1] = 9

        assertEquals(listOf(1L, 62L, 2L), sequence.tokenIds.toList())
        assertEquals(listOf(0L, 1L, 0L), sequence.stress.toList())
    }

    @Test fun doesNotExposeMutableInternalArrays() {
        val sequence = TinySwaraPhonemeSequence(
            tokenIds = longArrayOf(1, 62, 2),
            stress = longArrayOf(0, 1, 0)
        )
        sequence.tokenIds[1] = 77
        sequence.stress[1] = 9

        assertEquals(listOf(1L, 62L, 2L), sequence.tokenIds.toList())
        assertEquals(listOf(0L, 1L, 0L), sequence.stress.toList())
    }

    @Test fun acceptsHighestVocabularyIdAndMaximumSequenceLength() {
        val size = TinySwaraPhonemeSequence.MAX_TOKENS
        val sequence = TinySwaraPhonemeSequence(
            tokenIds = LongArray(size) { if (it == size - 1) 76L else 0L },
            stress = LongArray(size)
        )
        assertEquals(size, sequence.tokenIds.size)
        assertEquals(76L, sequence.tokenIds.last())
    }

    @Test fun rejectsEmptySequence() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(longArrayOf(), longArrayOf())
        }
    }

    @Test fun rejectsNegativeStress() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(longArrayOf(1, 2), longArrayOf(0, -1))
        }
    }

    @Test fun rejectsMismatchedStressLength() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(longArrayOf(1, 2), longArrayOf(0))
        }
    }

    @Test fun rejectsTokenOutside77EntryVocabulary() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(longArrayOf(1, 77), longArrayOf(0, 0))
        }
    }

    @Test fun rejectsNegativeTokenId() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(longArrayOf(1, -1), longArrayOf(0, 0))
        }
    }

    @Test fun rejectsStressOutsideTrainingContract() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(longArrayOf(1, 2), longArrayOf(0, 3))
        }
    }

    @Test fun rejectsSequencesLongerThanGraphLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            TinySwaraPhonemeSequence(
                LongArray(TinySwaraPhonemeSequence.MAX_TOKENS + 1),
                LongArray(TinySwaraPhonemeSequence.MAX_TOKENS + 1)
            )
        }
    }
}
