package com.deadshot.ai.core.media

import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Encrypted persistence for editable scene/timeline data, separate from the text-only
 * Creator History record. Existing history continues to own archive and project status.
 */
class CreatorTimelineProjectStore(
    privateDirectory: File,
    private val protector: CreatorProjectDataProtector
) {
    private val projectsDirectory = File(privateDirectory, "creator-timelines")

    init {
        ensureDirectory(projectsDirectory)
    }

    @Synchronized
    fun save(project: CreatorTimelineProject): String {
        val json = CreatorTimelineProjectCodec.encode(project)
        val encrypted = protector.encrypt(json.toByteArray(Charsets.UTF_8))
        require(encrypted.size <= MAX_ENCRYPTED_BYTES) {
            "Encrypted timeline exceeds the project storage limit."
        }

        val directory = projectDirectory(project.id)
        ensureDirectory(directory)
        val current = File(directory, CURRENT_FILE)

        if (current.isFile) {
            val previous = readEncryptedProject(current, project.id)
            val previousJson = CreatorTimelineProjectCodec.encode(previous)
            if (previousJson != json) {
                val versionId = nextVersionId(project.id)
                atomicWrite(File(versionDirectory(project.id), "$versionId.dscp"), current.readBytes())
                pruneVersions(project.id)
            }
        }

        atomicWrite(current, encrypted)
        return jsonSha256(json)
    }

    @Synchronized
    fun load(projectId: String): CreatorTimelineProject? {
        val current = File(projectDirectory(projectId), CURRENT_FILE)
        if (!current.isFile) return null
        return readEncryptedProject(current, projectId)
    }

    /** Returns existing encrypted timeline project IDs, newest activity first. */
    @Synchronized
    fun listProjectIds(): List<String> =
        projectsDirectory.listFiles().orEmpty()
            .filter { it.isDirectory && File(it, CURRENT_FILE).isFile &&
                it.name.matches(Regex("[A-Za-z0-9._-]{4,64}")) }
            .sortedByDescending { File(it, CURRENT_FILE).lastModified() }
            .map { it.name }

    @Synchronized
    fun listVersions(projectId: String): List<String> {
        val directory = versionDirectory(projectId)
        return directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".dscp") }
            ?.sortedWith(compareByDescending<File> { versionTimestamp(it.name) }.thenByDescending { it.name })
            ?.map { it.name.removeSuffix(".dscp") }
            ?: emptyList()
    }

    @Synchronized
    fun restoreVersion(projectId: String, versionId: String): Boolean {
        require(versionId.matches(Regex("v-[0-9]{10,16}-[A-Za-z0-9]{8}"))) {
            "Timeline version ID is invalid."
        }
        val file = File(versionDirectory(projectId), "$versionId.dscp")
        if (!file.isFile) return false
        // Authenticate the historical snapshot before any mutation. A same-filesystem
        // rename then atomically consumes that snapshot while replacing the current file;
        // repeated undo therefore advances through history instead of toggling revisions.
        readEncryptedProject(file, projectId)
        val current = File(projectDirectory(projectId), CURRENT_FILE)
        try {
            Files.move(
                file.toPath(), current.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(file.toPath(), current.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return true
    }

    @Synchronized
    fun delete(projectId: String): Boolean {
        val directory = projectDirectory(projectId)
        if (!directory.exists()) return false
        if (!directory.deleteRecursively()) {
            throw IOException("Could not remove the timeline project and its version snapshots.")
        }
        return true
    }

    private fun readEncryptedProject(file: File, expectedId: String): CreatorTimelineProject {
        require(file.length() in 1..MAX_ENCRYPTED_BYTES.toLong()) {
            "Timeline project file is empty or exceeds its storage limit."
        }
        val plaintext = protector.decrypt(file.readBytes())
        val decoded = CreatorTimelineProjectCodec.decode(String(plaintext, Charsets.UTF_8))
        require(decoded.id == expectedId) { "Timeline project ID does not match its storage directory." }
        return decoded
    }

    private fun projectDirectory(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Timeline project ID is invalid." }
        return File(projectsDirectory, id)
    }

    private fun versionDirectory(id: String): File =
        File(projectDirectory(id), "versions").also(::ensureDirectory)

    private fun nextVersionId(projectId: String): String {
        val latestTimestamp = versionDirectory(projectId).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".dscp") }
            .maxOfOrNull { versionTimestamp(it.name) } ?: 0L
        val timestamp = maxOf(System.currentTimeMillis(), Math.addExact(latestTimestamp, 1L))
        return "v-$timestamp-${UUID.randomUUID().toString().take(8)}"
    }

    private fun versionTimestamp(fileName: String): Long =
        fileName.removeSuffix(".dscp").removePrefix("v-").substringBefore('-').toLongOrNull() ?: 0L

    private fun pruneVersions(projectId: String) {
        val files = versionDirectory(projectId).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".dscp") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(MAX_VERSIONS).forEach { old ->
            if (!old.delete()) throw IOException("Could not prune an old timeline snapshot.")
        }
    }

    private fun ensureDirectory(directory: File) {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create encrypted timeline storage.")
        }
        if (!directory.isDirectory) throw IOException("Timeline storage path is not a directory.")
    }

    private fun atomicWrite(destination: File, bytes: ByteArray) {
        ensureDirectory(destination.parentFile ?: throw IOException("Invalid timeline storage path."))
        val parent = destination.parentFile!!
        val temp = File.createTempFile(".${destination.name}.", ".tmp", parent)
        try {
            FileOutputStream(temp).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(temp.toPath(), destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun jsonSha256(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val CURRENT_FILE = "current.dscp"
        const val MAX_VERSIONS = 8
        const val MAX_ENCRYPTED_BYTES = CreatorTimelineProjectCodec.MAX_JSON_CHARS + 128
    }
}
