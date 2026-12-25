package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorDeliveryPackageRequest
import com.deadshot.ai.core.media.CreatorDeliveryPackager
import com.deadshot.ai.core.media.CreatorIndependentMediaQa
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CreatorDeliveryPackagingRequest(
    val documentaryProjectId: String,
    val documentarySha256: String,
    val shortProjectIds: List<String>,
    val shortSha256: List<String>,
    val metadataRelativePath: String,
    val thumbnailRelativePaths: List<String>
)

/** Strict parser separated for unit testing; paths are relative to app-private Creator storage. */
internal fun parseCreatorDeliveryPackagingRequest(instruction: String): CreatorDeliveryPackagingRequest {
    require(instruction.isNotBlank() && instruction.length <= 8_000) {
        "Delivery package request is empty or too large."
    }
    fun field(name: String): String =
        Regex("(?im)^${Regex.escape(name)}:[ \\t]*(.{1,1500})$")
            .find(instruction)?.groupValues?.get(1)?.trim()
            ?: throw IllegalArgumentException("Missing $name.")
    val idPattern = Regex("^[A-Za-z0-9._-]{4,64}$")
    val shaPattern = Regex("^[a-fA-F0-9]{64}$")
    val documentaryId = field("DOCUMENTARY_PROJECT_ID")
    val documentarySha = field("DOCUMENTARY_SHA256")
    require(idPattern.matches(documentaryId)) { "Documentary project ID is invalid." }
    require(shaPattern.matches(documentarySha)) { "Documentary SHA-256 must be exact." }

    val shortIds = (1..3).map { field("SHORT_${it}_PROJECT_ID") }
    val shortHashes = (1..3).map { field("SHORT_${it}_SHA256") }
    require(shortIds.all { idPattern.matches(it) } && shortIds.distinct().size == 3) {
        "Three distinct valid Short project IDs are required."
    }
    require(shortHashes.all { shaPattern.matches(it) }) { "Each Short must have an exact SHA-256." }
    require((listOf(documentaryId) + shortIds).distinct().size == 4) {
        "The documentary and each Short must have separate project IDs."
    }

    val metadataPath = field("METADATA_PATH")
    require(metadataPath.equals("AUTO", true) ||
        (safeRelativeCreatorPath(metadataPath) && metadataPath.endsWith(".txt", true))) {
        "METADATA_PATH must be AUTO or a safe relative TXT path."
    }
    val autoThumbnails = Regex("(?im)^THUMBNAILS:[ \\t]*AUTO[ \\t]*$").containsMatchIn(instruction)
    val thumbnails = if (autoThumbnails) {
        (1..3).map { index -> "$documentaryId/generated/thumbnails/thumbnail-${index.toString().padStart(2, '0')}.png" }
    } else {
        (1..5).mapNotNull { index ->
            Regex("(?im)^THUMBNAIL_${index}_PATH:[ \\t]*(.{1,1500})$")
                .find(instruction)?.groupValues?.get(1)?.trim()
        }
    }
    require(thumbnails.size == 3 || thumbnails.size == 5) {
        "Provide THUMBNAILS: AUTO for the documentary's three generated thumbnails, or exactly three/five THUMBNAIL_n_PATH values."
    }
    require(thumbnails.all {
        safeRelativeCreatorPath(it) &&
            it.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp")
    }) { "Thumbnail paths must be safe relative PNG/JPG/WebP files." }
    require(thumbnails.distinct().size == thumbnails.size) { "Thumbnail paths must be unique." }

    return CreatorDeliveryPackagingRequest(
        documentaryId, documentarySha.lowercase(),
        shortIds, shortHashes.map { it.lowercase() },
        metadataPath, thumbnails
    )
}

private fun safeRelativeCreatorPath(path: String): Boolean =
    path.length in 1..1_500 &&
        !path.startsWith("/") &&
        !path.contains('\\') &&
        !path.split('/').any { it.isBlank() || it == "." || it == ".." } &&
        path.matches(Regex("^[A-Za-z0-9._/-]+$"))

/**
 * Qwen-callable final delivery ZIP builder. It accepts only exact final-export
 * artifacts already persisted by independent QA and owner approval.
 */
class CreatorDeliveryPackagingSkill(
    private val profile: ProfessionalSkillProfile,
    private val projectsRootDirectory: File,
    private val previewArtifactStore: CreatorPreviewArtifactStore,
    private val packager: CreatorDeliveryPackager = CreatorDeliveryPackager(),
    private val independentQa: CreatorIndependentMediaQa = CreatorIndependentMediaQa()
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the Creator delivery packager." }
        val request = parseCreatorDeliveryPackagingRequest(task.instruction)
        val root = projectsRootDirectory.canonicalFile
        require(root.isDirectory) { "Private Creator project storage is unavailable." }

        fun privateFile(relativePath: String, label: String): File {
            require(safeRelativeCreatorPath(relativePath)) { "$label path is unsafe." }
            val candidate = File(root, relativePath).canonicalFile
            require(candidate.toPath().startsWith(root.toPath()) && candidate != root &&
                candidate.isFile && candidate.canRead()
            ) { "$label must be a readable file inside app-private Creator storage." }
            return candidate
        }

        fun finalVideo(projectId: String, expectedSha: String, label: String): File {
            val artifact = previewArtifactStore.listFinalExports(projectId)
                .singleOrNull { it.sha256.equals(expectedSha, ignoreCase = true) }
                ?: throw IllegalStateException(
                    "$label is not an exact persisted final-export artifact for project $projectId. " +
                        "Render, independently QA, owner-approve and save the final export first."
                )
            val file = artifact.file.canonicalFile
            val receipt = if (file.toPath().startsWith(root.toPath()) && file.isFile) {
                independentQa.inspectStandalone(file)
            } else null
            require(receipt != null && receipt.passed && receipt.issues.isEmpty() &&
                receipt.sha256.equals(expectedSha, true)
            ) { "$label failed final artifact path or independent MP4 QA verification." }
            return file
        }

        val documentary = finalVideo(
            request.documentaryProjectId, request.documentarySha256, "Documentary"
        )
        val shorts = request.shortProjectIds.zip(request.shortSha256).mapIndexed { index, pair ->
            finalVideo(pair.first, pair.second, "Short ${index + 1}")
        }
        val destinationDirectory = File(root, "deliveries/${request.documentaryProjectId}").canonicalFile
        require(destinationDirectory.toPath().startsWith(root.toPath())) {
            "Delivery output directory escaped private Creator storage."
        }
        if (!destinationDirectory.exists() && !destinationDirectory.mkdirs()) {
            throw IllegalStateException("Could not create private delivery output directory.")
        }
        val metadata = if (request.metadataRelativePath.equals("AUTO", true)) {
            composeMetadata(root, request, destinationDirectory)
        } else {
            privateFile(request.metadataRelativePath, "Metadata TXT").readText(Charsets.UTF_8)
        }
        require(metadata.length in 1..200_000) {
            "Metadata TXT is empty or exceeds 200,000 characters."
        }
        val thumbnails = request.thumbnailRelativePaths.mapIndexed { index, path ->
            privateFile(path, "Thumbnail ${index + 1}")
        }
        val receipts = (listOf(documentary) + shorts).map { independentQa.inspectStandalone(it) }
        require(receipts.all { it.passed && it.issues.isEmpty() }) {
            "At least one final video failed standalone independent MP4 QA."
        }

        val destination = File(destinationDirectory, "deadshot-final-delivery.zip")
        val packageReceipt = withContext(Dispatchers.IO) {
            packager.packageFinal(
                CreatorDeliveryPackageRequest(
                    finalDocumentary = documentary,
                    shorts = shorts,
                    metadataText = metadata,
                    thumbnailOptions = thumbnails,
                    videoQaReceipts = receipts
                ),
                destination
            )
        }
        Result.success(
            buildString {
                appendLine("[FINAL CREATOR DELIVERY ZIP GENERATED]")
                appendLine("Documentary project: ${request.documentaryProjectId}")
                appendLine("Documentary SHA-256: ${request.documentarySha256}")
                appendLine("Independently verified Shorts: 3")
                request.shortProjectIds.zip(request.shortSha256).forEachIndexed { index, pair ->
                    appendLine("Short ${index + 1}: ${pair.first} · ${pair.second}")
                }
                appendLine("Thumbnail options: ${thumbnails.size}")
                appendLine("Metadata: main documentary + 3 Shorts + references")
                appendLine("Archive: ${packageReceipt.archive.absolutePath}")
                appendLine("Archive bytes: ${packageReceipt.byteCount}")
                appendLine("Archive SHA-256: ${packageReceipt.sha256}")
                appendLine("Entries:")
                packageReceipt.entryNames.forEach { appendLine("- $it") }
                append("This packages already-approved artifacts only. It does not upload or publish to YouTube.")
            }
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun composeMetadata(
        root: File,
        request: CreatorDeliveryPackagingRequest,
        destinationDirectory: File
    ): String {
        val projectIds = listOf(request.documentaryProjectId) + request.shortProjectIds
        val sections = projectIds.mapIndexed { index, projectId ->
            val file = File(root, "$projectId/generated/delivery/Creator-Metadata.txt").canonicalFile
            require(file.toPath().startsWith(root.toPath()) && file.isFile && file.canRead()) {
                "Generated metadata for ${if (index == 0) "the documentary" else "Short $index"} is missing."
            }
            val content = file.readText(Charsets.UTF_8)
            require(content.isNotBlank() && content.length <= 20_000) {
                "Generated metadata for project $projectId is empty or oversized."
            }
            (if (index == 0) "MAIN DOCUMENTARY" else "SHORT $index") to content
        }
        val evidence = projectIds.flatMap { projectId ->
            CreatorResearchEvidenceLedger(File(root, projectId)).listRecords()
        }.distinctBy { it.sourceUrl to it.sourceTitle }
        val assetRecords = projectIds.flatMap { projectId ->
            CreatorTrustedAssetLibrary(File(root, "$projectId/assets")).listRecords()
        }.distinctBy { it.id to it.sha256 }
        val metadata = buildString {
            sections.forEach { (heading, content) ->
                appendLine("===== $heading =====")
                appendLine(content)
                appendLine()
            }
            appendLine("===== REFERENCES =====")
            if (evidence.isEmpty()) {
                appendLine("No research evidence records were stored for these projects. Claims remain unverified; no sources are asserted.")
            } else {
                evidence.forEachIndexed { index, record ->
                    appendLine("[${index + 1}] ${record.sourceTitle}")
                    appendLine("URL: ${record.sourceUrl}")
                    appendLine("Published: ${record.publishedDate ?: "not supplied"}")
                    appendLine("Review: ${record.status} · supports claim: ${record.supportsClaim}")
                    appendLine("Claim: ${record.claimText.take(500)}")
                    appendLine()
                }
            }
            appendLine("Evidence status is preserved exactly as stored. PENDING, NEEDS_MORE_SOURCES or REJECTED records are not represented as verified facts.")
            appendLine()
            appendLine("===== ASSET PROVENANCE, ATTRIBUTION AND RIGHTS =====")
            if (assetRecords.isEmpty()) {
                appendLine("No imported visual/audio assets were recorded in the project asset registries.")
            } else {
                assetRecords.forEachIndexed { index, asset ->
                    appendLine("ASSET ${index + 1}: ${asset.id}")
                    appendLine("SHA-256: ${asset.sha256}")
                    appendLine("Source: ${asset.sourceReference}")
                    appendLine("Rights state: ${asset.rights}")
                    appendLine("Licence/attribution evidence: ${asset.licenseEvidence.orEmpty().ifBlank { "NOT RECORDED" }}")
                    appendLine()
                }
            }
            appendLine("Rights states are owner-declared registry records, not legal opinions. UNREVIEWED or REJECTED assets remain release blockers.")
        }
        require(metadata.length <= 200_000) { "Composed metadata/references exceeded the delivery size limit." }
        val output = File(destinationDirectory, "metadata-and-references.txt")
        val temporary = File.createTempFile(".delivery-metadata-", ".part", destinationDirectory)
        try {
            temporary.writeText(metadata, Charsets.UTF_8)
            if (!temporary.renameTo(output)) {
                java.nio.file.Files.move(
                    temporary.toPath(), output.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            temporary.delete()
        }
        return metadata
    }
}
