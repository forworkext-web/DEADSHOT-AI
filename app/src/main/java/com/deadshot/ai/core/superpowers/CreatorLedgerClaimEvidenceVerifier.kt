package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.media.CreatorClaimReviewStatus
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import java.io.File
import java.net.URI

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
                isSafeHttpsSource(record.sourceUrl) &&
                record.supportingExcerpt == evidence.excerpt &&
                record.supportsClaim == evidence.supportsClaim
        }
    }.getOrDefault(false)

    private fun isSafeHttpsSource(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo == null &&
            raw.length <= 2_048
    }.getOrDefault(false)
}
