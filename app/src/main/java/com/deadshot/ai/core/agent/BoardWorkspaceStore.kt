package com.deadshot.ai.core.agent

import android.content.Context
import android.util.AtomicFile
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

data class BoardWorkspaceVersion(
    val id: String,
    val board: String,
    val workspaceId: String,
    val artifactName: String,
    val version: Int,
    val content: String,
    val sha256: String,
    val createdAtEpochMs: Long,
    val taskId: String?
)

/**
 * Versioned, app-private Board workspace. Snapshots are AES-GCM encrypted and
 * atomically replaced; hashes are calculated from the unencrypted artifact bytes.
 */
class BoardWorkspaceStore(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.filesDir, "deadshot-board-workspace.enc"))
    private val protector = AndroidKeystoreCreatorProjectDataProtector("deadshot.board.workspace.aes.v1")

    @Synchronized
    fun save(
        board: String,
        workspaceId: String,
        artifactName: String,
        content: String,
        taskId: String? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): BoardWorkspaceVersion {
        require(board in setOf("NORMAL", "DARK")) { "Unknown Board workspace." }
        require(workspaceId.isNotBlank() && workspaceId.length <= 96) { "Workspace ID is invalid." }
        require(artifactName.isNotBlank() && artifactName.length <= 96) { "Artifact name is invalid." }
        val bounded = content.trim().take(MAX_ARTIFACT_CHARS)
        require(bounded.isNotBlank()) { "Workspace artifact cannot be empty." }
        val database = readDatabase()
        val versions = database.getJSONArray(KEY_VERSIONS)
        val matching = decodeAll(versions).filter {
            it.board == board && it.workspaceId == workspaceId && it.artifactName == artifactName
        }
        val record = BoardWorkspaceVersion(
            id = UUID.randomUUID().toString(),
            board = board,
            workspaceId = workspaceId,
            artifactName = artifactName,
            version = (matching.maxOfOrNull { it.version } ?: 0) + 1,
            content = bounded,
            sha256 = sha256(bounded.toByteArray(StandardCharsets.UTF_8)),
            createdAtEpochMs = nowEpochMs,
            taskId = taskId?.takeIf { it.isNotBlank() }?.take(96)
        )
        versions.put(encode(record))
        trim(versions)
        writeDatabase(database)
        return record
    }

    @Synchronized
    fun versions(board: String, workspaceId: String, artifactName: String): List<BoardWorkspaceVersion> =
        decodeAll(readDatabase().getJSONArray(KEY_VERSIONS))
            .filter { it.board == board && it.workspaceId == workspaceId && it.artifactName == artifactName }
            .sortedByDescending { it.version }

    @Synchronized
    fun latest(board: String, workspaceId: String, artifactName: String): BoardWorkspaceVersion? =
        versions(board, workspaceId, artifactName).maxByOrNull { it.version }

    @Synchronized
    fun find(versionId: String): BoardWorkspaceVersion? =
        decodeAll(readDatabase().getJSONArray(KEY_VERSIONS)).firstOrNull { it.id == versionId }

    private fun readDatabase(): JSONObject {
        val plaintext = try {
            file.openRead().use { protector.decrypt(it.readBytes()) }
        } catch (_: FileNotFoundException) {
            return JSONObject().put(KEY_VERSIONS, JSONArray())
        }
        val parsed = JSONObject(String(plaintext, StandardCharsets.UTF_8))
        if (!parsed.has(KEY_VERSIONS)) parsed.put(KEY_VERSIONS, JSONArray())
        return parsed
    }

    private fun writeDatabase(database: JSONObject) {
        val stream = file.startWrite()
        try {
            stream.write(protector.encrypt(database.toString().toByteArray(StandardCharsets.UTF_8)))
            stream.flush()
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun decodeAll(array: JSONArray): List<BoardWorkspaceVersion> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            runCatching {
                BoardWorkspaceVersion(
                    id = item.getString("id"),
                    board = item.getString("board"),
                    workspaceId = item.getString("workspace_id"),
                    artifactName = item.getString("artifact_name"),
                    version = item.getInt("version"),
                    content = item.getString("content"),
                    sha256 = item.getString("sha256"),
                    createdAtEpochMs = item.getLong("created_at"),
                    taskId = item.optString("task_id").takeIf { it.isNotBlank() && it != "null" }
                )
            }.getOrNull()
        }

    private fun encode(item: BoardWorkspaceVersion): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("board", item.board)
        put("workspace_id", item.workspaceId)
        put("artifact_name", item.artifactName)
        put("version", item.version)
        put("content", item.content)
        put("sha256", item.sha256)
        put("created_at", item.createdAtEpochMs)
        put("task_id", item.taskId ?: JSONObject.NULL)
    }

    private fun trim(array: JSONArray) {
        val records = decodeAll(array).sortedByDescending { it.createdAtEpochMs }.take(MAX_VERSIONS)
        val trimmed = JSONArray()
        records.sortedBy { it.createdAtEpochMs }.forEach { trimmed.put(encode(it)) }
        array.length().let { count -> repeat(count) { array.remove(0) } }
        for (index in 0 until trimmed.length()) array.put(trimmed.getJSONObject(index))
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY_VERSIONS = "versions"
        const val MAX_VERSIONS = 24
        const val MAX_ARTIFACT_CHARS = 7_500
    }
}
