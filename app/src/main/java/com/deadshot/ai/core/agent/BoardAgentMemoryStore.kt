package com.deadshot.ai.core.agent

import android.content.Context
import com.deadshot.ai.core.memory.EncryptedMemoryStore
import com.deadshot.ai.core.memory.MemoryEntry
import java.util.Locale

/**
 * Role-scoped long-term memory built on the existing Android-Keystore encrypted
 * memory store. Retrieval is bounded keyword + recency ranking, not vector search.
 */
class BoardAgentMemoryStore(context: Context) {
    private val memory = EncryptedMemoryStore(context.applicationContext)

    fun remember(board: String, agentId: String, text: String, nowEpochMs: Long = System.currentTimeMillis()): MemoryEntry {
        require(board in setOf("NORMAL", "DARK")) { "Unknown Board memory scope." }
        require(agentId.matches(Regex("^[ND][1-3]$"))) { "Agent ID is invalid." }
        require(text.isNotBlank()) { "Agent memory cannot be empty." }
        val entry = memory.save(
            text = text.trim().take(MAX_MEMORY_CHARS),
            category = category(board, agentId),
            nowEpochMs = nowEpochMs
        )
        memory.list().asSequence()
            .filter { it.category == category(board, agentId) }
            .sortedByDescending { it.createdAtEpochMs }
            .drop(MAX_ENTRIES_PER_AGENT)
            .forEach { memory.delete(it.id) }
        return entry
    }

    fun recall(
        board: String,
        agentId: String,
        query: String,
        limit: Int = 3,
        maxCharacters: Int = 2_400
    ): String {
        require(limit in 1..8) { "Memory result limit is invalid." }
        require(maxCharacters in 200..8_000) { "Memory output limit is invalid." }
        val tokens = tokens(query)
        val entries = memory.list().filter { it.category == category(board, agentId) }
        val ranked = entries.map { entry ->
            val bodyTokens = tokens(entry.text)
            val overlap = tokens.count { it in bodyTokens }
            val ageHours = ((System.currentTimeMillis() - entry.createdAtEpochMs).coerceAtLeast(0L) / 3_600_000L)
            val recency = (24L - (ageHours / 24L).coerceAtMost(24L)).toInt()
            entry to (overlap * 5 + recency)
        }.sortedWith(compareByDescending<Pair<MemoryEntry, Int>> { it.second }
            .thenByDescending { it.first.createdAtEpochMs })
        val selected = if (ranked.any { it.second >= 5 }) {
            ranked.filter { it.second >= 5 }.take(limit)
        } else {
            ranked.take(limit)
        }
        return selected.joinToString("\n") { "- ${it.first.text}" }.take(maxCharacters)
    }

    private fun category(board: String, agentId: String) = "board_agent_${board.lowercase(Locale.ROOT)}_${agentId.lowercase(Locale.ROOT)}"

    private fun tokens(text: String): Set<String> =
        Regex("[a-z0-9]{3,}|[\\u0980-\\u09ff]{2,}")
            .findAll(text.lowercase(Locale.ROOT))
            .map { it.value }
            .toSet()

    private companion object {
        const val MAX_MEMORY_CHARS = 7_500
        const val MAX_ENTRIES_PER_AGENT = 60
    }
}
