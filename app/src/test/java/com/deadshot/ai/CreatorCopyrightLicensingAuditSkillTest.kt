package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.skills.CreatorCopyrightLicensingAuditSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorCopyrightLicensingAuditSkillTest {
    @Test fun reportsUnreviewedAssetsAsBlockedAndOnlyOwnerClearedHashValidAssetsAsClear() = runBlocking {
        val root = Files.createTempDirectory("deadshot-copyright-audit-").toFile()
        try {
            val projectId = "proj_001"
            val assets = java.io.File(root, "$projectId/assets")
            val source = java.io.File(root, "sample.png").apply {
                writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
            }
            val library = CreatorTrustedAssetLibrary(assets)
            library.importAsset(
                source = source,
                id = "asset_001",
                sourceReference = "https://commons.wikimedia.org/wiki/File:sample.png",
                rights = CreatorAssetRights.UNREVIEWED
            )
            val profile = ProfessionalSkillCatalog.runtimeProfiles().first { it.id == "copyright_licensing_auditor" }
            val skill = CreatorCopyrightLicensingAuditSkill(profile, root)
            val task = BrainTask(
                id = "audit-1",
                instruction = "WORKFLOW: $projectId",
                skillId = profile.id
            )

            val blocked = skill.execute(task).getOrThrow()
            assertTrue(blocked.contains("Release blockers: 1"))
            assertTrue(blocked.contains("Commercial release: BLOCKED"))

            library.setRights(
                "asset_001",
                CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE,
                "Owner reviewed exact licence terms and attribution for the intended commercial edit."
            )
            val cleared = skill.execute(task).getOrThrow()
            assertTrue(cleared.contains("Commercial release: CLEARED IN OWNER RIGHTS REGISTER"))
            assertTrue(cleared.contains("Release blockers: 0"))
        } finally {
            root.deleteRecursively()
        }
    }
}
