package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.media.WikimediaCommonsAssetSource
import com.deadshot.ai.core.skills.CreatorExternalVisualSourcingSkill
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlinx.coroutines.runBlocking

class CreatorExternalVisualSourcingSkillTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun exactOwnerApprovalIsRequiredBeforeCommonsAssetEntersTrustSet() = runBlocking {
        val root = File(temporary.root, "creator-projects")
        val source = WikimediaCommonsAssetSource(
            getJson = { commonsResponse() },
            download = { _, destination, _ ->
                destination.writeBytes(PNG_SIGNATURE + byteArrayOf(1, 2, 3))
            }
        )
        val skill = CreatorExternalVisualSourcingSkill(root, source)
        val searchTask = BrainTask(
            id = "commons-search-task",
            instruction = "WORKFLOW: commons-project01\nQUERY: ancient observatory",
            skillId = "creator_external_visual_sourcing"
        )
        val staged = skill.execute(searchTask).getOrThrow()
        assertTrue(staged.contains("OWNER REVIEW REQUIRED"))
        val library = CreatorTrustedAssetLibrary(File(root, "commons-project01/assets"))
        val record = library.listRecords().single()
        assertTrue(record.rights == CreatorAssetRights.UNREVIEWED)
        assertFalse(library.commerciallyClearedAssetIds().contains(record.id))

        val page = "https://commons.wikimedia.org/wiki/File:Observatory.png"
        val license = "https://creativecommons.org/licenses/by-sa/4.0/"
        val approvalTask = BrainTask(
            id = "commons-approval-task",
            instruction = "WORKFLOW: commons-project01\nACTION: APPROVE_ASSET\nASSET_ID: ${record.id}\nLICENSE_EVIDENCE: I reviewed CC BY-SA 4.0 for commercial derivative use and attribution. Source page: $page Licence: $license",
            skillId = "creator_external_visual_sourcing"
        )
        assertTrue(skill.requiresOwnerApproval(approvalTask))
        assertTrue(skill.executeWithOwnerApproval(approvalTask, false).isFailure)
        assertTrue(library.record(record.id).rights == CreatorAssetRights.UNREVIEWED)

        val approved = skill.executeWithOwnerApproval(approvalTask, true).getOrThrow()
        assertTrue(approved.contains("EXACT EXTERNAL ASSET RIGHTS REVIEW RECORDED"))
        assertTrue(library.record(record.id).rights == CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE)
        assertTrue(library.commerciallyClearedAssetIds().contains(record.id))
    }

    private fun commonsResponse(): JSONObject {
        val metadata = JSONObject()
            .put("LicenseShortName", JSONObject().put("value", "CC BY-SA 4.0"))
            .put("LicenseUrl", JSONObject().put("value", "https://creativecommons.org/licenses/by-sa/4.0/"))
            .put("Artist", JSONObject().put("value", "Archive photographer"))
            .put("Credit", JSONObject().put("value", "Open archive"))
            .put("UsageTerms", JSONObject().put("value", "Attribution required"))
        val image = JSONObject()
            .put("url", "https://upload.wikimedia.org/wikipedia/commons/a/a0/observatory.png")
            .put("mime", "image/png")
            .put("extmetadata", metadata)
        val page = JSONObject()
            .put("title", "File:Observatory.png")
            .put("canonicalurl", "https://commons.wikimedia.org/wiki/File:Observatory.png")
            .put("imageinfo", JSONArray().put(image))
        return JSONObject().put("query", JSONObject().put("pages", JSONObject().put("42", page)))
    }

    private companion object {
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    }
}
