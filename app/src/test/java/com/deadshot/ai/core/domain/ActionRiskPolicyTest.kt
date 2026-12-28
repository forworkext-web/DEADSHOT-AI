package com.deadshot.ai.core.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionRiskPolicyTest {
    @Test fun hostClassificationCanPromoteButNeverDowngradeModelRisk() {
        assertEquals(
            ActionKind.UNKNOWN,
            ActionRiskPolicy.stricter(ActionKind.PUBLISH_CONTENT, ActionKind.UNKNOWN)
        )
        assertEquals(
            ActionKind.DELETE_OR_OVERWRITE_DATA,
            ActionRiskPolicy.stricter(ActionKind.DELETE_OR_OVERWRITE_DATA, ActionKind.PUBLISH_CONTENT)
        )
        assertEquals(
            ActionKind.PUBLISH_CONTENT,
            ActionRiskPolicy.stricter(ActionKind.CREATE_LOCAL_DRAFT, ActionKind.PUBLISH_CONTENT)
        )
    }

    @Test fun equalRiskUsesHostResolvedActionKind() {
        assertEquals(
            ActionKind.SEND_MESSAGE,
            ActionRiskPolicy.stricter(ActionKind.INTERACT_WITH_UI, ActionKind.SEND_MESSAGE)
        )
    }
}
