package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProfessionalSkillRuntimeAuditorTest {
    private class ConcreteSkill : DeadshotSkill {
        override val id = "concrete"
        override val displayName = "Concrete"
        override suspend fun execute(task: BrainTask): Result<String> = Result.success("done")
    }

    private fun profile(id: String, readiness: SkillReadiness) = ProfessionalSkillProfile(
        id = id,
        displayName = id,
        mission = "mission",
        requiredEngines = listOf("engine"),
        expectedOutputs = listOf("output"),
        qualityGates = listOf(SkillQualityGate("gate", "required")),
        readiness = readiness
    )

    @Test fun registryMatchDoesNotUpgradeReadiness() {
        val registry = SkillRegistry().apply { register(ConcreteSkill()) }
        val audits = ProfessionalSkillRuntimeAuditor.inspect(
            listOf(profile("concrete", SkillReadiness.MODEL_ASSISTED_TEXT_ONLY)),
            registry
        )
        assertEquals(1, audits.size)
        assertEquals(SkillReadiness.MODEL_ASSISTED_TEXT_ONLY, audits.single().declaredReadiness)
        assertEquals(0, ProfessionalSkillRuntimeAuditor.productionReadyCount(audits))
    }

    @Test fun unmatchedProfileIsClearlyReportedAsUnregistered() {
        val registry = SkillRegistry()
        val audit = ProfessionalSkillRuntimeAuditor.inspect(
            listOf(profile("missing", SkillReadiness.SPECIFIED_ONLY)),
            registry
        ).single()
        assertFalse(audit.adapterRegisteredByProfileId)
        assertFalse(audit.verifiedOnTargetDevice)
    }
}
