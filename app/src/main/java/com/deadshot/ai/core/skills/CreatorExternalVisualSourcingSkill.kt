package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.media.WikimediaCommonsAssetSource
import kotlinx.coroutines.CancellationException
import java.io.File
import java.security.MessageDigest

/**
 * Qwen-callable external visual sourcing. Search/download is read-only with
 * respect to publication; every asset is imported UNREVIEWED and cannot enter
 * the final-export trust set until the host owner-approval gate records clearance.
 */
class CreatorExternalVisualSourcingSkill(
    private val projectsRootDirectory: File,
    private val source: WikimediaCommonsAssetSource = WikimediaCommonsAssetSource()
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ActionKindAwareDeadshotSkill, ProofAwareDeadshotSkill {
    override val id: String = "creator_external_visual_sourcing"
    override val displayName: String = "External Visual Asset Sourcing"
    override val description: String =
        "Search Wikimedia Commons for commercial-use-compatible image or video-footage candidates, download bounded originals into app-private storage, preserve attribution/licence provenance, and keep every imported asset blocked until exact owner rights approval."

    override fun actionKindFor(task: BrainTask): ActionKind =
        if (requiresOwnerApproval(task)) ActionKind.DELETE_OR_OVERWRITE_DATA
        else ActionKind.CREATE_LOCAL_DRAFT

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        if (!output.startsWith("[EXACT EXTERNAL ASSET RIGHTS REVIEW RECORDED]")) return null
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1) ?: return null
        val assetId = ASSET_ID.find(task.instruction)?.groupValues?.get(1) ?: return null
        val reportedSha = Regex("(?im)^SHA-256:[ \\t]*([a-f0-9]{64})[ \\t]*$")
            .find(output)?.groupValues?.get(1) ?: return null
        val record = runCatching {
            CreatorTrustedAssetLibrary(projectAssetsRoot(projectId)).record(assetId)
        }.getOrNull() ?: return null
        if (record.rights != CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE ||
            record.licenseEvidence.isNullOrBlank() ||
            !record.sha256.equals(reportedSha, ignoreCase = true)
        ) return null
        val evidence = MessageDigest.getInstance("SHA-256")
            .digest("$projectId\\u0000$assetId\\u0000${record.sha256}\\u0000${record.licenseEvidence}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SkillExecutionProof(task.id, "creator-rights:$evidence", javaClass.name)
    }

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)
            ?.equals("APPROVE_ASSET", ignoreCase = true) == true

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> {
        if (!requiresOwnerApproval(task)) return execute(task)
        if (!ownerApproved) return Result.failure(
            IllegalStateException("Host owner approval is required before clearing an external asset for final export.")
        )
        return try {
            require(task.skillId == id) { "Task skill ID does not match external visual sourcing." }
            val projectId = workflowId(task.instruction)
            val assetId = field(ASSET_ID, task.instruction)
            val evidence = field(LICENSE_EVIDENCE, task.instruction)
            val root = projectAssetsRoot(projectId)
            val library = CreatorTrustedAssetLibrary(root)
            val record = library.record(assetId)
            require(record.rights == CreatorAssetRights.UNREVIEWED) {
                "Only an unreviewed external asset can be cleared by this action."
            }
            val stored = record.licenseEvidence.orEmpty()
            val licenceUrl = Regex("(?i)licence URL: (https://[^; ]+)").find(stored)
                ?.groupValues?.get(1)
            val pageUrl = Regex("(?i)Wikimedia Commons (?:video )?page: (https://[^ ]+)").find(record.sourceReference)
                ?.groupValues?.get(1)
            require(!licenceUrl.isNullOrBlank() && !pageUrl.isNullOrBlank() &&
                evidence.contains(licenceUrl) && evidence.contains(pageUrl)
            ) {
                "Owner evidence must explicitly identify the exact Commons page and provider licence URL stored for this asset."
            }
            require(evidence.length in 30..1_500) {
                "A concise owner licence review note of 30–1,500 characters is required."
            }
            val updated = library.setRights(
                assetId, CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE,
                "Owner-approved commercial derivative-use review: $evidence"
            )
            Result.success(
                "[EXACT EXTERNAL ASSET RIGHTS REVIEW RECORDED]\n" +
                    "Asset: ${updated.id}\nSHA-256: ${updated.sha256}\n" +
                    "Rights: ${updated.rights}\nEvidence: ${updated.licenseEvidence}"
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match external visual sourcing." }
        require(!requiresOwnerApproval(task)) {
            "APPROVE_ASSET must pass through the host owner-approval gate."
        }
        val projectId = workflowId(task.instruction)
        val query = field(QUERY, task.instruction)
        val limit = Regex("(?im)^MAX_RESULTS:[ \\t]*(\\d+)\\s*$")
            .find(task.instruction)?.groupValues?.get(1)?.toIntOrNull() ?: 5
        val root = projectAssetsRoot(projectId)
        val mediaType = Regex("(?im)^MEDIA_TYPE:[ \\t]*(IMAGE|VIDEO)[ \\t]*$")
            .find(task.instruction)?.groupValues?.get(1)?.uppercase() ?: "IMAGE"
        val imported = if (mediaType == "VIDEO") {
            source.searchAndImportVideos(query, root, limit.coerceIn(1, 10))
        } else {
            source.searchAndImport(query, projectId, root, limit.coerceIn(1, 10))
        }
        if (imported.isEmpty()) {
            Result.success("[NO LICENCE-COMPATIBLE COMMONS VISUALS FOUND]\nQuery: $query")
        } else {
            Result.success(buildString {
                appendLine("[EXTERNAL VISUAL ASSETS STAGED — OWNER REVIEW REQUIRED]")
                appendLine("Project: $projectId")
                appendLine("Provider: Wikimedia Commons")
                appendLine("Media type: $mediaType")
                appendLine("Query: $query")
                appendLine("Imported candidates: ${imported.size}")
                imported.forEachIndexed { index, item ->
                    appendLine()
                    appendLine("ASSET ${index + 1}")
                    appendLine("ID: ${item.asset.id}")
                    appendLine("SHA-256: ${item.asset.sha256}")
                    appendLine("Bytes: ${item.asset.byteCount}")
                    appendLine("Title: ${item.candidate.title}")
                    appendLine("Media MIME: ${item.candidate.mimeType}")
                    appendLine("Licence: ${item.candidate.license}")
                    appendLine("Licence URL: ${item.candidate.licenseUrl}")
                    appendLine("Artist: ${item.candidate.artist}")
                    appendLine("Credit: ${item.candidate.credit}")
                    appendLine("Source page: ${item.candidate.pageUrl}")
                    appendLine("Rights state: ${item.asset.rights}")
                    appendLine("Attribution/usage terms: ${item.candidate.usageTerms}")
                }
                appendLine()
                append("No asset was marked commercially cleared. Review each exact source/licence/attribution and use ACTION: APPROVE_ASSET with ASSET_ID and LICENSE_EVIDENCE through the host owner-approval gate before final export.")
            })
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun projectAssetsRoot(projectId: String): File {
        val projectRoot = projectsRootDirectory.canonicalFile
        val assets = File(projectRoot, "$projectId/assets").canonicalFile
        require(assets.toPath().startsWith(projectRoot.toPath()) && assets != projectRoot) {
            "External visual asset path escaped private Creator storage."
        }
        return assets
    }

    private fun workflowId(instruction: String): String =
        field(WORKFLOW_ID, instruction).also {
            require(it.matches(Regex("^[A-Za-z0-9._-]{4,64}$"))) { "Creator workflow ID is invalid." }
        }

    private fun field(pattern: Regex, input: String): String =
        pattern.find(input)?.groupValues?.get(1)?.trim()
            ?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("Missing required field: ${pattern.pattern}")

    private companion object {
        val WORKFLOW_ID = Regex("(?im)^WORKFLOW:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
        val QUERY = Regex("(?im)^QUERY:[ \\t]*(.{3,180})$")
        val ASSET_ID = Regex("(?im)^ASSET_ID:[ \\t]*([A-Za-z0-9_-]{1,64})$")
        val LICENSE_EVIDENCE = Regex("(?im)^LICENSE_EVIDENCE:[ \\t]*(.{30,1500})$")
        val ACTION = Regex("(?im)^ACTION:[ \\t]*([A-Z_]+)[ \\t]*$")
    }
}
