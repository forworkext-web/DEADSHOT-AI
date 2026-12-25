package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Deterministic project asset-rights auditor. It verifies stored bytes and provenance
 * records, but does not provide legal advice or infer a licence from a filename.
 */
class CreatorCopyrightLicensingAuditSkill(
    private val profile: ProfessionalSkillProfile,
    private val projectsRootDirectory: File
) : ApprovalAwareDeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() in
            setOf("APPROVE_ASSET_RIGHTS", "REJECT_ASSET_RIGHTS")

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (!requiresOwnerApproval(task)) return execute(task)
        if (!ownerApproved) return Result.failure(IllegalStateException(
            "Host owner approval is required for the exact asset ID and SHA-256 rights decision."
        ))
        return try {
            require(task.skillId == id) { "Task skill ID does not match the copyright/licensing auditor." }
        require(!requiresOwnerApproval(task)) {
            "Asset rights changes must pass through the host owner-approval gate."
        }
            require(task.instruction.length <= MAX_INPUT_CHARS) { "Asset rights approval request is too large." }
            val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("WORKFLOW is required.")
            val assetId = ASSET_ID.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("ASSET_ID is required.")
            val expectedHash = ASSET_SHA256.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("ASSET_SHA256 is required to bind owner review to exact bytes.")
            val evidence = LICENSE_EVIDENCE.find(task.instruction)?.groupValues?.get(1)?.trim()
                ?: throw IllegalArgumentException("LICENSE_EVIDENCE is required; never infer licence terms.")
            val library = CreatorTrustedAssetLibrary(File(projectsRootDirectory.canonicalFile, "$projectId/assets"))
            val record = library.record(assetId)
            require(record.sha256.equals(expectedHash, true)) {
                "Asset bytes changed after review; refresh the audit and review the new SHA-256."
            }
            require(record.sourceReference.isNotBlank()) { "Asset provenance URL/reference is missing." }
            val decision = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase()
            if (decision == "APPROVE_ASSET_RIGHTS") {
                library.setRights(assetId, CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE, evidence)
                Result.success(
                    "[OWNER ASSET RIGHTS DECISION RECORDED]\\nAsset: $assetId\\nSHA-256: ${record.sha256}\\nSource: ${record.sourceReference}\\nOwner-declared licence evidence: $evidence\\nThis is an owner declaration, not independent legal verification."
                )
            } else {
                library.setRights(assetId, CreatorAssetRights.REJECTED, "Owner rejected: $evidence")
                Result.success(
                    "[OWNER ASSET RIGHTS REJECTION RECORDED]\\nAsset: $assetId\\nSHA-256: ${record.sha256}\\nFinal export remains blocked for this asset."
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the copyright/licensing auditor." }
        require(task.instruction.length <= MAX_INPUT_CHARS) { "Asset audit request is too large." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Provide WORKFLOW: with the exact Creator project ID.")
        val root = projectsRootDirectory.canonicalFile
        val assetsRoot = File(root, "$projectId/assets").canonicalFile
        require(assetsRoot.toPath().startsWith(root.toPath()) && assetsRoot != root) {
            "Asset registry path escaped app-private Creator storage."
        }
        val library = CreatorTrustedAssetLibrary(assetsRoot)
        val records = library.listRecords()
        val assetDirectories = assetsRoot.listFiles().orEmpty().count {
            it.isDirectory && ASSET_ID_PATTERN.matches(it.name)
        }
        val invalidManifestCount = (assetDirectories - records.size).coerceAtLeast(0)
        val report = records.map { record ->
            val integrity = runCatching { library.resolve(record.id); true }.getOrDefault(false)
            val licenceEvidence = record.licenseEvidence.orEmpty()
            val cleared = integrity &&
                record.rights == CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE &&
                licenceEvidence.isNotBlank()
            AssetAuditLine(record, integrity, cleared)
        }
        val blockers = report.count { !it.cleared } + invalidManifestCount
        Result.success(buildString {
            appendLine("[DETERMINISTIC COPYRIGHT & ASSET-LICENCE AUDIT]")
            appendLine("Project: $projectId")
            appendLine("Assets discovered: ${records.size}")
            appendLine("Invalid/unreadable asset manifests: $invalidManifestCount")
            appendLine("Integrity verified: ${report.count { it.integrity }}")
            appendLine("Cleared for commercial use: ${report.count { it.cleared }}")
            appendLine("Release blockers: $blockers")
            report.forEach { item ->
                appendLine()
                appendLine("ASSET: ${item.record.id}")
                appendLine("MIME: ${item.record.mimeType}")
                appendLine("SHA-256: ${item.record.sha256}")
                appendLine("Bytes: ${item.record.byteCount}")
                appendLine("Integrity: ${if (item.integrity) "PASS" else "FAIL"}")
                appendLine("Rights state: ${item.record.rights}")
                appendLine("Commercial release: ${if (item.cleared) "CLEARED IN OWNER RIGHTS REGISTER" else "BLOCKED"}")
                appendLine("Source/provenance: ${item.record.sourceReference.take(1_000)}")
                appendLine("Licence evidence: ${item.record.licenseEvidence.orEmpty().take(1_000).ifBlank { "NOT RECORDED" }}")
            }
            appendLine()
            appendLine("Decision: ${if (blockers == 0) "NO UNREVIEWED/INVALID IMPORTED ASSET RECORDS" else "BLOCK FINAL RELEASE UNTIL EVERY USED ASSET IS HASH-VALID AND OWNER-CLEARED"}")
            report.filterNot { it.cleared }.forEach { item ->
                appendLine()
                appendLine("OWNER REVIEW COMMAND (only after checking the exact licence):")
                appendLine("ACTION: APPROVE_ASSET_RIGHTS")
                appendLine("WORKFLOW: $projectId")
                appendLine("ASSET_ID: ${item.record.id}")
                appendLine("ASSET_SHA256: ${item.record.sha256}")
                appendLine("LICENSE_EVIDENCE: [exact licence/attribution evidence]")
            }
            append("This is a deterministic registry/integrity audit, not a legal opinion. It cannot establish rights for assets that were never imported or whose licence terms require external legal interpretation.")
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private data class AssetAuditLine(
        val record: com.deadshot.ai.core.media.CreatorTrustedAssetRecord,
        val integrity: Boolean,
        val cleared: Boolean
    )

    private companion object {
        const val MAX_INPUT_CHARS = 1_000
        val WORKFLOW_ID = Regex("(?im)^WORKFLOW:[ \\t]*([A-Za-z0-9._-]{4,64})[ \\t]*$")
        val ACTION = Regex("(?im)^ACTION:[ \\t]*([A-Z_]+)[ \\t]*$")
        val ASSET_ID = Regex("(?im)^ASSET_ID:[ \\t]*([A-Za-z0-9_-]{1,64})[ \\t]*$")
        val ASSET_ID_PATTERN = Regex("^[A-Za-z0-9_-]{1,64}$")
        val ASSET_SHA256 = Regex("(?im)^ASSET_SHA256:[ \\t]*([a-f0-9]{64})[ \\t]*$")
        val LICENSE_EVIDENCE = Regex("(?im)^LICENSE_EVIDENCE:[ \\t]*(.{1,500})$")
    }
}
