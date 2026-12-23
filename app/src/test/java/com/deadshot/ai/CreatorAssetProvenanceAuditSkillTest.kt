package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.skills.CreatorAssetProvenanceAuditSkill
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CreatorAssetProvenanceAuditSkillTest {
    private fun task() = BrainTask(
        id = "asset-audit-test",
        instruction = """{"operation":"audit_asset_library"}""",
        skillId = "copyright_licensing_auditor"
    )

    @Test
    fun reportsUnreviewedAssetAndBlocksRelease() = runBlocking {
        val root = Files.createTempDirectory("deadshot-assets").toFile()
        try {
            val source = File(root, "source.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
            val library = CreatorTrustedAssetLibrary(File(root, "library"))
            library.importAsset(source, "asset_01", "owner-import:camera-roll")
            val output = CreatorAssetProvenanceAuditSkill(library).execute(task()).getOrThrow()
            val report = JSONObject(output.substringAfter("\n"))
            assertEquals(1, report.getInt("asset_count"))
            assertEquals(1, report.getInt("unreviewed_rights_count"))
            assertTrue(report.getBoolean("release_blocked"))
            assertTrue(report.getJSONArray("assets").getJSONObject(0).getBoolean("integrity_valid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun detectsTamperedAssetBytesByHash() = runBlocking {
        val root = Files.createTempDirectory("deadshot-assets").toFile()
        try {
            val source = File(root, "source.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
            val library = CreatorTrustedAssetLibrary(File(root, "library"))
            library.importAsset(source, "asset_02", "owner-import:camera-roll")
            File(root, "library/asset_02/asset.bin").writeBytes(byteArrayOf(9, 9, 9))
            val output = CreatorAssetProvenanceAuditSkill(library).execute(task()).getOrThrow()
            val report = JSONObject(output.substringAfter("\n"))
            assertEquals(1, report.getInt("integrity_failures"))
            assertTrue(report.getBoolean("release_blocked"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordedCommercialClearanceIsReportedWithoutClaimingLegalVerification() = runBlocking {
        val root = Files.createTempDirectory("deadshot-assets").toFile()
        try {
            val source = File(root, "source.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
            val library = CreatorTrustedAssetLibrary(File(root, "library"))
            library.importAsset(source, "asset_03", "owner-import:camera-roll",
                CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE, "owner-review:license-record-7")
            val output = CreatorAssetProvenanceAuditSkill(library).execute(task()).getOrThrow()
            val report = JSONObject(output.substringAfter("\n"))
            assertEquals(1, report.getInt("owner_recorded_commercial_clearance_count"))
            assertTrue(report.getJSONArray("limitations").length() >= 3)
            assertFalse(report.getBoolean("release_blocked"))
        } finally {
            root.deleteRecursively()
        }
    }
}
