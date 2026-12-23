package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorAssetRights
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Deterministic provenance/integrity audit for imported creator assets.
 * It validates file hashes and reports recorded rights evidence; it does not
 * interpret licence law or self-certify commercial permission.
 */
class CreatorAssetProvenanceAuditSkill(
    private val library: CreatorTrustedAssetLibrary
) : RuntimeSkillAdapter {
    override val id = "copyright_licensing_auditor"
    override val displayName = "Copyright & Asset Provenance Auditor"
    override val implementationKind = SkillImplementationKind.ASSET_PROVENANCE_AUDIT
    override val isProductionAdapter = true

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match asset provenance auditor." }
        require(task.instruction.trim() == """{"operation":"audit_asset_library"}""") {
            "Use the exact read-only audit_asset_library command."
        }
        val records = library.listRecords()
        val entries = JSONArray()
        var integrityFailures = 0
        var unreviewed = 0
        var rejected = 0
        var clearedWithReference = 0
        for (record in records) {
            val integrity = runCatching { library.resolve(record.id); true }.getOrDefault(false)
            if (!integrity) integrityFailures++
            when (record.rights) {
                CreatorAssetRights.UNREVIEWED -> unreviewed++
                CreatorAssetRights.REJECTED -> rejected++
                CreatorAssetRights.CLEARED_FOR_COMMERCIAL_USE ->
                    if (!record.licenseEvidence.isNullOrBlank()) clearedWithReference++
            }
            entries.put(JSONObject()
                .put("asset_id", record.id)
                .put("mime_type", record.mimeType)
                .put("sha256", record.sha256)
                .put("byte_count", record.byteCount)
                .put("source_reference", record.sourceReference)
                .put("integrity_valid", integrity)
                .put("recorded_rights_status", record.rights.name)
                .put("recorded_license_reference", record.licenseEvidence ?: JSONObject.NULL)
                .put("rights_interpretation", "Recorded metadata only; not independent legal licence verification."))
        }
        val blockers = JSONArray()
        if (integrityFailures > 0) blockers.put("One or more asset files are missing or fail SHA-256 verification.")
        if (unreviewed > 0) blockers.put("$unreviewed asset(s) have unreviewed rights.")
        if (rejected > 0) blockers.put("$rejected asset(s) are marked rejected.")
        val report = JSONObject()
            .put("report_type", "asset_provenance_integrity_audit")
            .put("schema_version", 1)
            .put("asset_count", records.size)
            .put("integrity_failures", integrityFailures)
            .put("unreviewed_rights_count", unreviewed)
            .put("rejected_rights_count", rejected)
            .put("owner_recorded_commercial_clearance_count", clearedWithReference)
            .put("release_blocked", integrityFailures > 0 || unreviewed > 0 || rejected > 0)
            .put("blockers", blockers)
            .put("assets", entries)
            .put("limitations", JSONArray(listOf(
                "SHA-256 proves byte integrity, not copyright ownership.",
                "A licence reference is owner-recorded metadata and is not independently checked against the issuer.",
                "Commercial-use decisions require human review of the actual licence terms, territory, duration, attribution and modification rights."
            )))
        Result.success("[ASSET PROVENANCE & INTEGRITY AUDIT]\n" + report.toString())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
