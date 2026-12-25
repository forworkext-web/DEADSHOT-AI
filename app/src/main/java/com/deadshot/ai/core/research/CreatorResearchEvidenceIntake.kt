package com.deadshot.ai.core.research

import com.deadshot.ai.core.media.CreatorResearchEvidence
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import org.json.JSONObject
import java.security.MessageDigest

data class CreatorEvidenceIntakeResult(
    val records: List<CreatorResearchEvidence>,
    val rejectedClaims: Int
)

/** Converts proposed claims into PENDING multi-source evidence only. */
class CreatorResearchEvidenceIntake(
    private val ledger: CreatorResearchEvidenceLedger
) {
    fun savePending(report: PublicResearchReport, payload: JSONObject): CreatorEvidenceIntakeResult {
        val claims = payload.optJSONArray("claims") ?: return CreatorEvidenceIntakeResult(emptyList(), 0)
        val saved = mutableListOf<CreatorResearchEvidence>()
        var rejected = 0
        val limit = minOf(claims.length(), MAX_CLAIMS)
        for (index in 0 until limit) {
            val item = claims.optJSONObject(index)
            if (item == null) {
                rejected++
                continue
            }
            val claimText = item.optString("claimText").trim()
            if (claimText.length !in 1..MAX_CLAIM_CHARS) {
                rejected++
                continue
            }
            val claimId = "clm_" + sha256(
                claimText.lowercase().replace(Regex("\\s+"), " ").trim()
            ).take(24)
            val sourceArray = item.optJSONArray("sources")
            val entries = if (sourceArray != null) {
                (0 until minOf(sourceArray.length(), MAX_SOURCES_PER_CLAIM)).mapNotNull { sourceOffset ->
                    sourceArray.optJSONObject(sourceOffset)?.let { source ->
                        val direction = source.optString("direction", "SUPPORTS").trim().uppercase()
                        if (direction !in setOf("SUPPORTS", "CONTRADICTS")) {
                            rejected++
                            null
                        } else {
                            Triple(
                                source.opt("sourceIndex"),
                                source.optString("supportingExcerpt").trim(),
                                direction == "SUPPORTS"
                            )
                        }
                    }
                }.also {
                    if (sourceArray.length() > MAX_SOURCES_PER_CLAIM) {
                        rejected += sourceArray.length() - MAX_SOURCES_PER_CLAIM
                    }
                }
            } else {
                listOf(Triple(item.opt("sourceIndex"), item.optString("supportingExcerpt").trim(), true))
            }
            if (entries.isEmpty()) {
                rejected++
                continue
            }
            var savedForClaim = 0
            entries.forEach { (sourceIndexValue, excerpt, supportsClaim) ->
                val sourceIndex = (sourceIndexValue as? Number)?.toInt() ?: -1
                if (excerpt.length !in MIN_EXCERPT_CHARS..MAX_EXCERPT_CHARS ||
                    sourceIndex !in 1..report.sources.size
                ) {
                    rejected++
                    return@forEach
                }
                val source = report.sources[sourceIndex - 1]
                if (source.title.isBlank() || source.url.isBlank() ||
                    source.abstractText.isBlank() || !source.abstractText.contains(excerpt)
                ) {
                    rejected++
                    return@forEach
                }
                val record = runCatching {
                    ledger.savePending(
                        claimId = claimId,
                        claimText = claimText,
                        sourceTitle = source.title,
                        sourceUrl = source.url,
                        excerpt = excerpt,
                        publishedDate = source.year.takeIf { it.isNotBlank() },
                        supportsClaim = supportsClaim
                    )
                }.getOrNull()
                if (record == null) rejected++ else {
                    saved += record
                    savedForClaim++
                }
            }
            if (savedForClaim == 0) rejected++
        }
        rejected += (claims.length() - limit).coerceAtLeast(0)
        return CreatorEvidenceIntakeResult(saved.distinctBy { it.evidenceRecordId }, rejected)
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_CLAIMS = 32
        const val MAX_SOURCES_PER_CLAIM = 8
        const val MAX_CLAIM_CHARS = 4_000
        const val MIN_EXCERPT_CHARS = 25
        const val MAX_EXCERPT_CHARS = 700
    }
}
