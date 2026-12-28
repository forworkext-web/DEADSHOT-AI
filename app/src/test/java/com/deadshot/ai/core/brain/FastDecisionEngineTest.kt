package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import org.junit.Assert.assertEquals
import org.junit.Test

class FastDecisionEngineTest {
    @Test fun unknownActionsRequireApproval() {
        val task = BrainTask("t1", "do something", "skill", ActionKind.UNKNOWN)
        assertEquals(FastDecisionDisposition.NEEDS_APPROVAL, FastDecisionEngine.decide(FastDecisionInput(task, false)).disposition)
    }
    @Test fun ownerApprovalAllowsSensitiveAction() {
        val task = BrainTask("t2", "send message", "skill", ActionKind.SEND_MESSAGE)
        assertEquals(FastDecisionDisposition.EXECUTE, FastDecisionEngine.decide(FastDecisionInput(task, true)).disposition)
    }
    @Test fun staleOrAmbiguousTargetsAreBlocked() {
        val task = BrainTask("t3", "tap", "skill", ActionKind.INTERACT_WITH_UI)
        assertEquals(FastDecisionDisposition.BLOCKED, FastDecisionEngine.decide(FastDecisionInput(task, true, targetMatchCount = 2)).disposition)
        assertEquals(FastDecisionDisposition.BLOCKED, FastDecisionEngine.decide(FastDecisionInput(task, true, targetStable = false)).disposition)
    }
    @Test fun stopCommandsAreExactAndBilingual() {
        assertEquals(FastCommandIntent.STOP, FastDecisionEngine.classifyCommand("stop current task"))
        assertEquals(FastCommandIntent.STOP, FastDecisionEngine.classifyCommand("কাজ বন্ধ করো"))
        assertEquals(FastCommandIntent.NONE, FastDecisionEngine.classifyCommand("explain how to stop an app"))
    }
    @Test fun queueOverflowIsBlocked() {
        val task = BrainTask("t4", "read", "skill", ActionKind.READ_LOCAL_FILE)
        assertEquals(FastDecisionDisposition.BLOCKED, FastDecisionEngine.decide(FastDecisionInput(task, true, queueDepth = 9)).disposition)
    }
}
