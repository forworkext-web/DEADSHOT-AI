package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.research.ZoteroCredentialProvider
import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

/** Optional Zotero library connector: read-only search and explicitly owner-approved note creation. */
class ZoteroLibrarySkill(private val credentials: ZoteroCredentialProvider) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ReadinessAwareDeadshotSkill {
    override val id = "zotero_library"
    override val displayName = "Zotero Research Library"
    override val description = "Search the owner's connected Zotero library or add an owner-approved research note."
    override val actionKind = ActionKind.CREATE_LOCAL_DRAFT
    override val executionReadiness: String
        get() = if (credentials.credentials() != null) "configured" else "optional connector · awaiting Zotero account setup"

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() == "ADD_NOTE"

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (requiresOwnerApproval(task) && !ownerApproved) {
            return Result.failure(IllegalStateException("Owner approval is required before writing to Zotero."))
        }
        return executeInternal(task, ownerApproved)
    }

    override suspend fun execute(task: BrainTask): Result<String> = executeInternal(task, false)

    private suspend fun executeInternal(task: BrainTask, ownerApproved: Boolean): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(task.skillId == id) { "Task skill ID mismatch." }
            val (userId, apiKey) = credentials.credentials()
                ?: throw IllegalStateException("Zotero is optional. Connect a Zotero account in Settings first.")
            val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase()
                ?: throw IllegalArgumentException("ACTION must be SEARCH or ADD_NOTE.")
            if (action == "ADD_NOTE" && !ownerApproved) {
                throw IllegalStateException("Zotero note creation requires explicit owner approval.")
            }
            when (action) {
                "SEARCH" -> {
                    val query = QUERY.find(task.instruction)?.groupValues?.get(1)?.trim()
                        ?: throw IllegalArgumentException("QUERY is required.")
                    require(query.length in 2..180)
                    val url = "https://api.zotero.org/users/$userId/items?q=" +
                        URLEncoder.encode(query, "UTF-8") + "&limit=20&format=json"
                    val connection = URL(url).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 10_000
                        connection.readTimeout = 15_000
                        connection.setRequestProperty("Zotero-API-Key", apiKey)
                        connection.setRequestProperty("Zotero-API-Version", "3")
                        val code = connection.responseCode
                        check(code in 200..299) { "Zotero search failed (HTTP $code)." }
                        val records = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                        buildString {
                            appendLine("ZOTERO_SEARCH_RESULTS: ${records.length()}")
                            for (i in 0 until minOf(records.length(), 20)) {
                                val item = records.optJSONObject(i)?.optJSONObject("data") ?: continue
                                appendLine("- ${item.optString("title").take(300)} | ${item.optString("itemType")} | key=${item.optString("key")}")
                            }
                        }
                    } finally { connection.disconnect() }
                }
                "ADD_NOTE" -> {
                    val note = NOTE.find(task.instruction)?.groupValues?.get(1)
                        ?: throw IllegalArgumentException("NOTE_TEXT is required.")
                    require(note.length in 10..8000)
                    val connection = URL("https://api.zotero.org/users/$userId/items").openConnection() as HttpURLConnection
                    try {
                        connection.requestMethod = "POST"
                        connection.doOutput = true
                        connection.connectTimeout = 10_000
                        connection.readTimeout = 20_000
                        connection.setRequestProperty("Zotero-API-Key", apiKey)
                        connection.setRequestProperty("Zotero-API-Version", "3")
                        connection.setRequestProperty("Content-Type", "application/json")
                        val body = JSONArray().put(JSONObject().put("itemType", "note").put("note", note).put("tags", JSONArray()))
                        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                        val code = connection.responseCode
                        val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                            ?.bufferedReader()?.use { it.readText() }.orEmpty()
                        check(code in 200..299) { "Zotero note creation failed (HTTP $code): ${response.take(500)}" }
                        "ZOTERO_NOTE_CREATED\\n${response.take(2000)}"
                    } finally { connection.disconnect() }
                }
                else -> throw IllegalArgumentException("Unsupported Zotero action.")
            }
        }
    }

    private companion object {
        val ACTION = Regex("(?im)^ACTION:\\s*(SEARCH|ADD_NOTE)\\s*$")
        val QUERY = Regex("(?im)^QUERY:\\s*(.{2,180})\\s*$")
        val NOTE = Regex("(?ims)^NOTE_TEXT:\\s*(.{10,8000})\\s*$")
    }
}
