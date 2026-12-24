package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import java.io.File

/**
 * Verifies claims only against an explicit owner-reviewed record in the single
 * host-selected project. Pending/model-proposed evidence is never trusted.
 *
 * Each evidence item must exactly match the ledger's claim ID, source title,
 * HTTPS URL and supporting excerpt. This prevents model-supplied source labels
 * or excerpts from being treated as independently reviewed evidence.
 */
class CreatorLedgerClaimEvidenceVerifier(
    private val projectDirectory: () -> File?
) : ClaimEvidenceVerifier {
    override fun verifies(evidence: ClaimEvidence): Boolean = runCatching {
        val directory = projectDirectory() ?: return false
        val record = CreatorResearchEvidenceLedger(directory).load(evidence.claimId)
        record.status == CreatorClaimReviewStatus.VERIFIED &&
            !record.reviewedBy.isNullOrBlank() &&
            record.reviewedAtEpochMillis != null &&
            record.reviewedAtEpochMillis > 0L &&
            evidence.sourceId == record.sourceTitle &&
            evidence.reference == record.sourceUrl &&
            evidence.supportsClaim &&
            evidence.excerpt == record.supportingExcerpt
    }.getOrDefault(false)
}
