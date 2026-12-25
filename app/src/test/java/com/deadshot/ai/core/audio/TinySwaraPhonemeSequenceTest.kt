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
