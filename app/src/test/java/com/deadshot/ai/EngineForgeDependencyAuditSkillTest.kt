package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.engines.OsvDependencyScanner
import com.deadshot.ai.core.engines.OsvQueryBatchTransport
import com.deadshot.ai.core.skills.EngineForgeDependencyAuditSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.engines.OsvVulnerabilityId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineForgeDependencyAuditSkillTest {
    @Test fun skillReturnsBoundedEvidenceAndDoesNotClaimSecurityCertification() = runBlocking {
        val profile = ProfessionalSkillCatalog.runtimeProfiles().single { it.id == "engine_forge_dependency_audit" }
        val skill = EngineForgeDependencyAuditSkill(
            profile,
            OsvDependencyScanner(OsvQueryBatchTransport { deps ->
                List(deps.size) { listOf(OsvVulnerabilityId("GHSA-abcd-1234-efgh", null)) }
            })
        )
        val result = skill.execute(
            BrainTask(
                id = "forge-audit-1",
                skillId = profile.id,
                instruction = "DEPENDENCIES:\norg.example:sample:1.2.3"
            )
        ).getOrThrow()
        assertTrue(result.contains("GHSA-abcd-1234-efgh"))
        assertTrue(result.contains("not a security certification"))
    }
}
