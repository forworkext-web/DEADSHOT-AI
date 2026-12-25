package com.deadshot.ai.core.brain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodingEngineerDispatchApprovalPolicyTest {
    private val sha = "0123456789abcdef0123456789abcdef01234567"
    private val instruction = "ACTION: DISPATCH_FULL_VALIDATION\nSOURCE_SHA: $sha"

    @Test fun exactSourceShaAndExplicitWorkerApprovalAreRequired() {
        assertTrue(
            explicitlyApprovesCodingWorkerDispatch(
                "I approve the Coding Engineer full validation worker for commit $sha.",
                "coding_engineer_worker",
                instruction
            )
        )
        assertFalse(
            explicitlyApprovesCodingWorkerDispatch(
                "Run the Coding Engineer worker.",
                "coding_engineer_worker",
                instruction
            )
        )
        assertFalse(
            explicitlyApprovesCodingWorkerDispatch(
                "I approve the Coding Engineer worker for a different commit.",
                "coding_engineer_worker",
                instruction
            )
        )
        assertFalse(
            explicitlyApprovesCodingWorkerDispatch(
                "I do not approve the Coding Engineer worker for commit $sha.",
                "coding_engineer_worker",
                instruction
            )
        )
        assertFalse(
            explicitlyApprovesCodingWorkerDispatch(
                "I approve commit $sha.",
                "other_skill",
                instruction
            )
        )
    }
}
