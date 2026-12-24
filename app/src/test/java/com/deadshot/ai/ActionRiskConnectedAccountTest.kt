package com.deadshot.ai

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRisk
import com.deadshot.ai.core.domain.ActionRiskPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionRiskConnectedAccountTest {
    @Test
    fun readOnlyConnectedAccountAccessIsRoutineButPublishingStillNeedsApproval() {
        val read = ActionRiskPolicy.decision(ActionKind.READ_CONNECTED_ACCOUNT)
        val publish = ActionRiskPolicy.decision(ActionKind.PUBLISH_CONTENT)
        assertFalse(read.required)
        assertEquals(ActionRisk.ROUTINE_REVERSIBLE, read.risk)
        assertEquals(ActionRisk.SENSITIVE_EXTERNAL, publish.risk)
        assertTrue(publish.required)
    }
}
