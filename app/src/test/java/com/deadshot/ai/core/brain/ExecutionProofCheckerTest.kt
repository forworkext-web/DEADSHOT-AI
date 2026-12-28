package com.deadshot.ai.core.brain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionProofCheckerTest {
    @Test fun verifiesTheExactTaskSkillAndOutputDigest() {
        val proof = ExecutionProofChecker.issue("workflow.step-one", "research_verification", "verified output", 1234L)
        assertTrue(ExecutionProofChecker.verify("workflow.step-one", "research_verification", "verified output", proof))
    }

    @Test fun rejectsModifiedOutputAndMismatchedTaskIdentity() {
        val proof = ExecutionProofChecker.issue("workflow.step-one", "research_verification", "verified output", 1234L)
        assertFalse(ExecutionProofChecker.verify("workflow.step-one", "research_verification", "modified output", proof))
        assertFalse(ExecutionProofChecker.verify("workflow.other-step", "research_verification", "verified output", proof))
    }

    @Test fun rejectsMissingAndUntrustedProofs() {
        assertFalse(ExecutionProofChecker.verify("workflow.step-one", "research_verification", "verified output", null))
        val proof = ExecutionProof("workflow.step-one", "research_verification", "0".repeat(64), 1234L, issuer = "model")
        assertFalse(ExecutionProofChecker.verify("workflow.step-one", "research_verification", "verified output", proof))
    }
}
