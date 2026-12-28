package com.deadshot.ai

import com.deadshot.ai.core.skills.SkillBoardPermissionPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillBoardPermissionPolicyTest {
    @Test fun defensiveAdaptersAreDarkBoardOnly() {
        assertFalse(SkillBoardPermissionPolicy.isAllowed("NORMAL", "defensive_threat_intelligence"))
        assertFalse(SkillBoardPermissionPolicy.isAllowed("NORMAL", "defensive_static_security_review"))
        assertFalse(SkillBoardPermissionPolicy.isAllowed("NORMAL", "defensive_incident_evidence_triage"))
        assertTrue(SkillBoardPermissionPolicy.isAllowed("DARK", "defensive_threat_intelligence"))
        assertFalse(SkillBoardPermissionPolicy.isAllowed("DARK", "research_verification"))
        assertFalse(SkillBoardPermissionPolicy.isAllowed("UNKNOWN", "research_verification"))
    }
}