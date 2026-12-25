package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import java.io.File

/** Verifies one exact owner-reviewed source record, whether it supports or contradicts a claim. */
class CreatorLedgerClaimEvidenceVerifier(
    private val projectDirectory: () -> File?
) : ClaimEvidenceVerifier {
    override fun verifies(evidence: ClaimEvidence): Boolean = runCatching {
        val directory: File = projectDirectory() ?: return false
        CreatorResearchEvidenceLedger(directory).listRecords().any { record ->
            record.claimId == evidence.claimId &&
                record.status == CreatorClaimReviewStatus.VERIFIED &&
                !record.reviewedBy.isNullOrBlank() &&
                record.reviewedAtEpochMillis != null &&
                record.reviewedAtEpochMillis > 0L &&
                record.sourceTitle == evidence.sourceId &&
                record.sourceUrl == evidence.reference &&
                record.supportingExcerpt == evidence.excerpt &&
                record.supportsClaim == evidence.supportsClaim
        }
    }.getOrDefault(false)
}
