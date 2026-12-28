package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse

/**
 * Registers only the backend text/planning adapters whose readiness was explicitly
 * assigned by the application composition root. This never upgrades a profile to
 * production-engine or device-verified readiness.
 */
object ProfessionalSkillRegistrar {
    fun registerModelAssistedTextAdapters(
        registry: SkillRegistry,
        profiles: List<ProfessionalSkillProfile>,
        generate: suspend (ModelRequest) -> Result<ModelResponse>,
        excludedSkillIds: Set<String> = emptySet()
    ) {
        profiles
            .filter { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY && it.id !in excludedSkillIds }
            .forEach { profile ->
                registry.register(ModelAssistedSpecialistSkill(profile, generate))
            }
    }
}

/** Runtime readiness audit: a catalogue label alone never proves an executable adapter exists. */
data class SkillRegistryAuditReport(
    val missingProfileAdapters: List<String>,
    val readinessMismatches: List<String>
) {
    val isValid: Boolean get() = missingProfileAdapters.isEmpty() && readinessMismatches.isEmpty()
}

object SkillRegistryAudit {
    fun audit(
        profiles: List<ProfessionalSkillProfile>,
        registry: SkillRegistry
    ): SkillRegistryAuditReport {
        val byId = registry.all().associateBy { it.id }
        val missing = profiles.map { it.id }.filter { it !in byId }.distinct().sorted()
        val mismatches = profiles.mapNotNull { profile ->
            val skill = byId[profile.id] ?: return@mapNotNull null
            when (profile.readiness) {
                SkillReadiness.SPECIFIED_ONLY ->
                    "${profile.id}: specified-only profile has an executable registration."
                SkillReadiness.MODEL_ASSISTED_TEXT_ONLY ->
                    if (skill is ModelAssistedSpecialistSkill || skill is CreativeSpecialistEngineSkill) null
                    else "${profile.id}: model-assisted readiness does not match its registered adapter."
                SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED ->
                    if (skill is ModelAssistedSpecialistSkill || skill is CreativeSpecialistEngineSkill)
                        "${profile.id}: text-only adapter is overstated as an integrated engine."
                    else null
                SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS,
                SkillReadiness.VERIFIED_ON_TARGET_DEVICE,
                SkillReadiness.DISABLED -> null
            }
        }.sorted()
        return SkillRegistryAuditReport(missing, mismatches)
    }
}
