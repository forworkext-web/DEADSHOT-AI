package com.deadshot.ai

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRisk
import com.deadshot.ai.core.domain.ActionRiskPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerApprovedUiInteractionRiskTest {
    @Test
    fun uiInteractionRequiresApprovalByDefault() {
        val decision = ActionRiskPolicy.decision(ActionKind.INTERACT_WITH_UI)
        assertTrue(decision.required)
        assertEquals(ActionRisk.SENSITIVE_EXTERNAL, decision.risk)
    }

    @Test
    fun routineNavigationRemainsLowPrompt() {
        val decision = ActionRiskPolicy.decision(ActionKind.NAVIGATE_UI)
        assertEquals(false, decision.required)
        assertEquals(ActionRisk.ROUTINE_REVERSIBLE, decision.risk)
    }
}
