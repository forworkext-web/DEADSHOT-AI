package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorIndependentMediaQa
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorProceduralSoundscapeRights
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Independent final-media quality controller.
 *
 * It can audit one saved project or the exact documentary + three Short final-export
 * hashes. It never creates archives; the separate-file delivery packager is a distinct
 * downstream engine and repeats its own independent checks before copying artifacts.
 */
class CreatorQualityControllerSkill(
    private val projectsRootDirectory: File,
    private val previewArtifacts: CreatorPreviewArtifactStore,
    private val projectHistory: CreatorProjectHistoryStore,
    private val independentQa: CreatorIndependentMediaQa = CreatorIndependentMediaQa()
) : DeadshotSkill, CreatorFourVideoQualityGate {
    override val id: String = "documentary_quality_controller"
    override val displayName: String = "Independent Documentary QA & Delivery Gate"
    override val actionKind: ActionKind = ActionKind.CREATE_LOCAL_DRAFT

    override suspend fun auditFourVideos(
        documentaryProjectId: String,
        documentarySha256: String,
        shorts: List<Pair<String, String>>
    ): Result<String> {
        require(shorts.size == 3) { "Four-video QA requires exactly three Short project/hash pairs." }
        val instruction = buildString {
            appendLine("WORKFLOW: $documentaryProjectId")
            appendLine("ACTION: AUDIT")
            appendLine("DOCUMENTARY_SHA256: $documentarySha256")
            shorts.forEachIndexed { index, (projectId, sha) ->
                appendLine("SHORT_${index + 1}_PROJECT_ID: $projectId")
                appendLine("SHORT_${index + 1}_SHA256: $sha")
            }
        }
        return execute(BrainTask(
            id = "four-video-qa.$documentaryProjectId",
            instruction = instruction,
            skillId = id,
            actionKind = ActionKind.CREATE_LOCAL_DRAFT
        ))
    }

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Documentary QA." }
        require(task.instruction.length <= MAX_INSTRUCTION_CHARS) { "Documentary QA task exceeds the safe size limit." }
        val projectId = WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("WORKFLOW project ID is required.")
        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() ?: "AUDIT"
        require(action == "AUDIT") {
            "ZIP packaging is retired. Use the registered separate-file Creator Delivery Packager."
        }
        val projectDirectory = File(projectsRootDirectory, projectId).canonicalFile
        require(projectDirectory.parentFile == projectsRootDirectory.canonicalFile) {
            "Creator project path escapes private storage."
        }
        val projectRecord = projectHistory.get(projectId)
            ?: throw IllegalArgumentException("Encrypted Creator project record is missing.")
        val shortIds = (1..3).mapNotNull { index ->
            SHORT_PROJECT(task.instruction, index)?.groupValues?.get(1)
        }
        val shortHashes = (1..3).mapNotNull { index ->
            SHORT_HASH(task.instruction, index)?.groupValues?.get(1)
        }
        require((shortIds.isEmpty() && shortHashes.isEmpty()) ||
            (shortIds.size == 3 && shortHashes.size == 3 && shortIds.distinct().size == 3)) {
            "Four-video QA requires all three distinct Short project IDs and exact SHA-256 values."
        }
        val isFourVideoAudit = shortIds.size == 3
        val isSingleShortProject = projectRecord.format.contains("short", ignoreCase = true)
        val blockers = mutableListOf<String>()
        val passed = mutableListOf<String>()

        fun auditFinal(projectIdToAudit: String, expectedSha: String?, label: String) {
            try {
                CreatorProceduralSoundscapeRights.requireOwnerReviewed(projectsRootDirectory, projectIdToAudit)
                    ?.let { passed += "$label · $it" }
            } catch (rightsError: Exception) {
                blockers += "$label rights review: ${rightsError.message ?: "pending owner review"}"
            }
            val artifact = previewArtifacts.listFinalExports(projectIdToAudit)
                .firstOrNull { expectedSha == null || it.sha256.equals(expectedSha, true) }
            if (artifact == null) {
                blockers += when (label) {
                    "Final documentary" -> "Final documentary MP4 with an authenticated independent-QA receipt is missing."
                    "Final Short" -> "An owner-approved final Short MP4 with an authenticated QA receipt is missing."
                    else -> "$label final MP4 or exact SHA-256 export receipt is missing."
                }
                return
            }
            val receipt = independentQa.inspectStandalone(artifact.file)
            if (receipt.passed && receipt.issues.isEmpty() &&
                (expectedSha == null || receipt.sha256.equals(expectedSha, true))
            ) {
                passed += "$label reopened and passed independent MP4/container/codec/dimension/audio checks (SHA-256 ${receipt.sha256})."
            } else {
                blockers += "$label failed independent media QA: " + receipt.issues.joinToString { it.code }
            }
        }

        if (isFourVideoAudit) {
            val documentarySha = DOCUMENTARY_HASH.find(task.instruction)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("DOCUMENTARY_SHA256 is required for four-video QA.")
            val projects = listOf(projectId to documentarySha) + shortIds.zip(shortHashes)
            require(projects.map { it.first }.distinct().size == 4) {
                "The documentary and all Shorts must use four distinct project IDs."
            }
            projects.forEachIndexed { index, (id, sha) ->
                auditFinal(id, sha, if (index == 0) "Documentary" else "Short $index")
            }
            val thumbnailsDirectory = File(projectDirectory, "generated/thumbnails")
            (1..3).forEach { index ->
                val file = File(thumbnailsDirectory, "thumbnail-${index.toString().padStart(2, '0')}.png")
                if (isPng(file)) passed += "Documentary thumbnail $index/3 exists and has a valid PNG signature."
                else blockers += "Documentary thumbnail $index/3 is missing or has an invalid PNG signature."
            }
        } else {
            auditFinal(projectId, null, if (isSingleShortProject) "Final Short" else "Final documentary")
            if (!isSingleShortProject) {
                val shortsDirectory = File(projectDirectory, "generated/shorts").canonicalFile
                require(shortsDirectory.path.startsWith(projectDirectory.path + File.separator)) {
                    "Shorts directory escapes the Creator project."
                }
                (1..REQUIRED_SHORTS).forEach { index ->
                    val file = File(shortsDirectory, "short-${index.toString().padStart(2, '0')}.mp4")
                    if (!file.isFile || !file.canRead() || file.length() <= MIN_MEDIA_BYTES) {
                        blockers += "Short $index/3 is missing at the required project output path."
                    } else {
                        val receipt = independentQa.inspectStandalone(file)
                        if (receipt.passed && receipt.issues.isEmpty()) {
                            passed += "Short $index/3 independently passed MP4 QA (SHA-256 ${receipt.sha256})."
                        } else blockers += "Short $index/3 failed independent media QA: " + receipt.issues.joinToString { it.code }
                    }
                }
            } else {
                passed += "Single-Short project was classified from encrypted project history."
            }
        }

        val report = buildString {
            appendLine("DEADSHOT INDEPENDENT MEDIA QA")
            appendLine("Documentary project: $projectId")
            if (isFourVideoAudit) appendLine("Scope: one documentary + three independently stored Shorts.")
            appendLine("Passed checks: ${passed.size}")
            passed.forEach { appendLine("PASS · $it") }
            appendLine("Blockers: ${blockers.size}")
            blockers.forEach { appendLine("BLOCKED · $it") }
            appendLine()
            append("Status: ${if (blockers.isEmpty()) "PASS" else "BLOCKED"}")
        }
        writeReport(File(projectDirectory, "generated/delivery/documentary-qa-report.txt"), report)
        require(blockers.isEmpty()) { report }
        Result.success(report)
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
        const val MAX_IMAGE_BYTES = 16L * 1024L * 1024L
        const val MAX_INSTRUCTION_CHARS = 8_000
        val WORKFLOW_ID = Regex("(?m)^WORKFLOW: ([A-Za-z0-9._-]{4,64})$")
        val ACTION = Regex("(?im)^ACTION: (AUDIT|PACKAGE)$")
        val DOCUMENTARY_HASH = Regex("(?im)^DOCUMENTARY_SHA256: ([a-f0-9]{64})$")
        fun SHORT_PROJECT(instruction: String, index: Int) =
            Regex("(?im)^SHORT_${index}_PROJECT_ID: ([A-Za-z0-9._-]{4,64})$").find(instruction)
        fun SHORT_HASH(instruction: String, index: Int) =
            Regex("(?im)^SHORT_${index}_SHA256: ([a-f0-9]{64})$").find(instruction)
    }
}
