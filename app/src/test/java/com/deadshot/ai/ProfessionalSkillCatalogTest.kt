package com.deadshot.ai

import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillGateEvidence
import com.deadshot.ai.core.skills.SkillGateVerdict
import com.deadshot.ai.core.skills.SkillEvidenceVerifier
import com.deadshot.ai.core.skills.SkillQualityEvaluator
import com.deadshot.ai.core.skills.SkillQualityStatus
import com.deadshot.ai.core.skills.SkillReadiness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfessionalSkillCatalogTest {
    private val validTestEvidence = SkillEvidenceVerifier { reference, gateId ->
        reference == "test://$gateId"
    }

    @Test
    fun profilesAreUniqueAndNotMisreportedAsLiveSkills() {
        val profiles = ProfessionalSkillCatalog.all()
        assertTrue(profiles.size >= 14)
        assertEquals(profiles.size, profiles.map { it.id }.toSet().size)
        assertTrue(profiles.all { it.readiness in setOf(SkillReadiness.SPECIFIED_ONLY, SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS) })
    }

    @Test
    fun runtimeProfilesDistinguishTheNarrowLiveResearchConnectorFromTextOnlyRoles() {
        val profiles = ProfessionalSkillCatalog.runtimeProfiles()
        assertTrue(profiles.isNotEmpty())
        val research = profiles.single { it.id == "research_verification" }
        val voice = profiles.single { it.id == "voice_director" }
        val timeline = profiles.single { it.id == "creator_timeline_materializer" }
        val editor = profiles.single { it.id == "professional_video_editor" }
        val sound = profiles.single { it.id == "sound_designer" }
        val shortsBatch = profiles.single { it.id == "creator_shorts_batch" }
        val workflowOrchestrator = profiles.single { it.id == "workflow_orchestrator" }
        val thumbnails = profiles.single { it.id == "thumbnail_metadata_strategist" }
        val archivist = profiles.single { it.id == "project_memory_archivist" }
        val deviceOperator = profiles.single { it.id == "android_device_operator" }
        val qualityController = profiles.single { it.id == "documentary_quality_controller" }
        val dataAnalyst = profiles.single { it.id == "intelligent_data_analyst" }
        val channelAnalyst = profiles.single { it.id == "youtube_channel_analyst" }
        val partialEngineIds = setOf(
            "research_verification", "professional_video_editor", "sound_designer",
            "creator_shorts_batch", "creator_delivery_packager", "youtube_private_upload_executor",
            "youtube_community_reader", "workflow_orchestrator", "engine_forge_dependency_audit"
        )
        partialEngineIds.forEach { id ->
            assertEquals("$id must remain visibly partial", SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS,
                profiles.single { it.id == id }.readiness)
        }
        val textOnlyIds = setOf(
            "documentary_story_architect", "documentary_scriptwriter",
            "cinematic_storyboard_director", "motion_graphics_typography"
        )
        textOnlyIds.forEach { id ->
            assertEquals("$id is planning text only", SkillReadiness.MODEL_ASSISTED_TEXT_ONLY,
                profiles.single { it.id == id }.readiness)
        }
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, voice.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, timeline.readiness)
        assertEquals(SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS, editor.readiness)
        assertEquals(SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS, sound.readiness)
        assertEquals(SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS, shortsBatch.readiness)
        assertTrue(shortsBatch.expectedOutputs.any { it.contains("nine procedural 1280x720 thumbnail PNGs") })
        assertTrue(shortsBatch.qualityGates.any { it.id == "thumbnail_integrity" })
        assertEquals(SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS, workflowOrchestrator.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, channelAnalyst.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, thumbnails.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, archivist.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, deviceOperator.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, qualityController.readiness)
        assertEquals(SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED, dataAnalyst.readiness)
        assertFalse(profiles.any { it.readiness == SkillReadiness.SPECIFIED_ONLY || it.readiness == SkillReadiness.DISABLED })
        assertTrue(profiles.filterNot { it.id in partialEngineIds || it.id in textOnlyIds }
            .all { it.readiness == SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED })
        assertTrue(profiles.filterNot {
            it.id in setOf(
                "github_repository_intelligence", "research_verification", "voice_director",
                "creator_timeline_materializer", "professional_video_editor", "sound_designer",
                "thumbnail_metadata_strategist", "project_memory_archivist", "android_device_operator",
                "documentary_quality_controller", "intelligent_data_analyst", "creator_shorts_batch", "workflow_orchestrator", "youtube_channel_analyst", "copyright_licensing_auditor",
                "engine_forge_dependency_audit", "youtube_private_upload_executor", "youtube_community_reader", "creator_delivery_packager", "documentary_story_architect", "documentary_scriptwriter", "cinematic_storyboard_director", "motion_graphics_typography"
            )
        }.all { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY })
    }

    @Test
    fun dataAnalystProfileRequiresRealParserAndStatisticalEvidence() {
        val analyst = ProfessionalSkillCatalog.find("intelligent_data_analyst")!!
        assertTrue(analyst.requiredEngines.containsAll(listOf("bounded_csv_parser", "descriptive_statistics", "iqr_outlier_screen")))
        assertTrue(analyst.qualityGates.any { it.id == "privacy" })
        assertTrue(analyst.qualityGates.any { it.id == "statistical_correctness" })
    }

    @Test
    fun soundAndVideoRolesHaveProductionAcceptanceGates() {
        val sound = ProfessionalSkillCatalog.find("sound_designer")
        val editor = ProfessionalSkillCatalog.find("professional_video_editor")
        assertNotNull(sound)
        assertNotNull(editor)
        assertEquals(6, sound!!.qualityGates.size)
        assertEquals(7, editor!!.qualityGates.size)
        assertTrue(sound.requiredEngines.containsAll(
            listOf("pcm_wav_mixer", "gated_integrated_lufs_master", "oversampled_inter_sample_peak_estimator", "streaming_pcm_audio_analyzer")
        ))
        assertTrue(editor.requiredEngines.containsAll(
            listOf("timeline_engine", "android_media_codec_encoder", "2k_final_export_pipeline", "mp4_muxer", "independent_media_probe", "preview_approval_gate", "wikimedia_commons_asset_source", "external_asset_owner_rights_gate")
        ))
        assertTrue(editor.qualityGates.any { it.id == "preview_approval" })
        assertTrue(editor.qualityGates.any { it.id == "external_asset_rights" })
        assertTrue(sound.qualityGates.any { it.id == "integrated_loudness" })
    }

    @Test
    fun completeEvidencePasses() {
        val profile = ProfessionalSkillCatalog.find("sound_designer")!!
        val evidence = profile.qualityGates.map {
            SkillGateEvidence(it.id, SkillGateVerdict.PASS, "test://" + it.id)
        }
        val report = SkillQualityEvaluator.evaluate(profile, evidence, validTestEvidence)
        assertEquals(SkillQualityStatus.PASSED, report.status)
        assertTrue(report.mayProceed)
    }

    @Test
    fun missingRequiredGateBlocks() {
        val profile = ProfessionalSkillCatalog.find("professional_video_editor")!!
        val evidence = profile.qualityGates.drop(1).map {
            SkillGateEvidence(it.id, SkillGateVerdict.PASS, "test://" + it.id)
        }
        val report = SkillQualityEvaluator.evaluate(profile, evidence, validTestEvidence)
        assertEquals(SkillQualityStatus.BLOCKED, report.status)
        assertFalse(report.mayProceed)
        assertEquals(listOf(profile.qualityGates.first().id), report.missingRequiredGateIds)
    }

    @Test
    fun failedGateBlocksEvenWhenOthersPass() {
        val profile = ProfessionalSkillCatalog.find("documentary_quality_controller")!!
        val evidence = profile.qualityGates.mapIndexed { index, gate ->
            SkillGateEvidence(
                gate.id,
                if (index == 0) SkillGateVerdict.FAIL else SkillGateVerdict.PASS,
                "test://" + gate.id
            )
        }
        val report = SkillQualityEvaluator.evaluate(profile, evidence, validTestEvidence)
        assertEquals(SkillQualityStatus.BLOCKED, report.status)
        assertTrue(report.failedGateIds.contains(profile.qualityGates.first().id))
    }

    @Test
    fun blankEvidenceUnknownGateAndDuplicateGateCannotPass() {
        val profile = ProfessionalSkillCatalog.find("research_verification")!!
        val complete = profile.qualityGates.map {
            SkillGateEvidence(it.id, SkillGateVerdict.PASS, "test://" + it.id)
        }
        val noReference = complete.toMutableList().apply {
            this[0] = SkillGateEvidence(profile.qualityGates.first().id, SkillGateVerdict.PASS, "")
        }
        assertEquals(
            SkillQualityStatus.NEEDS_REVIEW,
            SkillQualityEvaluator.evaluate(profile, noReference, validTestEvidence).status
        )
        val unknown = complete + SkillGateEvidence("unregistered_gate", SkillGateVerdict.PASS, "test://unknown")
        assertEquals(SkillQualityStatus.BLOCKED, SkillQualityEvaluator.evaluate(profile, unknown, validTestEvidence).status)
        val duplicate = complete + complete.first()
        assertEquals(SkillQualityStatus.BLOCKED, SkillQualityEvaluator.evaluate(profile, duplicate, validTestEvidence).status)
    }

    @Test
    fun modelInventedEvidenceReferenceCannotPassWithoutHostVerification() {
        val profile = ProfessionalSkillCatalog.find("sound_designer")!!
        val evidence = profile.qualityGates.map {
            SkillGateEvidence(it.id, SkillGateVerdict.PASS, "test://invented-by-model/" + it.id)
        }
        val report = SkillQualityEvaluator.evaluate(
            profile, evidence, SkillEvidenceVerifier { _, _ -> false }
        )
        assertEquals(SkillQualityStatus.NEEDS_REVIEW, report.status)
        assertFalse(report.mayProceed)
        assertEquals(profile.qualityGates.map { it.id }.sorted(), report.invalidEvidenceIds)
    }

    @Test
    fun modelSelfRatingIsNotReproducibleEvidence() {
        val profile = ProfessionalSkillCatalog.find("documentary_scriptwriter")!!
        val evidence = profile.qualityGates.map {
            SkillGateEvidence(it.id, SkillGateVerdict.PASS, "model-self-rating")
        }
        val report = SkillQualityEvaluator.evaluate(profile, evidence, validTestEvidence)
        assertEquals(SkillQualityStatus.NEEDS_REVIEW, report.status)
        assertFalse(report.mayProceed)
    }

    @Test
    fun deliveryPackagerContractMatchesHashVerifiedSeparateFileOutput() {
        val profile = ProfessionalSkillCatalog.find("creator_delivery_packager")!!
        assertTrue(profile.requiredEngines.contains("sha256_delivery_manifest"))
        assertFalse(profile.requiredEngines.contains("strict_delivery_zip"))
        assertTrue(profile.expectedOutputs.any { it.contains("SHA-256 manifest") })
        assertTrue(profile.qualityGates.any { it.id == "manifest_integrity" })
        assertFalse(profile.qualityGates.any { it.id == "archive_integrity" })
    }
}
