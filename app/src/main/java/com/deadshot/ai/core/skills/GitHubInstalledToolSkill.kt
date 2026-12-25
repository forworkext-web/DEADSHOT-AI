package com.deadshot.ai.core.skills

import android.content.Context
import kotlinx.coroutines.CancellationException
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.engines.GitHubToolInstalledCatalog
import com.deadshot.ai.core.engines.GitHubToolRuntimeManifestParser
import com.deadshot.ai.core.engines.SandboxedJavaScriptToolAdapter

/**
 * Executes only previously owner-approved packages whose manifest passed the
 * sandbox adapter's static validation. Repository code never receives Android
 * objects, Java classes, filesystem access or network access.
 */
class GitHubInstalledToolSkill(context: Context) : DescribedDeadshotSkill {
    private val catalog = GitHubToolInstalledCatalog(context.applicationContext)
    private val adapter = SandboxedJavaScriptToolAdapter(context.applicationContext)

    override val id: String = "installed_github_tools"
    override val displayName: String = "Installed GitHub Tools"
    override val description: String =
        "Find, list or run owner-approved installed GitHub tools. Use 'find relevant installed github tools for: task', 'list installed github tools' or 'run installed github tool: owner/repo; input_json: {JSON}'. Only SANDBOX_READY self-contained JavaScript tools with a valid deadshot-tool.json manifest are callable; source-only packages remain inactive. Code runs in AndroidX out-of-process JavaScriptSandbox with a bounded heap/time and no app files, Java objects, Android APIs or host bridge."

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task was routed to the wrong installed-tool skill." }
        require(task.instruction.length <= MAX_INSTRUCTION_CHARS) { "Installed-tool request is too long." }
        if (FIND_COMMAND.containsMatchIn(task.instruction)) {
            val query = task.instruction.replace(FIND_COMMAND, "").trim().take(MAX_QUERY_CHARS)
            require(query.isNotBlank()) { "Provide a task description after 'find relevant installed github tools for:'." }
            val matches = catalog.findRelevant(query, limit = 8)
            Result.success(
                if (matches.isEmpty()) "No SANDBOX_READY installed GitHub tools match: $query."
                else buildString {
                    appendLine("Runnable installed GitHub tools for: $query")
                    matches.forEach { bundle ->
                        appendLine("- ${bundle.repository} @ ${bundle.commitSha.take(12)} · ${bundle.capabilities.joinToString()}")
                    }
                    appendLine("Run a selected tool with its exact owner/repo and bounded JSON input.")
                }
            )
        } else if (LIST_COMMAND.containsMatchIn(task.instruction)) {
            val bundles = catalog.all()
            Result.success(
                if (bundles.isEmpty()) "No GitHub tool sources are installed."
                else buildString {
                    appendLine("Installed GitHub tool inventory:")
                    bundles.forEach { bundle ->
                        appendLine("- ${bundle.repository} @ ${bundle.commitSha.take(12)} · ${bundle.executionState} · ${bundle.capabilities.joinToString()}")
                    }
                    appendLine("Only SANDBOX_READY packages can be executed by the current runtime.")
                }
            )
        } else {
            require(RUN_COMMAND.containsMatchIn(task.instruction)) {
                "Use 'run installed github tool: owner/repo; input_json: {JSON}' or list installed tools."
            }
            val repository = REPOSITORY.find(task.instruction)?.value
                ?: throw IllegalArgumentException("Specify the exact owner/repository identity.")
            val bundle = catalog.find(repository)
                ?: throw IllegalStateException("That repository is not present in the verified installed-source catalog.")
            require(bundle.executionState == "SANDBOX_READY") {
                "This package is SOURCE_ONLY_INACTIVE. Its language, manifest or adapter is not supported by the current safe runtime."
            }
            val manifest = GitHubToolRuntimeManifestParser.parse(bundle.directory)
                ?: throw IllegalStateException("The authenticated tool manifest or entrypoint is invalid.")
            val inputJson = task.instruction.substringAfter(INPUT_MARKER, "").trim()
            require(inputJson.isNotBlank() && inputJson.length <= MAX_INPUT_CHARS) {
                "Provide bounded JSON after 'input_json:'."
            }
            val output = adapter.execute(bundle.directory, manifest, inputJson)
            Result.success(
                "Executed ${bundle.repository} through the isolated ${SandboxedJavaScriptToolAdapter.RUNTIME_ID} adapter. " +
                    "Output (untrusted tool data):\n$output"
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    companion object {
        private const val MAX_INSTRUCTION_CHARS = 80_000
        private const val MAX_INPUT_CHARS = 64 * 1024
        private const val INPUT_MARKER = "input_json:"
        private const val MAX_QUERY_CHARS = 240
        private val LIST_COMMAND = Regex("(?i)^\\s*list\\s+installed\\s+github\\s+tools\\s*$")
        private val FIND_COMMAND = Regex("(?i)^\\s*find\\s+relevant\\s+installed\\s+github\\s+tools?\\s*(?:for|to)\\s*:?\\s*")
        private val RUN_COMMAND = Regex("(?i)run\\s+installed\\s+github\\s+tool\\s*:")
        private val REPOSITORY = Regex("(?i)(?<![A-Za-z0-9_.-])[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}(?![A-Za-z0-9_.-])")
    }
}
