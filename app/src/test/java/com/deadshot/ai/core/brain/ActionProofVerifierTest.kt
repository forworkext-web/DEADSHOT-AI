package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProofAwareDeadshotSkill
import com.deadshot.ai.core.skills.ConditionalActionProofSkill
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionProofVerifierTest {
    private class ProofSkill(
        private val reference: String?
    ) : DeadshotSkill, ProofAwareDeadshotSkill {
        override val id = "proof_skill"
        override val displayName = "Proof Skill"
        override suspend fun execute(task: BrainTask) = Result.success("Verified: completed.")
        override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? =
            reference?.let { SkillExecutionProof(task.id, it, javaClass.name) }
    }

    @Test fun sideEffectRequiresAValidTaskBoundHostProof() {
        val task = BrainTask(
            id = "proof-task-01",
            instruction = "tap",
            skillId = "proof_skill",
            actionKind = ActionKind.INTERACT_WITH_UI
        )
        assertEquals(
            ActionVerification.VERIFIED,
            ActionProofVerifier.verify(task, ProofSkill("android-accessibility:0123456789abcdef"), "Verified: completed.")
        )
        assertEquals(
            ActionVerification.UNVERIFIED,
            ActionProofVerifier.verify(task, ProofSkill("source:external-reference"), "Verified: completed.")
        )
        assertEquals(
            ActionVerification.UNVERIFIED,
            ActionProofVerifier.verify(task, ProofSkill(null), "Verified: completed.")
        )
    }

    private class ReadOnlyBrowserCommandSkill : DeadshotSkill, ProofAwareDeadshotSkill, ConditionalActionProofSkill {
        override val id = "browser_skill"
        override val displayName = "Browser Skill"
        override suspend fun execute(task: BrainTask) = Result.success("Page snapshot.")
        override fun requiresExecutionProof(task: BrainTask) = false
        override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? = null
    }

    @Test fun mixedSkillCanMarkItsReadOnlyCommandAsNotRequiringProof() {
        val task = BrainTask(
            id = "browser-snapshot-01",
            instruction = "snapshot current page",
            skillId = "browser_skill",
            actionKind = ActionKind.NAVIGATE_UI
        )
        assertEquals(
            ActionVerification.NOT_REQUIRED,
            ActionProofVerifier.verify(task, ReadOnlyBrowserCommandSkill(), "Page snapshot.")
        )
    }

    @Test fun skillCannotWaiveCentralProofForUnknownAction() {
        val task = BrainTask(
            id = "unknown-action-01",
            instruction = "perform unknown action",
            skillId = "browser_skill",
            actionKind = ActionKind.UNKNOWN
        )
        assertEquals(
            ActionVerification.UNVERIFIED,
            ActionProofVerifier.verify(task, ReadOnlyBrowserCommandSkill(), "Page snapshot.")
        )
    }

    @Test fun nonSideEffectReadDoesNotRequireAnActionReceipt() {
        val task = BrainTask(
            id = "proof-task-02",
            instruction = "read",
            skillId = "proof_skill",
            actionKind = ActionKind.READ_LOCAL_FILE
        )
        assertEquals(
            ActionVerification.NOT_REQUIRED,
            ActionProofVerifier.verify(task, ProofSkill(null), "Read complete.")
        )
    }
}
