package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProofProvidingDeadshotSkill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionProofCheckerTest {
    private class ReceiptSkill : DeadshotSkill {
        override val id = "receipt_skill"
        override val displayName = "Receipt skill"
        override suspend fun execute(task: BrainTask): Result<String> = Result.success("done")
    }

    private class VerifiedSkill : ProofProvidingDeadshotSkill {
        override val id = "verified_skill"
        override val displayName = "Verified skill"
        override suspend fun execute(task: BrainTask): Result<String> = Result.success("Verified: state changed")
        override fun verifyExecutionEvidence(task: BrainTask, output: String) =
            TaskExecutionProof(
                ExecutionProofLevel.ACTION_STATE_VERIFIED,
                "test-state:" + task.id,
                "Independent state verified"
            )
    }

    @Test fun genericReceiptIsNotReportedAsExternalStateVerification() {
        val skill = ReceiptSkill()
        val task = BrainTask("one", "read", skill.id, ActionKind.READ_LOCAL_FILE)
        val proof = ActionProofChecker.verify(task, skill, "read complete")!!
        assertEquals(ExecutionProofLevel.HOST_RECEIPT_VALIDATED, proof.level)
    }

    @Test fun trustedSkillMayProvideStateVerification() {
        val skill = VerifiedSkill()
        val task = BrainTask("two", "tap", skill.id, ActionKind.INTERACT_WITH_UI)
        val proof = ActionProofChecker.verify(task, skill, "Verified: state changed")!!
        assertEquals(ExecutionProofLevel.ACTION_STATE_VERIFIED, proof.level)
    }

    @Test fun rejectsBlankOrMismatchedReceipts() {
        val skill = ReceiptSkill()
        val task = BrainTask("three", "read", skill.id, ActionKind.READ_LOCAL_FILE)
        assertNull(ActionProofChecker.verify(task, skill, ""))
        assertNull(ActionProofChecker.verify(task.copy(skillId = "other"), skill, "done"))
    }
}
