package com.deadshot.ai

import com.deadshot.ai.core.agent.isNormalBoardSkillAllowed
import com.deadshot.ai.core.agent.isDarkBoardSkillAllowed
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterAgentCoordinatorSecurityTest {
    @Test fun defensiveEvidenceAdaptersAreDarkBoardOnly() {
        assertFalse(isNormalBoardSkillAllowed("defensive_threat_intelligence"))
        assertFalse(isNormalBoardSkillAllowed("defensive_static_security_review"))
        assertFalse(isNormalBoardSkillAllowed("defensive_incident_evidence_triage"))
        assertTrue(isNormalBoardSkillAllowed("research_verification"))
        assertTrue(isNormalBoardSkillAllowed("creator_video_editor"))
        assertTrue(isDarkBoardSkillAllowed("defensive_threat_intelligence"))
        assertFalse(isDarkBoardSkillAllowed("research_verification"))
    }
}
