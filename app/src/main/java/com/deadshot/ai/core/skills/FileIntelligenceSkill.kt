package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.files.FileIntelligenceBackend
import kotlinx.coroutines.CancellationException

/** Read-only, owner-approved search over SAF folders explicitly selected in Security. */
class FileIntelligenceSkill(
    private val profile: ProfessionalSkillProfile,
    private val engine: FileIntelligenceBackend
) : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ReadinessAwareDeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName
    override val description: String = profile.mission
    override val actionKind: ActionKind = ActionKind.READ_LOCAL_FILE
    override val executionReadiness: String =
        "ENGINE_INTEGRATION_IN_PROGRESS · SAF folder grants required · local-only · read-only"

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() != "LIST_ROOTS"

    override suspend fun execute(task: BrainTask): Result<String> =
        if (requiresOwnerApproval(task)) {
            Result.failure(SecurityException("Owner approval is required before DEADSHOT reads selected personal documents."))
        } else {
            runTask(task)
        }

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
        if (!ownerApproved) {
            return Result.failure(SecurityException("The owner did not approve this local document read."))
        }
        return runTask(task)
    }

    private suspend fun runTask(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match File Intelligence." }
        require(task.instruction.length in 1..MAX_INPUT_CHARS) { "File Intelligence request is empty or too large." }
        val action = ACTION.find(task.instruction)?.groupValues?.get(1)?.uppercase() ?: "SEARCH"
        val output = when (action) {
            "LIST_ROOTS" -> {
                val roots = engine.listRoots()
                buildString {
                    appendLine("[LOCAL FILE INTELLIGENCE · SELECTED FOLDERS]")
                    if (roots.isEmpty()) appendLine("No folders selected. Open Security → Local File Intelligence → Add Folder.")
                    roots.forEachIndexed { index, root ->
                        appendLine("${index + 1}. ${root.displayName} · ${if (root.accessible) "READ ACCESS AVAILABLE" else "ACCESS REVOKED"}")
                    }
                    append("No file contents were read for this list operation.")
                }
            }
            "SEARCH" -> {
                val query = QUERY.find(task.instruction)?.groupValues?.get(1)?.trim()
                    ?: task.instruction.lineSequence().filterNot { it.startsWith("ACTION:", true) }.joinToString(" ").trim()
                val report = engine.search(query)
                buildString {
                    appendLine("[LOCAL FILE INTELLIGENCE · SEARCH]")
                    appendLine("Folders scanned: ${report.rootsScanned}")
                    appendLine("Files visited: ${report.filesVisited} · read: ${report.filesRead} · skipped: ${report.filesSkipped}")
                    if (report.scanTruncated) appendLine("Scan reached its safety budget; narrow the folder or search again for remaining files.")
                    appendLine("Source files were scanned on-device; this engine did not upload or persistently copy them. Chat routing follows the separate personal-data provider setting.")
                    if (report.hits.isEmpty()) appendLine("No matching text found in the selected folders.")
                    report.hits.forEachIndexed { index, hit ->
                        appendLine()
                        appendLine("${index + 1}. ${hit.displayName}")
                        appendLine("Type: ${hit.mimeType} · size: ${hit.sizeBytes} bytes · modified: ${hit.modifiedAtEpochMillis}")
                        appendLine("Relevance: ${hit.score}")
                        appendLine(hit.excerpt)
                    }
                }.take(MAX_OUTPUT_CHARS)
            }
            else -> throw IllegalArgumentException("Supported File Intelligence actions are SEARCH and LIST_ROOTS.")
        }
        Result.success(output)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object {
        const val MAX_INPUT_CHARS = 8_000
        const val MAX_OUTPUT_CHARS = 10_000
        val ACTION = Regex("(?im)^ACTION:[ \\t]*(SEARCH|LIST_ROOTS)[ \\t]*$")
        val QUERY = Regex("(?im)^QUERY:[ \\t]*(.*)$")
    }
}
