package com.deadshot.ai.core.memory

import java.util.Locale
import kotlin.math.ln

/**
 * Bounded hybrid lexical retrieval over the encrypted local memory store.
 *
 * Uses phrase matching, token coverage, corpus rarity, category matches and a
 * small recency tie-break. It deliberately does not claim vector/embedding
 * semantics and adds no model, database or RAM dependency.
 */
fun EncryptedMemoryStore.searchRelevant(
    query: String,
    limit: Int = 5,
    maxCharacters: Int = 6_000
): List<MemoryEntry> = rankMemoryEntries(
    entries = list(),
    query = query,
    limit = limit,
    maxCharacters = maxCharacters
)

internal fun rankMemoryEntries(
    entries: List<MemoryEntry>,
    query: String,
    limit: Int = 5,
    maxCharacters: Int = 6_000,
    nowEpochMs: Long = System.currentTimeMillis()
): List<MemoryEntry> {
    if (limit <= 0 || maxCharacters <= 0 || query.isBlank() || entries.isEmpty()) return emptyList()
    val normalizedQuery = normalizeMemoryText(query)
    val queryTerms = tokenizeMemoryText(query).filterNot { it in STOP_WORDS }.distinct()
    if (queryTerms.isEmpty()) return emptyList()

    val documentTerms = entries.map { entry ->
        tokenizeMemoryText(entry.text).toSet() to tokenizeMemoryText(entry.category).toSet()
    }
    val documentFrequency = queryTerms.associateWith { term ->
        documentTerms.count { (body, category) -> term in body || term in category }
    }
    val scored = entries.mapIndexedNotNull { index, entry ->
        val (bodyTerms, categoryTerms) = documentTerms[index]
        val overlap = queryTerms.count { it in bodyTerms || it in categoryTerms }
        if (overlap == 0) return@mapIndexedNotNull null

        var score = 0.0
        queryTerms.forEach { term ->
            if (term in bodyTerms) {
                val frequency = documentFrequency[term] ?: 0
                val inverseFrequency = ln(1.0 + entries.size.toDouble() / (1.0 + frequency))
                score += 2.0 + inverseFrequency
            } else if (term in categoryTerms) {
                score += 1.0
            }
        }

        val normalizedBody = normalizeMemoryText(entry.text)
        if (normalizedBody.contains(normalizedQuery)) score += 7.0
        score += (overlap.toDouble() / queryTerms.size) * 2.0

        val ageDays = ((nowEpochMs - entry.createdAtEpochMs).coerceAtLeast(0L) / DAY_MILLIS).toDouble()
        score += (1.0 / (1.0 + ageDays / 30.0)) * 0.35
        Triple(entry, score, overlap)
    }.sortedWith(
        compareByDescending<Triple<MemoryEntry, Double, Int>> { it.second }
            .thenByDescending { it.third }
            .thenByDescending { it.first.createdAtEpochMs }
            .thenBy { it.first.id }
    )

    val selected = mutableListOf<MemoryEntry>()
    var usedCharacters = 0
    for ((entry) in scored.take(limit)) {
        val remaining = maxCharacters - usedCharacters
        if (remaining <= 0) break
        val clipped = if (entry.text.length > remaining) entry.copy(text = entry.text.take(remaining)) else entry
        selected += clipped
        usedCharacters += clipped.text.length
    }
    return selected
}

/**
 * Keeps local memory bounded for phone storage. Oldest entries are evicted
 * before a new entry is committed; the encrypted store itself remains the source
 * of truth.
 */
fun EncryptedMemoryStore.saveBounded(
    text: String,
    category: String = "general",
    maxEntries: Int = 200,
    maxEntryCharacters: Int = 6_000
): MemoryEntry {
    require(maxEntries in 1..2_000) { "Memory entry cap is outside the supported range." }
    require(text.isNotBlank()) { "Memory text cannot be blank." }
    val boundedText = text.trim().take(maxEntryCharacters.coerceIn(100, 10_000))
    val existing = list().sortedBy { it.createdAtEpochMs }
    val excess = (existing.size - maxEntries + 1).coerceAtLeast(0)
    existing.take(excess).forEach { delete(it.id) }
    return save(boundedText, category)
}

private fun normalizeMemoryText(value: String): String =
    value.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

private fun tokenizeMemoryText(value: String): List<String> =
    normalizeMemoryText(value).split(Regex("\\s+"))
        .map(::stemMemoryToken)
        .filter { it.length >= 2 }

private fun stemMemoryToken(token: String): String {
    val suffixes = listOf("গুলোর", "গুলো", "গুলি", "দের", "ের", "কে", "তে", "রা", "টা", "টি", "ে")
    val suffix = suffixes.firstOrNull { token.endsWith(it) && token.length > it.length + 2 }
    return if (suffix == null) token else token.dropLast(suffix.length)
}

private val STOP_WORDS = setOf(
    "the", "and", "for", "with", "that", "this", "from", "was", "were", "are", "you",
    "your", "have", "has", "had", "but", "not", "can", "will", "what", "when", "where",
    "কী", "কি", "এবং", "জন্য", "থেকে", "তুমি", "আমি", "এটা", "সেটা", "হবে", "হয়", "হয়"
)

private const val DAY_MILLIS = 86_400_000L
