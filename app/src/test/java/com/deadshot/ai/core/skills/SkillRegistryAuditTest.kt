package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillRegistryAuditTest {
    private fun skill(id: String) = object : DeadshotSkill {
        override val id = id
        override val displayName = id
        override val actionKind = ActionKind.CREATE_LOCAL_DRAFT
        override suspend fun execute(task: BrainTask) = Result.success("ok")
    }

    @Test fun rejectsMissingProfileAdapters() {
        val profile = ProfessionalSkillProfile("missing_skill", "Missing", "test", emptyList(), emptyList(), emptyList())
        val report = SkillRegistryAudit.audit(listOf(profile), SkillRegistry())
        assertFalse(report.isValid)
        assertTrue(report.missingProfileAdapters.contains("missing_skill"))
    }

    @Test fun rejectsTextOnlyAdapterMislabelledAsIntegratedEngine() {
        val profile = ProfessionalSkillProfile(
            "text_skill", "Text", "test", emptyList(), emptyList(), emptyList(),
            SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED
        )
        val registry = SkillRegistry().apply { register(ModelAssistedSpecialistSkill(profile) { Result.success(com.deadshot.ai.core.brain.ModelResponse("text", "qwen")) }) }
        val report = SkillRegistryAudit.audit(listOf(profile), registry)
        assertFalse(report.isValid)
        assertTrue(report.readinessMismatches.isNotEmpty())
    }

    @Test fun acceptsDedicatedCreativeTextAdapterOnlyAsModelAssisted() {
        val profile = ProfessionalSkillCatalog.find("documentary_story_architect")!!
            .copy(readiness = SkillReadiness.MODEL_ASSISTED_TEXT_ONLY)
        val registry = SkillRegistry().apply {
            register(CreativeSpecialistEngineSkill(profile) { Result.success(com.deadshot.ai.core.brain.ModelResponse("[CENTRAL QUESTION]\n[CENTRAL QUESTION]x\n[AUDIENCE PROMISE]\n[STORY ARC]\n[CHAPTER MAP]\n[RETENTION AND PAYOFF]\n[EVIDENCE SAFETY]", "qwen")) })
        }
        assertTrue(SkillRegistryAudit.audit(listOf(profile), registry).isValid)
    }
}
