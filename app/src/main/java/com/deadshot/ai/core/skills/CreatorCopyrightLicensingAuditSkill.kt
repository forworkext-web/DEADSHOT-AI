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
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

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
        val report = records.map { record ->
            val integrity = runCatching { library.resolve(record.id); true }.getOrDefault(false)
            val licenceEvidence = record.licenseEvidence.orEmpty()
            val cleared = integrity &&
                record.rights == CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE &&
                licenceEvidence.isNotBlank()
            AssetAuditLine(record, integrity, cleared)
        }
        val blockers = report.filterNot { it.cleared }
        Result.success(buildString {
            appendLine("[DETERMINISTIC COPYRIGHT & ASSET-LICENCE AUDIT]")
            appendLine("Project: $projectId")
            appendLine("Assets discovered: ${records.size}")
            appendLine("Integrity verified: ${report.count { it.integrity }}")
            appendLine("Cleared for commercial use: ${report.count { it.cleared }}")
            appendLine("Release blockers: ${blockers.size}")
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
            appendLine("Decision: ${if (blockers.isEmpty() && records.isNotEmpty()) "ASSET REGISTER HAS NO UNREVIEWED/INVALID RECORDS" else "BLOCK FINAL RELEASE UNTIL EVERY USED ASSET IS HASH-VALID AND OWNER-CLEARED"}")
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
    }
}
