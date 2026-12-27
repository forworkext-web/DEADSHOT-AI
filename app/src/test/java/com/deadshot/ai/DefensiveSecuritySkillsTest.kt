package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.skills.DefensiveThreatIntelligenceSkill
import com.deadshot.ai.core.skills.StaticSecurityReviewSkill
import com.deadshot.ai.core.skills.IncidentEvidenceTriageSkill
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class DefensiveSecuritySkillsTest {
    @Test
    fun threatIntelligenceExtractsIndicatorsOnlyFromSuppliedEvidence() = runBlocking {
        val skill = DefensiveThreatIntelligenceSkill()
        val result = skill.execute(
            BrainTask(
                id = "dark.d1.test",
                instruction = "Advisory mentions CVE-2026-12345 and host 203.0.113.7 with hash " +
                    "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                skillId = skill.id,
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
        ).getOrThrow()

        assertTrue(result.contains("CVE-2026-12345"))
        assertTrue(result.contains("203.0.113.7"))
        assertTrue(result.contains("SHA-256"))
        assertTrue(result.contains("No reputation lookup or attribution"))
    }

    @Test
    fun staticReviewReportsLineSpecificConfigurationFindings() = runBlocking {
        val skill = StaticSecurityReviewSkill()
        val result = skill.execute(
            BrainTask(
                id = "dark.d2.test",
                instruction = "<application android:usesCleartextTraffic=\"true\">\n" +
                    "    <application android:debuggable=\"true\" />",
                skillId = skill.id,
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
        ).getOrThrow()

        assertTrue(result.contains("ANDROID_CLEAR_TEXT"))
        assertTrue(result.contains("Line 1"))
        assertTrue(result.contains("DEBUGGABLE_RELEASE"))
        assertTrue(result.contains("not a full SAST scan"))
    }

    @Test
    fun incidentTriageDoesNotClaimCompromiseFromLogMatches() = runBlocking {
        val skill = IncidentEvidenceTriageSkill()
        val result = skill.execute(
            BrainTask(
                id = "dark.d3.test",
                instruction = "2026-12-27 10:01: authentication failure for user root\n" +
                    "2026-12-27 10:02: invalid user guest",
                skillId = skill.id,
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
        ).getOrThrow()

        assertTrue(result.contains("Line 1"))
        assertTrue(result.contains("Line 2"))
        assertTrue(result.contains("does not determine attribution"))
    }
}
