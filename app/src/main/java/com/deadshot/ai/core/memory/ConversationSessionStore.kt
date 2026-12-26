package com.deadshot.ai.core.memory

import org.json.JSONObject
import java.util.UUID

/** Encrypted device-local chat sessions backed by Android Keystore AES-GCM memory storage. */
data class ConversationSession(
    val id: String, val title: String, val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long, val archived: Boolean = false
)

data class ConversationMessage(
    val id: String, val sessionId: String, val role: String,
    val text: String, val createdAtEpochMs: Long
)

class ConversationSessionStore(private val memory: EncryptedMemoryStore) {
    companion object {
        private const val SESSION = "conversation_session_v1"
        private const val MESSAGE = "conversation_message_v1"
        private const val MAX_SESSIONS = 200
        private const val MAX_MESSAGES = 500
        private const val MAX_TEXT = 20_000
    }

    @Synchronized fun createSession(title: String = "New chat", now: Long = System.currentTimeMillis()): ConversationSession {
        val value = ConversationSession(UUID.randomUUID().toString(), cleanTitle(title), now, now)
        saveSession(value)
        pruneSessions()
        return value
    }

    @Synchronized fun getOrCreateActiveSession(): ConversationSession =
        listSessions().firstOrNull() ?: createSession()

    @Synchronized fun listSessions(includeArchived: Boolean = false): List<ConversationSession> =
        memory.list().asSequence().filter { it.category == SESSION }
            .mapNotNull { runCatching { decodeSession(it.text) }.getOrNull() }
            .filter { includeArchived || !it.archived }
            .sortedByDescending { it.updatedAtEpochMs }.toList()

    @Synchronized fun loadMessages(sessionId: String): List<ConversationMessage> =
        memory.list().asSequence().filter { it.category == MESSAGE }
            .mapNotNull { runCatching { decodeMessage(it.text) }.getOrNull() }
            .filter { it.sessionId == sessionId }
            .sortedWith(compareBy<ConversationMessage> { it.createdAtEpochMs }.thenBy { it.id })
            .toList().takeLast(MAX_MESSAGES)

    @Synchronized fun appendMessage(sessionId: String, role: String, text: String, now: Long = System.currentTimeMillis()): ConversationMessage {
        require(role in setOf("user", "assistant", "system")) { "Unsupported conversation role." }
        require(text.isNotBlank() && text.length <= MAX_TEXT) { "Conversation message is blank or exceeds the storage limit." }
        val session = listSessions(includeArchived = true).firstOrNull { it.id == sessionId }
            ?: throw IllegalArgumentException("Conversation session does not exist.")
        val message = ConversationMessage(UUID.randomUUID().toString(), sessionId, role, text, now)
        memory.save(encodeMessage(message), MESSAGE, now)
        saveSession(session.copy(
            title = if (session.title == "New chat" && role == "user") cleanTitle(text) else session.title,
            updatedAtEpochMs = now
        ))
        pruneMessages(sessionId)
        return message
    }

    @Synchronized fun renameSession(sessionId: String, title: String, now: Long = System.currentTimeMillis()): Boolean {
        val current = listSessions(true).firstOrNull { it.id == sessionId } ?: return false
        val safe = cleanTitle(title)
        if (safe == "New chat" && title.isBlank()) return false
        saveSession(current.copy(title = safe, updatedAtEpochMs = now))
        return true
    }

    @Synchronized fun archiveSession(sessionId: String, archived: Boolean = true, now: Long = System.currentTimeMillis()): Boolean {
        val current = listSessions(true).firstOrNull { it.id == sessionId } ?: return false
        saveSession(current.copy(archived = archived, updatedAtEpochMs = now))
        return true
    }

    @Synchronized fun deleteSession(sessionId: String): Boolean {
        val targets = memory.list().filter { entry ->
            when (entry.category) {
                SESSION -> runCatching { decodeSession(entry.text).id == sessionId }.getOrDefault(false)
                MESSAGE -> runCatching { decodeMessage(entry.text).sessionId == sessionId }.getOrDefault(false)
                else -> false
            }
        }
        targets.forEach { memory.delete(it.id) }
        return targets.any { it.category == SESSION }
    }

    private fun saveSession(value: ConversationSession) {
        val old = memory.list().firstOrNull {
            it.category == SESSION && runCatching { decodeSession(it.text).id == value.id }.getOrDefault(false)
        }
        if (old != null) memory.delete(old.id)
        memory.save(encodeSession(value), SESSION, value.updatedAtEpochMs)
    }

    private fun pruneSessions() = listSessions(true).drop(MAX_SESSIONS).forEach { deleteSession(it.id) }

    private fun pruneMessages(sessionId: String) {
        val all = memory.list().filter { it.category == MESSAGE }.mapNotNull { entry ->
            runCatching { entry to decodeMessage(entry.text) }.getOrNull()
        }.filter { it.second.sessionId == sessionId }.sortedBy { it.second.createdAtEpochMs }
        all.dropLast(MAX_MESSAGES).forEach { memory.delete(it.first.id) }
    }

    private fun cleanTitle(value: String) = value.trim().replace(Regex("\\s+"), " ").take(120).ifBlank { "New chat" }
    private fun encodeSession(v: ConversationSession) = JSONObject().apply {
        put("id", v.id); put("title", v.title); put("createdAt", v.createdAtEpochMs)
        put("updatedAt", v.updatedAtEpochMs); put("archived", v.archived)
    }.toString()
    private fun decodeSession(raw: String): ConversationSession {
        val o = JSONObject(raw)
        return ConversationSession(o.getString("id"), o.getString("title"), o.getLong("createdAt"),
            o.getLong("updatedAt"), o.optBoolean("archived", false))
    }
    private fun encodeMessage(v: ConversationMessage) = JSONObject().apply {
        put("id", v.id); put("sessionId", v.sessionId); put("role", v.role)
        put("text", v.text); put("createdAt", v.createdAtEpochMs)
    }.toString()
    private fun decodeMessage(raw: String): ConversationMessage {
        val o = JSONObject(raw)
        return ConversationMessage(o.getString("id"), o.getString("sessionId"), o.getString("role"),
            o.getString("text"), o.getLong("createdAt"))
    }
}
