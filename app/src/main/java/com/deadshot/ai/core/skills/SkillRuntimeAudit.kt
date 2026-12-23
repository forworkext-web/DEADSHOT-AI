package com.deadshot.ai.core.skills

enum class SkillImplementationKind {
    MODEL_ASSISTED_TEXT, OPEN_SCHOLARLY_RESEARCH, OFFLINE_ANDROID_TTS_WAV,
    NARRATION_PCM_MIX, TIMELINE_MATERIALIZER, H264_AAC_REVIEW_RENDERER, YOUTUBE_ACCOUNT_API, ASSET_PROVENANCE_AUDIT, MEDIA_QA
}
interface RuntimeSkillAdapter : DeadshotSkill {
    val implementationKind: SkillImplementationKind
    /** True only for a concrete application adapter wired to a real engine or provider. */
    val isProductionAdapter: Boolean get() = false
}

enum class SkillRuntimeAuditStatus {
    REGISTERED_TEXT_ONLY, REGISTERED_PARTIAL_ENGINE, REGISTERED_UNVERIFIED_ENGINE,
    DEVICE_VERIFIED, BLOCKED_BY_READINESS, MISSING_ADAPTER, MISCONFIGURED_ADAPTER,
    UNEXPECTED_ADAPTER, UNSUPPORTED_READINESS
}
data class SkillRuntimeAuditEntry(
    val skillId: String, val readiness: SkillReadiness, val expectedKind: SkillImplementationKind?,
    val actualKind: SkillImplementationKind?, val status: SkillRuntimeAuditStatus, val detail: String
)
data class SkillRuntimeAuditReport(val entries: List<SkillRuntimeAuditEntry>, val duplicateProfileIds: List<String>) {
    val isHealthy: Boolean get() = duplicateProfileIds.isEmpty() && entries.none {
        it.status in setOf(SkillRuntimeAuditStatus.MISSING_ADAPTER, SkillRuntimeAuditStatus.MISCONFIGURED_ADAPTER,
            SkillRuntimeAuditStatus.UNEXPECTED_ADAPTER, SkillRuntimeAuditStatus.UNSUPPORTED_READINESS)
    }
    val registeredCount: Int get() = entries.count { it.status in setOf(
        SkillRuntimeAuditStatus.REGISTERED_TEXT_ONLY, SkillRuntimeAuditStatus.REGISTERED_UNVERIFIED_ENGINE,
        SkillRuntimeAuditStatus.DEVICE_VERIFIED
    ) }
    val textOnlyCount: Int get() = entries.count { it.status == SkillRuntimeAuditStatus.REGISTERED_TEXT_ONLY }
    val partialEngineCount: Int get() = entries.count { it.status == SkillRuntimeAuditStatus.REGISTERED_PARTIAL_ENGINE }
    val blockedCount: Int get() = entries.count { it.status == SkillRuntimeAuditStatus.BLOCKED_BY_READINESS }
    fun summary(): String = buildString {
        append("SKILL RUNTIME AUDIT ").append(if (isHealthy) "PASSED" else "FAILED")
        append(" · ").append(registeredCount).append("/").append(entries.size).append(" executable profiles registered")
        append(" · ").append(textOnlyCount).append(" text/planning only · ").append(partialEngineCount).append(" partial engines")
        append(" · ").append(blockedCount).append(" explicitly blocked")
        val failures=entries.filter { it.status in setOf(SkillRuntimeAuditStatus.MISSING_ADAPTER,
            SkillRuntimeAuditStatus.MISCONFIGURED_ADAPTER, SkillRuntimeAuditStatus.UNEXPECTED_ADAPTER,
            SkillRuntimeAuditStatus.UNSUPPORTED_READINESS) }
        if(failures.isNotEmpty()) append(" · Issues: ").append(failures.joinToString("; ") { it.skillId+": "+it.detail })
        if(duplicateProfileIds.isNotEmpty()) append(" · Duplicate profiles: ").append(duplicateProfileIds.joinToString())
    }
}
object ProfessionalSkillRuntimeAuditor {
    fun expectedImplementation(profile: ProfessionalSkillProfile): SkillImplementationKind? {
        if(profile.readiness==SkillReadiness.MODEL_ASSISTED_TEXT_ONLY) return SkillImplementationKind.MODEL_ASSISTED_TEXT
        return when(profile.id) {
            "research_verification" -> SkillImplementationKind.OPEN_SCHOLARLY_RESEARCH
            "voice_director" -> SkillImplementationKind.OFFLINE_ANDROID_TTS_WAV
            "sound_designer" -> SkillImplementationKind.NARRATION_PCM_MIX
            "creator_timeline_materializer" -> SkillImplementationKind.TIMELINE_MATERIALIZER
            "professional_video_editor" -> SkillImplementationKind.H264_AAC_REVIEW_RENDERER
            "youtube_account_specialist", "youtube_channel_analyst" -> SkillImplementationKind.YOUTUBE_ACCOUNT_API
            "copyright_licensing_auditor" -> SkillImplementationKind.ASSET_PROVENANCE_AUDIT
            "documentary_quality_controller" -> SkillImplementationKind.MEDIA_QA
            else -> null
        }
    }
    fun audit(profiles: List<ProfessionalSkillProfile>, registry: SkillRegistry): SkillRuntimeAuditReport {
        val duplicates=profiles.groupBy { it.id }.filterValues { it.size>1 }.keys.sorted()
        val entries=profiles.map { profile ->
            val skill=registry.find(profile.id)
            val expected=expectedImplementation(profile)
            val actual=(skill as? RuntimeSkillAdapter)?.implementationKind
            when {
                profile.readiness in setOf(SkillReadiness.SPECIFIED_ONLY,SkillReadiness.DISABLED) ->
                    if(skill==null) SkillRuntimeAuditEntry(profile.id,profile.readiness,null,null,
                        SkillRuntimeAuditStatus.BLOCKED_BY_READINESS,"No executable adapter is registered by design.")
                    else SkillRuntimeAuditEntry(profile.id,profile.readiness,null,actual,
                        SkillRuntimeAuditStatus.UNEXPECTED_ADAPTER,"A specified-only or disabled profile has an executable adapter.")
                expected==null -> SkillRuntimeAuditEntry(profile.id,profile.readiness,null,actual,
                    SkillRuntimeAuditStatus.UNSUPPORTED_READINESS,"No runtime adapter contract is defined for this profile.")
                skill==null && profile.readiness==SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS ->
                    SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,null,
                        SkillRuntimeAuditStatus.REGISTERED_PARTIAL_ENGINE,"The documented partial engine exists, but its remaining production capabilities are not registered.")
                skill==null -> SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,null,
                    SkillRuntimeAuditStatus.MISSING_ADAPTER,"No executable adapter is registered for this profile.")
                skill !is RuntimeSkillAdapter || actual!=expected ||
                    (expected != SkillImplementationKind.MODEL_ASSISTED_TEXT && !skill.isProductionAdapter) ->
                    SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,actual,
                        SkillRuntimeAuditStatus.MISCONFIGURED_ADAPTER,
                        "Registered adapter does not attest to the required production implementation contract.")
                profile.readiness==SkillReadiness.MODEL_ASSISTED_TEXT_ONLY -> SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,actual,
                    SkillRuntimeAuditStatus.REGISTERED_TEXT_ONLY,"Bounded text/planning artefacts only.")
                profile.readiness==SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS -> SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,actual,
                    SkillRuntimeAuditStatus.REGISTERED_PARTIAL_ENGINE,"Only the documented partial engine is available.")
                profile.readiness==SkillReadiness.VERIFIED_ON_TARGET_DEVICE -> SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,actual,
                    SkillRuntimeAuditStatus.DEVICE_VERIFIED,"Target-device acceptance is explicitly recorded.")
                else -> SkillRuntimeAuditEntry(profile.id,profile.readiness,expected,actual,
                    SkillRuntimeAuditStatus.REGISTERED_UNVERIFIED_ENGINE,"Adapter is registered; device verification remains pending.")
            }
        }
        return SkillRuntimeAuditReport(entries,duplicates)
    }
}