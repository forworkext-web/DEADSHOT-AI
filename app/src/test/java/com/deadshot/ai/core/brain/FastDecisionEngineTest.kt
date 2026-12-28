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
    @Test fun stopCommandsNormalizeWhitespaceAndBengaliPunctuation() {
        assertEquals(FastDecisionAction.STOP, FastDecisionEngine.classify("  সব   কাজ বন্ধ করো। ").action)
        assertEquals(FastDecisionAction.STOP, FastDecisionEngine.classify("cancel all tasks!").action)
    }

    @Test fun directSkillPrefixIsNormalizedBeforeHostSkillMatching() {
        val decision = FastDecisionEngine.classify("  RUN   SKILL   browser automation. ")
        assertEquals(FastDecisionAction.DIRECT_SKILL, decision.action)
        assertEquals("run skill browser automation", decision.normalizedCommand)
    }

    @Test fun stopLikeProseDoesNotCancelActiveWork() {
        assertEquals(
            FastDecisionAction.NEEDS_PLANNER,
            FastDecisionEngine.classify("stop using the old screen analyzer").action
        )
        assertEquals(
            FastDecisionAction.NEEDS_PLANNER,
            FastDecisionEngine.classify("pause the meeting until tomorrow").action
        )
        assertEquals(
            FastDecisionAction.NEEDS_PLANNER,
            FastDecisionEngine.classify("resume work on the draft").action
        )
        assertEquals(
            FastDecisionAction.NEEDS_PLANNER,
            FastDecisionEngine.classify("cancel task").action
        )
        assertEquals(
            FastDecisionAction.NEEDS_PLANNER,
            FastDecisionEngine.classify("pause current task").action
        )
    }

    @Test fun ordinaryQuestionsAreDelegatedToTheMasterBrain() {
        assertEquals(FastDecisionAction.NEEDS_PLANNER, FastDecisionEngine.classify("বাংলাদেশের ইতিহাস ব্যাখ্যা করো").action)
    }
}
