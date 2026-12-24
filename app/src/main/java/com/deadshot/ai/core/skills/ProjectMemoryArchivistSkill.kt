package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Real encrypted project-history adapter.
 *
 * It supports read-only project inventory/details/version history and reversible
 * version restoration. Archive/delete/permanent deletion remain in the owner UI
 * and lifecycle manager; the model tool bridge is deliberately not authorized
 * to perform destructive project mutations.
 */
class ProjectMemoryArchivistSkill(
    private val history: CreatorProjectHistoryStore,
    private val projectsRootDirectory: File
) : DeadshotSkill {
    override val id: String = "project_memory_archivist"
    override val displayName: String = "Project Memory & Version Archivist"
    override val actionKind: ActionKind = ActionKind.READ_LOCAL_FILE

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the Project Archivist." }
        require(task.instruction.isNotBlank() && task.instruction.length <= MAX_INSTRUCTION_CHARS) {
            "Project Archivist instruction is empty or exceeds the safe limit."
        }

        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase()
            ?: "LIST"
        val projectId = PROJECT_ID.find(task.instruction)?.groupValues?.get(1)
            ?: WORKFLOW_ID.find(task.instruction)?.groupValues?.get(1)
        val includeArchived = INCLUDE_ARCHIVED.find(task.instruction)?.groupValues?.get(1)?.toBooleanStrictOrNull() ?: false
        val includeDeleted = INCLUDE_DELETED.find(task.instruction)?.groupValues?.get(1)?.toBooleanStrictOrNull() ?: false

        val output = when (action) {
            "LIST" -> {
                val query = QUERY.find(task.instruction)?.groupValues?.get(1)?.trim()?.take(120).orEmpty()
                val entries = history.list(
                    includeArchived = includeArchived,
                    includeDeleted = includeDeleted
                ).filter { query.isBlank() ||
                    it.title.contains(query, ignoreCase = true) ||
                    it.topic.contains(query, ignoreCase = true) ||
                    it.format.contains(query, ignoreCase = true)
                }.take(MAX_RESULTS)
                buildString {
                    appendLine("ENCRYPTED CREATOR PROJECT HISTORY")
                    appendLine("Projects returned: ${entries.size}")
                    entries.forEach { project ->
                        appendLine(
                            "${project.id} | ${project.status} | archived=${project.archived} | " +
                                "deleted=${project.deletedAtEpochMs != null} | ${project.title.take(120)}"
                        )
                        appendLine("Topic: ${project.topic.take(180)}")
                        appendLine("Updated: ${project.updatedAtEpochMs}")
                    }
                    appendLine()
                    append("Only encrypted project text/checkpoints are listed here; this does not imply media files exist.")
                }
            }
            "GET" -> {
                val id = requireNotNull(projectId) { "PROJECT_ID is required for ACTION: GET." }
                val project = history.get(id) ?: throw IllegalArgumentException("Project not found or unreadable.")
                buildString {
                    appendLine("ENCRYPTED PROJECT RECORD")
                    appendLine("ID: ${project.id}")
                    appendLine("Title: ${project.title}")
                    appendLine("Format: ${project.format}")
                    appendLine("Topic: ${project.topic}")
                    appendLine("Status: ${project.status}")
                    appendLine("Archived: ${project.archived}")
                    appendLine("Deleted: ${project.deletedAtEpochMs != null}")
                    appendLine("Created: ${project.createdAtEpochMs}")
                    appendLine("Updated: ${project.updatedAtEpochMs}")
                    appendLine("Workflow checkpoint: ${if (project.workflowStateJson.isNullOrBlank()) "not present" else "present"}")
                    appendLine("Saved text characters: ${project.content.length}")
                    appendLine()
                    append(project.content.take(MAX_CONTENT_CHARS))
                }
            }
            "VERSIONS" -> {
                val id = requireNotNull(projectId) { "PROJECT_ID is required for ACTION: VERSIONS." }
                val versions = history.versionHistory(id).take(MAX_RESULTS)
                buildString {
                    appendLine("PROJECT VERSION HISTORY · $id")
                    appendLine("Versions returned: ${versions.size}")
                    versions.forEach { version ->
                        appendLine("${version.id} | ${version.createdAtEpochMs} | ${version.snapshot.status} | ${version.snapshot.title.take(100)}")
                    }
                }
            }
            "MANIFEST" -> {
                val id = requireNotNull(projectId) { "PROJECT_ID or WORKFLOW is required for ACTION: MANIFEST." }
                val project = history.get(id) ?: throw IllegalArgumentException("Project not found or unreadable.")
                val versions = history.versionHistory(id)
                val contentDigest = sha256(project.content.toByteArray(Charsets.UTF_8))
                val manifest = buildString {
                    appendLine("DEADSHOT CREATOR PROJECT MEMORY MANIFEST")
                    appendLine("SCHEMA: 1")
                    appendLine("PROJECT_ID: \${project.id}")
                    appendLine("TITLE: \${project.title}")
                    appendLine("FORMAT: \${project.format}")
                    appendLine("TOPIC: \${project.topic}")
                    appendLine("STATUS: \${project.status}")
                    appendLine("ARCHIVED: \${project.archived}")
                    appendLine("SOFT_DELETED: \${project.deletedAtEpochMs != null}")
                    appendLine("CREATED_AT_EPOCH_MS: \${project.createdAtEpochMs}")
                    appendLine("UPDATED_AT_EPOCH_MS: \${project.updatedAtEpochMs}")
                    appendLine("CONTENT_CHARACTERS: \${project.content.length}")
                    appendLine("CONTENT_SHA256: $contentDigest")
                    appendLine("WORKFLOW_CHECKPOINT_PRESENT: \${!project.workflowStateJson.isNullOrBlank()}")
                    appendLine("VERSION_COUNT: \${versions.size}")
                    versions.forEach { version ->
                        appendLine("VERSION: \${version.id} | \${version.createdAtEpochMs} | \${version.snapshot.status}")
                    }
                    appendLine()
                    appendLine("This manifest indexes encrypted text history only. It does not claim media files are present or archived.")
                }
                val projectDirectory = File(projectsRootDirectory, id).canonicalFile
                require(projectDirectory.parentFile == projectsRootDirectory.canonicalFile) {
                    "Project manifest path escapes private storage."
                }
                val delivery = File(projectDirectory, "generated/delivery")
                if (!delivery.exists() && !delivery.mkdirs()) {
                    throw IllegalStateException("Could not create the project manifest output directory.")
                }
                val destination = File(delivery, "Project-Memory-Manifest.txt")
                val temporary = File.createTempFile(".project-manifest-", ".part", delivery)
                try {
                    FileOutputStream(temporary).use { output ->
                        output.write(manifest.toByteArray(Charsets.UTF_8))
                        output.fd.sync()
                    }
                    if (destination.exists() && !destination.delete()) {
                        throw IllegalStateException("Could not replace the previous project manifest.")
                    }
                    if (!temporary.renameTo(destination)) {
                        throw IllegalStateException("Could not commit the project manifest.")
                    }
                } finally {
                    temporary.delete()
                }
                "REAL PROJECT MEMORY MANIFEST GENERATED: \${destination.absolutePath} | \${destination.length()} bytes | SHA-256 \${sha256(destination.readBytes())} | \${versions.size} prior versions."
            }
            "RESTORE_VERSION" -> {
                val id = requireNotNull(projectId) { "PROJECT_ID is required for ACTION: RESTORE_VERSION." }
                val versionId = VERSION_ID.find(task.instruction)?.groupValues?.get(1)
                    ?: throw IllegalArgumentException("VERSION_ID is required for ACTION: RESTORE_VERSION.")
                require(VERSION_ID_VALUE.matches(versionId)) { "Version ID is invalid." }
                val restored = history.restoreVersion(id, versionId)
                require(restored) { "Project or requested version was not found." }
                "RESTORED VERSION AS A NEW RECOVERABLE PROJECT VERSION · Project $id · Version $versionId. The previous current state was retained in version history."
            }
            "ARCHIVE", "DELETE", "PERMANENT_DELETE", "RESTORE" ->
                throw IllegalArgumentException(
                    "This Master Brain tool is read-only for project lifecycle changes. Use the owner-controlled History UI for archive, restore, soft delete or permanent delete."
                )
            else -> throw IllegalArgumentException("Unsupported Project Archivist action: $action.")
        }

        Result.success(output)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String =
        sha256(file.readBytes())

    private companion object {
        const val MAX_INSTRUCTION_CHARS = 8_000
        const val MAX_RESULTS = 40
        const val MAX_CONTENT_CHARS = 4_000
        val ACTION = Regex("(?im)^ACTION:\\s*(LIST|GET|VERSIONS|RESTORE_VERSION|ARCHIVE|DELETE|PERMANENT_DELETE|RESTORE)\\s*$")
        val PROJECT_ID = Regex("(?im)^PROJECT_ID:\\s*([A-Za-z0-9._-]{4,64})\\s*$")
        val WORKFLOW_ID = Regex("(?m)^WORKFLOW: ([A-Za-z0-9._-]{4,64})$")
        val VERSION_ID = Regex("(?im)^VERSION_ID:\\s*([A-Za-z0-9._-]{4,100})\\s*$")
        val VERSION_ID_VALUE = Regex("^[A-Za-z0-9._-]{4,100}$")
        val QUERY = Regex("(?im)^QUERY:\\s*(.{1,120})$")
        val INCLUDE_ARCHIVED = Regex("(?im)^INCLUDE_ARCHIVED:\\s*(true|false)\\s*$")
        val INCLUDE_DELETED = Regex("(?im)^INCLUDE_DELETED:\\s*(true|false)\\s*$")
    }
}
