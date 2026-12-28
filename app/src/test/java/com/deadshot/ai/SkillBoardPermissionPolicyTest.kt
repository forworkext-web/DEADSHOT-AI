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
        assertFalse(SkillBoardPermissionPolicy.isAllowed("NORMAL", "dark_capability_bridge"))
        assertTrue(SkillBoardPermissionPolicy.isAllowed("DARK", "defensive_threat_intelligence"))
        assertTrue(SkillBoardPermissionPolicy.isAllowed("DARK", "dark_capability_bridge"))
        assertTrue(SkillBoardPermissionPolicy.isAllowed("NORMAL", "character_agent_council"))
        assertTrue(SkillBoardPermissionPolicy.isAllowed("DARK", "character_agent_council"))
        assertFalse(SkillBoardPermissionPolicy.isAllowed("DARK", "research_verification"))
        assertFalse(SkillBoardPermissionPolicy.isAllowed("UNKNOWN", "research_verification"))
    }
}