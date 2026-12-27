package com.deadshot.ai.core.memory

import android.content.Context
import android.util.Base64
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import com.deadshot.ai.core.security.SecureVault
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.UUID

data class ConversationSession(
    val id: String, val title: String, val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long, val archived: Boolean = false
)

data class ConversationMessage(
    val id: String, val sessionId: String, val role: String,
    val text: String, val createdAtEpochMs: Long
)

/**
 * Separate encrypted chat database. AES-GCM ciphertext is committed atomically
 * to an app-private atomic file; neither transcripts nor session titles are stored
 * in plaintext. The bounded journal survives Activity/Composable/process death.
 */
class ConversationSessionStore(
    context: Context,
    private val vault: SecureVault = SecureVault("deadshot.conversations.v1")
) {
    companion object {
        private const val MAX_SESSIONS = 40
        private const val MAX_MESSAGES_PER_SESSION = 100
        private const val MAX_MESSAGE_CHARS = 8_000
    }

    private val file = AtomicFile(File(context.applicationContext.filesDir, "deadshot-conversations.enc"))

    @Synchronized fun createSession(title: String = "New chat", now: Long = System.currentTimeMillis()): ConversationSession {
        val db = readDatabase()
        val session = ConversationSession(UUID.randomUUID().toString(), cleanTitle(title), now, now)
        db.getJSONArray("sessions").put(encodeSession(session))
        trimDatabase(db)
        writeDatabase(db)
        return session
    }

    @Synchronized fun getOrCreateActiveSession(): ConversationSession =
        listSessions().firstOrNull() ?: createSession()

    @Synchronized fun listSessions(includeArchived: Boolean = false): List<ConversationSession> =
        readDatabase().getJSONArray("sessions").let { array ->
            (0 until array.length()).map { decodeSession(array.getJSONObject(it)) }
                .filter { includeArchived || !it.archived }
                .sortedByDescending { it.updatedAtEpochMs }
        }

    @Synchronized fun loadMessages(sessionId: String): List<ConversationMessage> =
        readDatabase().getJSONArray("messages").let { array ->
            (0 until array.length()).map { decodeMessage(array.getJSONObject(it)) }
                .filter { it.sessionId == sessionId }
                .sortedWith(compareBy<ConversationMessage> { it.createdAtEpochMs }.thenBy { it.id })
        }

    @Synchronized fun appendMessage(sessionId: String, role: String, text: String, now: Long = System.currentTimeMillis(), messageId: String? = null): ConversationMessage {
        require(role in setOf("user", "assistant", "system")) { "Unsupported conversation role." }
        require(text.isNotBlank() && text.length <= MAX_MESSAGE_CHARS) { "Conversation message is blank or exceeds the storage limit." }
        val db = readDatabase()
        val sessions = db.getJSONArray("sessions")
        val sessionIndex = (0 until sessions.length()).firstOrNull { sessions.getJSONObject(it).getString("id") == sessionId }
            ?: throw IllegalArgumentException("Conversation session does not exist.")
        val old = decodeSession(sessions.getJSONObject(sessionIndex))
        val stableId = messageId?.takeIf { it.isNotBlank() }?.let { "$sessionId:$it" }
        if (stableId != null) {
            val existing = db.getJSONArray("messages")
            if ((0 until existing.length()).any { existing.getJSONObject(it).optString("id") == stableId }) {
                return (0 until existing.length()).map { decodeMessage(existing.getJSONObject(it)) }.first { it.id == stableId }
            }
        }
        val messageArray = db.getJSONArray("messages")
        val lastTimestamp = (0 until messageArray.length()).map { decodeMessage(messageArray.getJSONObject(it)) }
            .filter { it.sessionId == sessionId }.maxOfOrNull { it.createdAtEpochMs } ?: 0L
        val orderedTimestamp = maxOf(now, lastTimestamp + 1L)
        val message = ConversationMessage(stableId ?: UUID.randomUUID().toString(), sessionId, role, text, orderedTimestamp)
        messageArray.put(encodeMessage(message))
        sessions.put(sessionIndex, encodeSession(old.copy(
            title = if (old.title == "New chat" && role == "user") cleanTitle(text) else old.title,
            updatedAtEpochMs = orderedTimestamp
        )))
        trimDatabase(db)
        writeDatabase(db)
        return message
    }

    @Synchronized fun renameSession(sessionId: String, title: String, now: Long = System.currentTimeMillis()): Boolean {
        val db = readDatabase()
        val sessions = db.getJSONArray("sessions")
        val index = (0 until sessions.length()).firstOrNull { sessions.getJSONObject(it).getString("id") == sessionId } ?: return false
        val safe = cleanTitle(title)
        if (safe == "New chat" && title.isBlank()) return false
        val current = decodeSession(sessions.getJSONObject(index))
        sessions.put(index, encodeSession(current.copy(title = safe, updatedAtEpochMs = now)))
        writeDatabase(db)
        return true
    }

    @Synchronized fun archiveSession(sessionId: String, archived: Boolean = true, now: Long = System.currentTimeMillis()): Boolean {
        val db = readDatabase()
        val sessions = db.getJSONArray("sessions")
        val index = (0 until sessions.length()).firstOrNull { sessions.getJSONObject(it).getString("id") == sessionId } ?: return false
        val current = decodeSession(sessions.getJSONObject(index))
        sessions.put(index, encodeSession(current.copy(archived = archived, updatedAtEpochMs = now)))
        writeDatabase(db)
        return true
    }

    @Synchronized fun deleteSession(sessionId: String): Boolean {
        val db = readDatabase()
        val sessions = db.getJSONArray("sessions")
        val index = (0 until sessions.length()).firstOrNull { sessions.getJSONObject(it).getString("id") == sessionId } ?: return false
        sessions.remove(index)
        val oldMessages = db.getJSONArray("messages")
        val retained = JSONArray()
        (0 until oldMessages.length()).forEach { i ->
            val item = oldMessages.getJSONObject(i)
            if (item.getString("sessionId") != sessionId) retained.put(item)
        }
        db.put("messages", retained)
        writeDatabase(db)
        return true
    }

    @Synchronized fun deleteAll() = writeDatabase(JSONObject().put("sessions", JSONArray()).put("messages", JSONArray()))

    private fun trimDatabase(db: JSONObject) {
        val sessions = db.getJSONArray("sessions")
        val ordered = (0 until sessions.length()).map { decodeSession(sessions.getJSONObject(it)) }
            .sortedByDescending { it.updatedAtEpochMs }
        val keepIds = ordered.take(MAX_SESSIONS).map { it.id }.toSet()
        val keptSessions = JSONArray()
        ordered.filter { it.id in keepIds }.forEach { keptSessions.put(encodeSession(it)) }
        db.put("sessions", keptSessions)

        val messages = db.getJSONArray("messages")
        val bySession = (0 until messages.length()).map { decodeMessage(messages.getJSONObject(it)) }
            .filter { it.sessionId in keepIds }
            .groupBy { it.sessionId }
        val keptMessages = JSONArray()
        bySession.values.forEach { values ->
            values.sortedBy { it.createdAtEpochMs }.takeLast(MAX_MESSAGES_PER_SESSION)
                .forEach { keptMessages.put(encodeMessage(it)) }
        }
        db.put("messages", keptMessages)
    }

    private fun readDatabase(): JSONObject {
        val encoded = try {
            file.openRead().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (_: FileNotFoundException) {
            return JSONObject().put("sessions", JSONArray()).put("messages", JSONArray())
        }
        val sealed = JSONObject(encoded)
        val iv = Base64.decode(sealed.getString("iv"), Base64.NO_WRAP)
        val ciphertext = Base64.decode(sealed.getString("data"), Base64.NO_WRAP)
        val plain = vault.decrypt(SecureVault.SealedValue(iv, ciphertext))
        return JSONObject(String(plain, StandardCharsets.UTF_8)).also {
            if (!it.has("sessions")) it.put("sessions", JSONArray())
            if (!it.has("messages")) it.put("messages", JSONArray())
        }
    }

    private fun writeDatabase(db: JSONObject) {
        val sealed = vault.encrypt(db.toString().toByteArray(StandardCharsets.UTF_8))
        val wrapper = JSONObject().put("iv", Base64.encodeToString(sealed.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP))
        val stream = file.startWrite()
        try {
            stream.write(wrapper.toString().toByteArray(StandardCharsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun cleanTitle(value: String) = value.trim().replace(Regex("\\s+"), " ").take(120).ifBlank { "New chat" }
    private fun encodeSession(v: ConversationSession) = JSONObject().put("id", v.id).put("title", v.title)
        .put("createdAt", v.createdAtEpochMs).put("updatedAt", v.updatedAtEpochMs).put("archived", v.archived)
    private fun decodeSession(o: JSONObject) = ConversationSession(o.getString("id"), o.getString("title"),
        o.getLong("createdAt"), o.getLong("updatedAt"), o.optBoolean("archived", false))
    private fun encodeMessage(v: ConversationMessage) = JSONObject().put("id", v.id).put("sessionId", v.sessionId)
        .put("role", v.role).put("text", v.text).put("createdAt", v.createdAtEpochMs)
    private fun decodeMessage(o: JSONObject) = ConversationMessage(o.getString("id"), o.getString("sessionId"),
        o.getString("role"), o.getString("text"), o.getLong("createdAt"))
}
