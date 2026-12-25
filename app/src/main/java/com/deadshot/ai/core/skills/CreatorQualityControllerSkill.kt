package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorIndependentMediaQa
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorProceduralSoundscapeRights
import com.deadshot.ai.core.workflow.CreatorDeliveryInput
import com.deadshot.ai.core.workflow.CreatorDeliveryPackager
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Real file-level Creator QA and delivery boundary.
 *
 * Audit reopens/probes the immutable final MP4 receipt and each of the three
 * expected Short MP4s. Packaging runs only if all media, metadata and three
 * thumbnail files exist and independently pass the strict delivery packager.
 * Missing assets are reported as blockers; no placeholder media is generated.
 */
class CreatorQualityControllerSkill(
    private val projectsRootDirectory: File,
    private val previewArtifacts: CreatorPreviewArtifactStore,
    private val projectHistory: CreatorProjectHistoryStore,
    private val independentQa: CreatorIndependentMediaQa = CreatorIndependentMediaQa(),
    private val deliveryPackager: CreatorDeliveryPackager = CreatorDeliveryPackager()
) : DeadshotSkill {
    override val id: String = "documentary_quality_controller"
    override val displayName: String = "Independent Documentary QA & Delivery Gate"
    override val actionKind: ActionKind = ActionKind.CREATE_LOCAL_DRAFT

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Documentary QA." }
        require(task.instruction.length <= MAX_INSTRUCTION_CHARS) { "Documentary QA task exceeds the safe size limit." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("WORKFLOW project ID is required.")
        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() ?: "AUDIT"
        val projectDirectory = File(projectsRootDirectory, projectId).canonicalFile
        require(projectDirectory.parentFile == projectsRootDirectory.canonicalFile) {
            "Creator project path escapes private storage."
        }
        val projectRecord = projectHistory.get(projectId)
            ?: throw IllegalArgumentException("Encrypted Creator project record is missing.")
        val isSingleShortProject = projectRecord.format.contains("short", ignoreCase = true)

        val blockers = mutableListOf<String>()
        val passed = mutableListOf<String>()
        try {
            CreatorProceduralSoundscapeRights.requireOwnerReviewed(projectsRootDirectory, projectId)
                ?.let { passed += it }
        } catch (rightsError: Exception) {
            blockers += rightsError.message ?: "Generated procedural sound rights review failed."
        }
        val primaryFinal = previewArtifacts.listFinalExports(projectId).firstOrNull()?.file
        if (primaryFinal == null) {
            blockers += if (isSingleShortProject) {
                "An owner-approved final Short MP4 with an authenticated QA receipt is missing."
            } else {
                "Final documentary MP4 with an authenticated independent-QA receipt is missing."
            }
        } else {
            val receipt = independentQa.inspectStandalone(primaryFinal)
            if (receipt.passed) {
                passed += if (isSingleShortProject) {
                    "Final Short MP4 reopened and passed independent container/codec/dimension/audio checks."
                } else {
                    "Final documentary MP4 reopened and passed independent container/codec/dimension/audio checks."
                }
            } else blockers += "Final video failed independent media QA: " + receipt.issues.joinToString { it.code }
        }

        val deliveryDirectory = File(projectDirectory, "generated/delivery")
        val shortsDirectory = File(projectDirectory, "generated/shorts").canonicalFile
        require(shortsDirectory.path.startsWith(projectDirectory.path + File.separator)) {
            "Shorts directory escapes the Creator project."
        }
        val shorts = (1..REQUIRED_SHORTS).map { index ->
            File(shortsDirectory, "short-${index.toString().padStart(2, '0')}.mp4")
        }
        val thumbnailsDirectory = File(projectDirectory, "generated/thumbnails")
        val thumbnails = (1..3).map { index ->
            File(thumbnailsDirectory, "thumbnail-${index.toString().padStart(2, '0')}.png")
        }

        if (isSingleShortProject) {
            passed += "Single-Short project was classified from encrypted project history."
        } else {
            shorts.forEachIndexed { index, file ->
                if (!file.isFile || !file.canRead() || file.length() <= MIN_MEDIA_BYTES) {
                    blockers += "Short ${index + 1}/3 is missing at the required project output path."
                } else {
                    val receipt = independentQa.inspectStandalone(file)
                    if (receipt.passed) passed += "Short ${index + 1}/3 independently passed H.264/AAC/2K/audio checks (SHA-256 ${receipt.sha256})."
                    else blockers += "Short ${index + 1}/3 failed independent media QA: " + receipt.issues.joinToString { it.code }
                }
            }

            val metadata = File(deliveryDirectory, "Creator-Metadata.txt")
            if (metadata.isFile && metadata.canRead() && metadata.length() in 1..MAX_METADATA_BYTES) {
                passed += "Metadata TXT exists and is bounded."
            } else blockers += "Creator-Metadata.txt is missing or invalid."

            thumbnails.forEachIndexed { index, file ->
                if (isPng(file)) passed += "Thumbnail ${index + 1}/3 exists and has a PNG signature."
                else blockers += "Thumbnail ${index + 1}/3 is missing or is not a valid PNG signature."
            }
        }

        val report = buildString {
            appendLine("DEADSHOT INDEPENDENT DOCUMENTARY QA")
            appendLine("Project: $projectId")
            appendLine("Passed checks: ${passed.size}")
            passed.forEach { appendLine("PASS · $it") }
            appendLine("Blockers: ${blockers.size}")
            blockers.forEach { appendLine("BLOCKED · $it") }
            appendLine()
            append("Status: ${if (blockers.isEmpty()) "PASS" else "BLOCKED"}")
        }
        writeReport(File(deliveryDirectory, "documentary-qa-report.txt"), report)
        require(blockers.isEmpty()) { report }

        if (action == "PACKAGE") {
            require(!isSingleShortProject) {
                "A single-Short project is audited here, but only a complete documentary project can produce the multi-asset delivery ZIP."
            }
            val metadata = File(deliveryDirectory, "Creator-Metadata.txt")
            val output = File(deliveryDirectory, "DEADSHOT-Delivery.zip")
            val result = deliveryPackager.packageDelivery(
                CreatorDeliveryInput(
                    finalDocumentary = requireNotNull(primaryFinal),
                    shorts = shorts,
                    metadataText = metadata,
                    thumbnails = thumbnails
                ),
                output
            )
            Result.success(
                report + "\n\n[REAL DELIVERY ZIP GENERATED]\n" +
                    "Output: ${result.archive.absolutePath}\n" +
                    "Bytes: ${result.archiveSizeBytes}\n" +
                    "SHA-256: ${result.archiveSha256}\n" +
                    "Entries: ${result.entryNames.joinToString(", ")}"
            )
        } else {
            Result.success(report)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun isPng(file: File): Boolean {
        if (!file.isFile || !file.canRead() || file.length() <= 8L || file.length() > MAX_IMAGE_BYTES) return false
        val expected = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(expected.size)
                input.read(header) == header.size && header.contentEquals(expected)
            }
        }.getOrDefault(false)
    }

    private fun writeReport(destination: File, report: String) {
        val parent = destination.parentFile ?: throw IllegalStateException("QA report directory is missing.")
        if (!parent.exists() && !parent.mkdirs()) throw IllegalStateException("Could not create the QA report directory.")
        val temp = File.createTempFile(".documentary-qa-", ".part", parent)
        try {
            FileOutputStream(temp).use { output ->
                output.write((report + "\n").toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (destination.exists() && !destination.delete()) throw IllegalStateException("Could not replace the previous QA report.")
            if (!temp.renameTo(destination)) throw IllegalStateException("Could not commit the QA report.")
        } finally {
            temp.delete()
        }
    }

    private companion object {
        const val REQUIRED_SHORTS = 3
        const val MIN_MEDIA_BYTES = 1_024L
        const val MAX_METADATA_BYTES = 1_048_576L
        const val MAX_IMAGE_BYTES = 16L * 1024L * 1024L
        const val MAX_INSTRUCTION_CHARS = 8_000
        val WORKFLOW_ID = Regex("(?m)^WORKFLOW: ([A-Za-z0-9._-]{4,64})$")
        val ACTION = Regex("(?im)^ACTION: (AUDIT|PACKAGE)$")
    }
}
