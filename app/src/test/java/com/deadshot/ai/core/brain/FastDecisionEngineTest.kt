package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Test

class FastDecisionEngineTest {
    @Test fun explicitSkillPrefixTakesTheDeterministicFastPath() {
        assertEquals(FastDecisionAction.DIRECT_SKILL, FastDecisionEngine.classify("স্কিল চালাও research_verification").action)
    }
    @Test fun stopPauseAndResumeDoNotNeedThePlanner() {
        assertEquals(FastDecisionAction.STOP, FastDecisionEngine.classify("কাজ বন্ধ করো").action)
        assertEquals(FastDecisionAction.PAUSE, FastDecisionEngine.classify("pause meeting").action)
        assertEquals(FastDecisionAction.RESUME, FastDecisionEngine.classify("resume board").action)
    }
    @Test fun stopAndPauseCommandsIgnoreSpeechPunctuation() {
        assertEquals(FastDecisionAction.STOP, FastDecisionEngine.classify("STOP!").action)
        assertEquals(FastDecisionAction.STOP, FastDecisionEngine.classify("বন্ধ করো।").action)
        assertEquals(FastDecisionAction.PAUSE, FastDecisionEngine.classify("Pause meeting, please.").action)
    }
    @Test fun wordsThatOnlyBeginWithACommandAreNotMisclassified() {
        assertEquals(FastDecisionAction.NEEDS_PLANNER, FastDecisionEngine.classify("stopwatch comparison").action)
    }
    @Test fun ordinaryQuestionsAreDelegatedToTheMasterBrain() {
        assertEquals(FastDecisionAction.NEEDS_PLANNER, FastDecisionEngine.classify("বাংলাদেশের ইতিহাস ব্যাখ্যা করো").action)
    }
}
