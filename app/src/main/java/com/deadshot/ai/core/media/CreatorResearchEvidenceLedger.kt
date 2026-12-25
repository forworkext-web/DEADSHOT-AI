package com.deadshot.ai.core.media

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Properties

enum class CreatorClaimReviewStatus { PENDING, VERIFIED, REJECTED, NEEDS_MORE_SOURCES }

data class CreatorResearchEvidence(
    val claimId: String,
    val claimText: String,
    val sourceTitle: String,
    val sourceUrl: String,
    val supportingExcerpt: String,
    val publishedDate: String?,
    val reviewedBy: String?,
    val reviewedAtEpochMillis: Long?,
    val status: CreatorClaimReviewStatus,
    val evidenceRecordId: String = claimId,
    val supportsClaim: Boolean = true
)

/**
 * Durable multi-source per-project evidence ledger. Several source records
 * share one claimId but have distinct evidenceRecordIds. Timeline trust needs
 * two distinct verified source hosts, all records resolved, and no verified
 * contradictory evidence.
 */
class CreatorResearchEvidenceLedger(private val projectDirectory: File) {
    private val root = File(projectDirectory, "research-evidence")

    @Synchronized
    fun savePending(
        claimId: String,
        claimText: String,
        sourceTitle: String,
        sourceUrl: String,
        excerpt: String,
        publishedDate: String? = null,
        supportsClaim: Boolean = true
    ): CreatorResearchEvidence {
        validateId(claimId)
        val normalizedClaim = claimText.trim()
        val normalizedTitle = sourceTitle.trim()
        val normalizedUrl = sourceUrl.trim()
        val normalizedExcerpt = excerpt.trim()
        val normalizedDate = publishedDate?.trim()?.takeIf { it.isNotBlank() }
        require(normalizedClaim.length in 1..4_000) { "Claim text must contain 1–4,000 characters." }
        require(normalizedTitle.length in 1..500) { "Source title must contain 1–500 characters." }
        require(isSafeHttpsSource(normalizedUrl)) {
            "Evidence source must be a valid HTTPS URL with a hostname and no embedded credentials."
        }
        require(normalizedExcerpt.length in 1..10_000) { "A source excerpt of at most 10,000 characters is required." }
        require(normalizedDate == null || normalizedDate.length <= 32) { "Published date is too long." }

        val existingForClaim = listRecords().filter { it.claimId == claimId }
        require(existingForClaim.all { it.claimText == normalizedClaim }) {
            "A claim ID cannot be reused for different claim text; create a new claim ID."
        }
        val sameRecord = existingForClaim.firstOrNull {
            it.sourceTitle == normalizedTitle &&
                it.sourceUrl == normalizedUrl &&
                it.supportingExcerpt == normalizedExcerpt &&
                it.publishedDate == normalizedDate &&
                it.supportsClaim == supportsClaim
        }
        if (sameRecord != null) return sameRecord

        val recordId = "ev_" + sha256(
            "$claimId\n$normalizedClaim\n$normalizedTitle\n$normalizedUrl\n$normalizedExcerpt\n${normalizedDate.orEmpty()}\n$supportsClaim"
        ).take(32)
        val record = CreatorResearchEvidence(
            claimId = claimId,
            claimText = normalizedClaim,
            sourceTitle = normalizedTitle,
            sourceUrl = normalizedUrl,
            supportingExcerpt = normalizedExcerpt,
            publishedDate = normalizedDate,
            reviewedBy = null,
            reviewedAtEpochMillis = null,
            status = CreatorClaimReviewStatus.PENDING,
            evidenceRecordId = recordId,
            supportsClaim = supportsClaim
        )
        write(record)
        return record
    }

    @Synchronized
    fun review(
        evidenceRecordId: String,
        status: CreatorClaimReviewStatus,
        reviewer: String,
        reviewedAtEpochMillis: Long,
        supportsClaim: Boolean? = null
    ): CreatorResearchEvidence {
        validateId(evidenceRecordId)
        require(status != CreatorClaimReviewStatus.PENDING) { "Review must choose a terminal decision." }
        require(reviewer.isNotBlank() && reviewedAtEpochMillis > 0L) {
            "Reviewer identity and review time are required."
        }
        val existing = load(evidenceRecordId)
        val updated = existing.copy(
            reviewedBy = reviewer.trim(),
            reviewedAtEpochMillis = reviewedAtEpochMillis,
            status = status,
            supportsClaim = supportsClaim ?: existing.supportsClaim
        )
        write(updated)
        return updated
    }

    @Synchronized
    fun load(evidenceRecordId: String): CreatorResearchEvidence {
        validateId(evidenceRecordId)
        val direct = File(root, "$evidenceRecordId.properties")
        if (direct.isFile) return readRecord(direct)
        val matches = listRecords().filter { it.claimId == evidenceRecordId }
        require(matches.isNotEmpty()) { "Research evidence record does not exist." }
        require(matches.size == 1) {
            "This claim has multiple source records. Review or load one exact evidenceRecordId."
        }
        return matches.single()
    }

    /**
     * Copies the exact source project's evidence records into a derived video project.
     * The source documentary ledger remains authoritative; a later copy propagates owner
     * review decisions without changing claim IDs or evidence-record IDs.
     */
    fun copyRecordsTo(destination: CreatorResearchEvidenceLedger): Int {
        require(root.canonicalFile != destination.root.canonicalFile) {
            "Research evidence cannot be copied into the same project ledger."
        }
        return destination.replaceRecords(listRecords())
    }

    @Synchronized
    private fun replaceRecords(records: List<CreatorResearchEvidence>): Int {
        require(records.size <= MAX_IMPORTED_RECORDS) { "Research evidence import exceeds the supported record count." }
        val parent = root.parentFile ?: throw IllegalStateException("Research ledger parent directory is missing.")
        require(parent.isDirectory || parent.mkdirs()) { "Could not create research ledger parent directory." }
        val token = java.util.UUID.randomUUID().toString()
        val stagedDirectory = File(parent, ".${root.name}.sync-$token")
        require(stagedDirectory.mkdirs()) { "Could not create staged research ledger." }
        val marker = File(root, SYNC_MARKER)
        try {
            val stagedLedger = CreatorResearchEvidenceLedger(stagedDirectory)
            stagedLedger.importRecords(records)
            val stagedRecordsDirectory = File(stagedDirectory, "research-evidence")
            require(stagedRecordsDirectory.isDirectory) {
                "Staged research evidence ledger was not created."
            }
            require(root.isDirectory || root.mkdirs()) { "Could not create destination research ledger." }
            require(marker.exists() || marker.createNewFile()) {
                "Could not mark research ledger synchronization in progress."
            }
            val expectedNames = records.map { "${it.evidenceRecordId}.properties" }.toSet()
            stagedRecordsDirectory.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".properties") }
                ?.forEach { staged ->
                    val target = File(root, staged.name)
                    try {
                        java.nio.file.Files.move(
                            staged.toPath(),
                            target.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE
                        )
                    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                        java.nio.file.Files.move(
                            staged.toPath(), target.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING
                        )
                    }
                }
            root.listFiles()
                ?.filter { file ->
                    file.isFile && file.extension == "properties" &&
                        file.name !in expectedNames && isEvidencePropertiesFile(file)
                }
                ?.forEach { stale ->
                    require(stale.delete()) { "Could not remove stale derived evidence record ${stale.name}." }
                }
            require(marker.delete()) { "Could not finalize the research ledger synchronization marker." }
            return records.size
        } finally {
            stagedDirectory.deleteRecursively()
        }
    }

    @Synchronized
    fun importRecords(records: List<CreatorResearchEvidence>): Int {
        require(records.size <= MAX_IMPORTED_RECORDS) { "Research evidence import exceeds the supported record count." }
        require(records.groupBy { it.claimId }.values.all { group -> group.map { it.claimText }.distinct().size == 1 }) {
            "Imported evidence reuses a claim ID for conflicting claim text."
        }
        var imported = 0
        records.forEach { record ->
            validateId(record.claimId)
            validateId(record.evidenceRecordId)
            require(record.claimText.length in 1..4_000 && record.sourceTitle.length in 1..500)
            require(isSafeHttpsSource(record.sourceUrl))
            require(record.supportingExcerpt.length in 1..10_000)
            require(record.publishedDate == null || record.publishedDate.length <= 32)
            if (record.status == CreatorClaimReviewStatus.PENDING) {
                require(record.reviewedBy.isNullOrBlank() && record.reviewedAtEpochMillis == null) {
                    "Pending evidence cannot carry a completed owner-review receipt."
                }
            } else {
                require(!record.reviewedBy.isNullOrBlank() &&
                    record.reviewedAtEpochMillis != null &&
                    record.reviewedAtEpochMillis in 1L..System.currentTimeMillis()
                ) { "Reviewed evidence must carry its exact reviewer and review timestamp." }
            }
            val existing = listRecords().firstOrNull { it.evidenceRecordId == record.evidenceRecordId }
            if (existing != null) {
                val sameEvidence = existing.claimId == record.claimId &&
                    existing.claimText == record.claimText &&
                    existing.sourceTitle == record.sourceTitle &&
                    existing.sourceUrl == record.sourceUrl &&
                    existing.supportingExcerpt == record.supportingExcerpt &&
                    existing.publishedDate == record.publishedDate
                require(sameEvidence) {
                    "An evidence-record ID already exists with different source content."
                }
                if (existing != record) {
                    write(record)
                    imported++
                }
            } else {
                write(record)
                imported++
            }
        }
        return imported
    }

    @Synchronized
    fun timelineTrustContext(assetLibrary: CreatorTrustedAssetLibrary): CreatorTimelineTrustContext =
        CreatorTimelineTrustContext(
            commerciallyClearedAssetIds = assetLibrary.commerciallyClearedAssetIds(),
            verifiedClaimIds = verifiedClaimIds()
        )

    @Synchronized
    fun listRecords(): List<CreatorResearchEvidence> {
        check(!File(root, SYNC_MARKER).exists()) {
            "Research evidence synchronization is incomplete; retry the source-ledger sync before using claims."
        }
        if (!root.isDirectory) return emptyList()
        return root.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".properties") }
            .sortedBy { it.name }
            .map(::readRecord)
    }

    @Synchronized
    fun verifiedClaimIds(): Set<String> =
        listRecords().groupBy { it.claimId }
            .filterValues { records ->
                val unresolved = records.any {
                    it.status == CreatorClaimReviewStatus.PENDING ||
                        it.status == CreatorClaimReviewStatus.NEEDS_MORE_SOURCES
                }
                val verifiedRecords = records.filter { it.status == CreatorClaimReviewStatus.VERIFIED }
                val invalidVerified = verifiedRecords.any {
                    it.reviewedBy.isNullOrBlank() ||
                        it.reviewedAtEpochMillis == null ||
                        it.reviewedAtEpochMillis <= 0L ||
                        !isSafeHttpsSource(it.sourceUrl) ||
                        it.supportingExcerpt.isBlank()
                }
                val contradicted = verifiedRecords.any { !it.supportsClaim }
                val supportingHosts = verifiedRecords.filter { it.supportsClaim && !it.reviewedBy.isNullOrBlank() &&
                    it.reviewedAtEpochMillis != null && it.reviewedAtEpochMillis > 0L &&
                    isSafeHttpsSource(it.sourceUrl) && it.supportingExcerpt.isNotBlank()
                }.mapNotNull { sourceHost(it.sourceUrl) }.distinct()
                !unresolved && !invalidVerified && !contradicted &&
                    supportingHosts.size >= MIN_INDEPENDENT_SOURCE_HOSTS
            }.keys

    private fun readRecord(file: File): CreatorResearchEvidence {
        val fileId = file.name.removeSuffix(".properties")
        validateId(fileId)
        val p = Properties().apply { FileInputStream(file).use { load(it) } }
        val recordId = p.getProperty("evidenceRecordId").ifEmptyNull() ?: fileId
        require(recordId == fileId) { "Evidence record ID does not match its stored filename." }
        val claimId = p.required("claimId")
        validateId(claimId)
        val supportsClaimValue = p.getProperty("supportsClaim")
        val supportsClaim = if (supportsClaimValue == null) {
            true // Backward compatibility for records written before evidence polarity existed.
        } else {
            supportsClaimValue.toBooleanStrictOrNull()
                ?: error("Evidence field 'supportsClaim' must be true or false.")
        }
        return CreatorResearchEvidence(
            claimId = claimId,
            claimText = p.required("claimText"),
            sourceTitle = p.required("sourceTitle"),
            sourceUrl = p.required("sourceUrl"),
            supportingExcerpt = p.required("supportingExcerpt"),
            publishedDate = p.getProperty("publishedDate").ifEmptyNull(),
            reviewedBy = p.getProperty("reviewedBy").ifEmptyNull(),
            reviewedAtEpochMillis = p.getProperty("reviewedAtEpochMillis")?.toLongOrNull(),
            status = CreatorClaimReviewStatus.valueOf(p.required("status")),
            evidenceRecordId = recordId,
            supportsClaim = supportsClaim
        )
    }

    private fun isEvidencePropertiesFile(file: File): Boolean = runCatching {
        val properties = java.util.Properties()
        file.inputStream().use { properties.load(it) }
        properties.getProperty("evidenceRecordId") != null
    }.getOrDefault(false)

    private fun write(record: CreatorResearchEvidence) {
        validateId(record.claimId)
        validateId(record.evidenceRecordId)
        require(root.exists() || root.mkdirs()) { "Could not create research evidence directory." }
        val p = Properties().apply {
            setProperty("claimId", record.claimId)
            setProperty("claimText", record.claimText)
            setProperty("sourceTitle", record.sourceTitle)
            setProperty("sourceUrl", record.sourceUrl)
            setProperty("supportingExcerpt", record.supportingExcerpt)
            setProperty("publishedDate", record.publishedDate.orEmpty())
            setProperty("reviewedBy", record.reviewedBy.orEmpty())
            setProperty("reviewedAtEpochMillis", record.reviewedAtEpochMillis?.toString().orEmpty())
            setProperty("status", record.status.name)
            setProperty("evidenceRecordId", record.evidenceRecordId)
            setProperty("supportsClaim", record.supportsClaim.toString())
        }
        val temp = File.createTempFile(".evidence-", ".part", root)
        try {
            FileOutputStream(temp).use { p.store(it, "DEADSHOT multi-source research evidence"); it.fd.sync() }
            val target = File(root, "${record.evidenceRecordId}.properties")
            try {
                java.nio.file.Files.move(
                    temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: Exception) {
                java.nio.file.Files.move(
                    temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            temp.delete()
        }
    }

    private fun sourceHost(raw: String): String? = EvidenceSourceHost.fromUrl(raw)

    private fun isSafeHttpsSource(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        val host = uri.host
        uri.scheme.equals("https", ignoreCase = true) &&
            !host.isNullOrBlank() &&
            uri.userInfo == null &&
            host.length <= 253 &&
            raw.length <= 2_048
    }.getOrDefault(false)

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun validateId(id: String) {
        require(ID.matches(id)) { "Evidence record ID must be a safe 1-96 character identifier." }
    }

    private fun Properties.required(key: String): String =
        getProperty(key)?.takeIf { it.isNotBlank() } ?: error("Evidence field '$key' is missing.")

    private fun String?.ifEmptyNull(): String? = this?.ifBlank { null }

    private companion object {
        const val MIN_INDEPENDENT_SOURCE_HOSTS = 2
        const val MAX_IMPORTED_RECORDS = 512
        const val SYNC_MARKER = ".evidence-sync-in-progress"
        val ID = Regex("^[A-Za-z0-9_-]{1,96}$")
    }
}
