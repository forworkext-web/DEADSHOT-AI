package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Test

class FastDecisionEngineTest {
    @Test fun exactStopCommandsAreClassifiedWithoutModelInference() {
        assertEquals(FastDecisionKind.INTERRUPT, FastDecisionEngine.decide("stop").kind)
        assertEquals(FastDecisionKind.INTERRUPT, FastDecisionEngine.decide("কাজ বন্ধ করো").kind)
    }

    @Test fun explicitSkillPrefixesUseTheDeterministicFastPath() {
        assertEquals(FastDecisionKind.DIRECT_SKILL, FastDecisionEngine.decide("run skill creator_video_editor").kind)
        assertEquals(FastDecisionKind.DIRECT_SKILL, FastDecisionEngine.decide("স্কিল চালাও research_verification").kind)
    }

    @Test fun ordinarySpeechIsNotMisclassifiedAsAControlCommand() {
        assertEquals(FastDecisionKind.MODEL_REASONING, FastDecisionEngine.decide("Please stop the video and explain it").kind)
        assertEquals(FastDecisionKind.MODEL_REASONING, FastDecisionEngine.decide("Explain quantum field theory").kind)
    }

    @Test fun emptySpeechIsIgnored() {
        assertEquals(FastDecisionKind.IGNORE, FastDecisionEngine.decide("   ").kind)
    }
}
