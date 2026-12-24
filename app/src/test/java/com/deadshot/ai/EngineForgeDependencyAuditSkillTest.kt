package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.engines.BundledMavenDependencyInventory
import com.deadshot.ai.core.engines.OsvDependencyScanner
import com.deadshot.ai.core.engines.OsvQueryBatchTransport
import com.deadshot.ai.core.skills.EngineForgeDependencyAuditSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.engines.OsvVulnerabilityId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineForgeDependencyAuditSkillTest {
    @Test fun skillUsesBuildGeneratedInventoryWhenNoManualListIsSupplied() = runBlocking {
        val profile = ProfessionalSkillCatalog.runtimeProfiles().single { it.id == "engine_forge_dependency_audit" }
        val inventoryJson = """{
            "schemaVersion":1,
            "source":"Gradle resolved Android runtime dependency graph",
            "configuration":"debugRuntimeClasspath+releaseRuntimeClasspath",
            "dependencyCount":1,
            "dependencies":[{"group":"org.example","artifact":"sample","version":"1.2.3"}]
        }"""
        val skill = EngineForgeDependencyAuditSkill(
            profile = profile,
            scanner = OsvDependencyScanner(OsvQueryBatchTransport { deps ->
                List(deps.size) { listOf(OsvVulnerabilityId("GHSA-abcd-1234-efgh", null)) }
            }),
            bundledInventory = BundledMavenDependencyInventory {
                java.io.ByteArrayInputStream(inventoryJson.toByteArray(Charsets.UTF_8))
            }
        )

        val result = skill.execute(
            BrainTask(
                id = "forge-audit-auto",
                skillId = profile.id,
                instruction = "Audit the Android runtime dependency inventory."
            )
        ).getOrThrow()

        assertTrue(result.contains("Build-generated, Gradle-resolved Android runtime dependency inventory"))
        assertTrue(result.contains("org.example:sample:1.2.3"))
        assertTrue(result.contains("GHSA-abcd-1234-efgh"))
    }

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
