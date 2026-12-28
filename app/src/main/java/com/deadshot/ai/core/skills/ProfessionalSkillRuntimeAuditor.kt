package com.deadshot.ai.core.skills

data class ProfessionalSkillRuntimeAudit(
    val profileId: String,
    val displayName: String,
    val declaredReadiness: SkillReadiness,
    val adapterRegisteredByProfileId: Boolean,
    val adapterExecutionReadiness: String?,
    val requiredEngineCount: Int,
    val requiredQualityGateCount: Int,
    val verifiedOnTargetDevice: Boolean
)

/**
 * Compares documentary capability profiles with actual host-registered skill adapters.
 * It never upgrades a profile: registration and model-generated text are not proof of
 * production completeness or device acceptance.
 */
object ProfessionalSkillRuntimeAuditor {
    fun inspect(
        profiles: List<ProfessionalSkillProfile>,
        registry: SkillRegistry
    ): List<ProfessionalSkillRuntimeAudit> {
        return profiles.map { profile ->
            val skill = registry.find(profile.id)
            val readiness = (skill as? ReadinessAwareDeadshotSkill)?.executionReadiness
            ProfessionalSkillRuntimeAudit(
                profileId = profile.id,
                displayName = profile.displayName,
                declaredReadiness = profile.readiness,
                adapterRegisteredByProfileId = skill != null,
                adapterExecutionReadiness = readiness?.take(500),
                requiredEngineCount = profile.requiredEngines.size,
                requiredQualityGateCount = profile.qualityGates.count { it.required },
                verifiedOnTargetDevice = profile.readiness == SkillReadiness.VERIFIED_ON_TARGET_DEVICE
            )
        }
    }

    fun productionReadyCount(audits: List<ProfessionalSkillRuntimeAudit>): Int =
        audits.count { it.verifiedOnTargetDevice && it.adapterRegisteredByProfileId }
}
