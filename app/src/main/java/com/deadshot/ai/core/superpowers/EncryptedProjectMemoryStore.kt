package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Encrypted, project-isolated memory index with bounded pagination. */
class EncryptedProjectMemoryStore(
    rootDirectory: File,
    private val protector: CreatorProjectDataProtector,
    private val maxNotesPerProject: Int = 2_000
) : ProjectMemoryStore {
    private val root = File(rootDirectory, "projects")
    init { require(maxNotesPerProject in 50..10_000); ensureDirectory(root) }

    @Synchronized
    override fun save(note: ProjectMemoryNote): ProjectMemoryNote {
        validateProjectId(note.projectId); validateNoteId(note.id)
        require(note.text.isNotBlank() && note.text.length <= MAX_NOTE_CHARS) { "Project memory note is empty or too large." }
        require(note.tags.size <= MAX_TAGS && note.tags.all { it.isNotBlank() && it.length <= 64 }) { "Project memory tags are invalid." }
        val directory = projectDirectory(note.projectId)
        ensureDirectory(directory)
        val destination = noteFile(note.projectId, note.id)
        if (destination.exists() && read(destination) == null) throw IOException("An existing memory note could not be authenticated; it was preserved.")
        if (!destination.exists() && listFiles(directory).size >= maxNotesPerProject) throw IOException("Project memory capacity reached; archive or delete old notes.")
        val normalized = note.copy(text = note.text.trim(), tags = note.tags.map { it.trim() }.toSet())
        val bytes = JSONObject().put("id", normalized.id).put("project_id", normalized.projectId)
            .put("text", normalized.text).put("tags", JSONArray(normalized.tags.toList()))
            .put("created_at", normalized.createdAtEpochMillis).toString().toByteArray(Charsets.UTF_8)
        atomicWrite(destination, protector.encrypt(bytes))
        return normalized
    }

    @Synchronized
    override fun search(projectId: String, query: String, tags: Set<String>, limit: Int, offset: Int): List<ProjectMemoryNote> {
        validateProjectId(projectId)
        require(limit in 1..100 && offset >= 0) { "Memory search page is invalid." }
        val directory = projectDirectory(projectId)
        if (!directory.isDirectory) return emptyList()
        val q = query.trim().lowercase()
        return listFiles(directory).mapNotNull(::read).filter { it.projectId == projectId }
            .filter { note ->
                (q.isBlank() || note.text.lowercase().contains(q) || note.tags.any { it.lowercase().contains(q) }) &&
                    (tags.isEmpty() || note.tags.containsAll(tags))
            }.sortedByDescending { it.createdAtEpochMillis }.drop(offset).take(limit)
    }

    @Synchronized
    override fun delete(projectId: String, noteId: String): Boolean {
        validateProjectId(projectId); validateNoteId(noteId)
        val file = noteFile(projectId, noteId)
        if (!file.exists()) return false
        if (read(file) == null) throw IOException("Memory note could not be authenticated; it was preserved.")
        return file.delete()
    }

    @Synchronized
    override fun contains(projectId: String, noteId: String): Boolean {
        validateProjectId(projectId)
        validateNoteId(noteId)
        return noteFile(projectId, noteId).isFile
    }

    private fun read(file: File): ProjectMemoryNote? = runCatching {
        if (!file.isFile || file.length() !in 1..MAX_ENCRYPTED_BYTES.toLong()) return null
        val json = JSONObject(String(protector.decrypt(file.readBytes()), Charsets.UTF_8))
        val tagArray = json.optJSONArray("tags") ?: JSONArray()
        val tags = buildSet { for (i in 0 until tagArray.length()) add(tagArray.getString(i)) }
        ProjectMemoryNote(json.getString("id"), json.getString("project_id"), json.getString("text"), tags, json.getLong("created_at"))
            .also {
                validateProjectId(it.projectId); validateNoteId(it.id)
                require(file.name == "${it.id}.memory" && file.parentFile?.name == it.projectId)
                require(it.text.length <= MAX_NOTE_CHARS && it.tags.size <= MAX_TAGS)
            }
    }.getOrNull()

    private fun projectDirectory(projectId: String): File { validateProjectId(projectId); return File(root, projectId) }
    private fun noteFile(projectId: String, noteId: String): File {
        validateProjectId(projectId); validateNoteId(noteId)
        return File(projectDirectory(projectId), "$noteId.memory")
    }
    private fun listFiles(directory: File): List<File> = directory.listFiles()?.filter { it.isFile && it.name.endsWith(".memory") }.orEmpty()
    private fun atomicWrite(destination: File, bytes: ByteArray) {
        val parent = destination.parentFile ?: throw IOException("Invalid memory storage path.")
        ensureDirectory(parent)
        val temporary = File.createTempFile(".${destination.name}.", ".tmp", parent)
        try {
            FileOutputStream(temporary).use { output -> output.write(bytes); output.flush(); output.fd.sync() }
            try { Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: Exception) { Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        } finally { if (temporary.exists()) temporary.delete() }
    }
    private fun ensureDirectory(directory: File) {
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create encrypted project-memory storage.")
        if (!directory.isDirectory) throw IOException("Project-memory path is not a directory.")
    }
    private fun validateProjectId(id: String) { require(id.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Project ID is invalid." } }
    private fun validateNoteId(id: String) { require(id.matches(Regex("[A-Za-z0-9._-]{4,96}"))) { "Memory note ID is invalid." } }
    private companion object {
        const val MAX_NOTE_CHARS = 12_000
        const val MAX_TAGS = 24
        const val MAX_ENCRYPTED_BYTES = 64_000
    }
}
