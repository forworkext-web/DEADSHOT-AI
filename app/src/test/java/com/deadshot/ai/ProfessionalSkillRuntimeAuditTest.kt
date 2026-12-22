package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.skills.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProfessionalSkillRuntimeAuditTest {
    private class DescriptorSkill(
        override val id: String,
        override val implementationKind: SkillImplementationKind
    ) : RuntimeSkillAdapter {
        override val displayName: String = id
        override suspend fun execute(task: BrainTask): Result<String> = Result.success("test adapter")
    }

    private val generate: suspend (ModelRequest) -> Result<ModelResponse> = {
        Result.success(ModelResponse("bounded text output", "test-provider"))
    }

    @Test
    fun textRegistrarDoesNotPretendProductionEnginesAreRegistered() = runBlocking {
        val profiles = ProfessionalSkillCatalog.runtimeProfiles()
        val registry = SkillRegistry()
        ProfessionalSkillRegistrar.registerModelAssistedTextAdapters(registry, profiles, generate)

        val report = ProfessionalSkillRuntimeAuditor.audit(profiles, registry)

        assertFalse("Missing production adapters must make the audit unhealthy: ${report.summary()}", report.isHealthy)
        assertEquals(11, report.textOnlyCount)
        assertEquals(11, report.registeredCount)
        assertEquals(6, report.entries.count { it.status == SkillRuntimeAuditStatus.MISSING_ADAPTER })
        assertEquals(1, report.partialEngineCount)
        assertEquals(0, report.blockedCount)
        assertTrue(report.entries.filter { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }
            .all { it.status == SkillRuntimeAuditStatus.REGISTERED_TEXT_ONLY })
    }

    @Test
    fun missingProductionAdapterIsReportedAsMissingNotAvailable() {
        val profiles = ProfessionalSkillCatalog.runtimeProfiles()
        val registry = SkillRegistry()
        ProfessionalSkillRegistrar.registerModelAssistedTextAdapters(registry, profiles, generate)
        profiles.filter { it.id != "youtube_account_specialist" &&
            it.readiness != SkillReadiness.MODEL_ASSISTED_TEXT_ONLY
        }.forEach { profile ->
            registry.register(DescriptorSkill(profile.id, requireNotNull(ProfessionalSkillRuntimeAuditor.expectedImplementation(profile))))
        }
        val report = ProfessionalSkillRuntimeAuditor.audit(profiles, registry)
        assertFalse(report.isHealthy)
        assertEquals(SkillRuntimeAuditStatus.MISSING_ADAPTER,
            report.entries.single { it.skillId == "youtube_account_specialist" }.status)
    }

    @Test
    fun wrongEngineCannotMasqueradeAsTheRequiredSpecialist() {
        val profiles = ProfessionalSkillCatalog.runtimeProfiles()
        val registry = SkillRegistry()
        ProfessionalSkillRegistrar.registerModelAssistedTextAdapters(registry, profiles, generate)
        profiles.filter { it.readiness != SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }.forEach { profile ->
            val expected = requireNotNull(ProfessionalSkillRuntimeAuditor.expectedImplementation(profile))
            val actual = if (profile.id == "professional_video_editor") SkillImplementationKind.NARRATION_PCM_MIX else expected
            registry.register(DescriptorSkill(profile.id, actual))
        }
        val report = ProfessionalSkillRuntimeAuditor.audit(profiles, registry)
        assertFalse(report.isHealthy)
        assertEquals(SkillRuntimeAuditStatus.MISCONFIGURED_ADAPTER,
            report.entries.single { it.skillId == "professional_video_editor" }.status)
    }

    @Test
    fun descriptorWithMatchingKindCannotMasqueradeAsProductionAdapter() {
        val profile = ProfessionalSkillCatalog.runtimeProfiles()
            .single { it.id == "professional_video_editor" }
        val registry = SkillRegistry()
        registry.register(DescriptorSkill(profile.id, SkillImplementationKind.H264_AAC_REVIEW_RENDERER))

        val entry = ProfessionalSkillRuntimeAuditor.audit(listOf(profile), registry).entries.single()

        assertEquals(SkillRuntimeAuditStatus.MISCONFIGURED_ADAPTER, entry.status)
        assertTrue(entry.detail.contains("production implementation contract"))
    }

    @Test
    fun specifiedOnlyAndDisabledProfilesRemainExplicitlyBlocked() {
        val profiles = listOf(
            ProfessionalSkillCatalog.find("documentary_story_architect")!!.copy(readiness = SkillReadiness.SPECIFIED_ONLY),
            ProfessionalSkillCatalog.find("documentary_scriptwriter")!!.copy(readiness = SkillReadiness.DISABLED)
        )
        val report = ProfessionalSkillRuntimeAuditor.audit(profiles, SkillRegistry())
        assertTrue(report.isHealthy)
        assertEquals(2, report.blockedCount)
        assertTrue(report.entries.all { it.status == SkillRuntimeAuditStatus.BLOCKED_BY_READINESS })
    }
}
