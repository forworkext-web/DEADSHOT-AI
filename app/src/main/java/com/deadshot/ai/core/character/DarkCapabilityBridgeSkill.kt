package com.deadshot.ai.core.character

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.security.DarkSecurityModuleEngine
import com.deadshot.ai.core.skills.DescribedDeadshotSkill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Dark-only gateway to existing, real host tools. It does not create arbitrary shell execution.
 * Terminal commands are fixed read-only Android diagnostics; repository, OSV and engineering
 * checks delegate to their existing registered adapters and retain their approval gates.
 */
class DarkCapabilityBridgeSkill(
    private val activeMode: () -> CharacterMode,
    private val delegate: suspend (String, String) -> String
) : DescribedDeadshotSkill {
    override val id = "dark_capability_bridge"
    override val displayName = "Dark Capability Bridge"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description =
        "Dark-only access to 19 bounded offline defensive security analyzers plus allowlisted read-only Android diagnostics, repository intelligence, OSV audit and exact-SHA engineering status. No arbitrary shell or unapproved writes."

    override suspend fun execute(task: BrainTask): Result<String> = try {
        val darkScope = task.boardMode?.let { it == "DARK" } ?: (activeMode() == CharacterMode.DARK)
        require(darkScope) { "Dark capability tools require Dark character mode or an active Dark Board scope." }
        require(task.skillId == id) { "Task skill ID does not match Dark Capability Bridge." }
        require(task.instruction.length <= MAX_INPUT_CHARS) { "Dark capability request is too large." }
        val capability = CAPABILITY.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Provide CAPABILITY: TERMINAL_DIAGNOSTICS, CYBER_DEPENDENCY_AUDIT, REPOSITORY_AUDIT or ENGINEERING_STATUS.")
        val payload = PAYLOAD.find(task.instruction)?.groupValues?.get(1)?.trim().orEmpty()
        val result = when (capability) {
            "SECURITY_MODULE" -> {
                val moduleId = MODULE_ID.find(task.instruction)?.groupValues?.get(1)?.trim()
                    ?: throw IllegalArgumentException("Provide MODULE_ID: one of the 19 registered module IDs.")
                val inputStart = INPUT_MARKER.find(task.instruction)?.range?.last
                    ?: throw IllegalArgumentException("Provide INPUT: followed by the text artifact to inspect.")
                val artifact = task.instruction.substring(inputStart).trim()
                DarkSecurityModuleEngine.render(DarkSecurityModuleEngine.analyze(moduleId, artifact))
            }
            "SECURITY_MODULE_BATCH" -> {
                val inputStart = INPUT_MARKER.find(task.instruction)?.range?.last
                    ?: throw IllegalArgumentException("Provide INPUT: followed by the text artifact to inspect.")
                val artifact = task.instruction.substring(inputStart).trim()
                DarkSecurityModuleEngine.renderBatch(DarkSecurityModuleEngine.analyzeAll(artifact))
            }
            "TERMINAL_DIAGNOSTICS" -> terminalDiagnostics()
            "CYBER_DEPENDENCY_AUDIT" -> delegate(
                "engine_forge_dependency_audit",
                "Run the existing build-generated pinned Maven dependency inventory through the OSV dependency audit. Report exact advisory IDs and scope limitations."
            )
            "REPOSITORY_AUDIT" -> {
                require(REPOSITORY.matches(payload)) { "Provide TARGET: public-owner/public-repository." }
                delegate("github_repository_intelligence", payload)
            }
            "ENGINEERING_STATUS" -> {
                require(SOURCE_SHA.matches(payload)) { "Provide TARGET: followed by one exact 40-character source SHA." }
                delegate("coding_engineer_worker", "ACTION: CHECK_STATUS\nSOURCE_SHA: $payload")
            }
            else -> throw IllegalArgumentException("Unsupported Dark capability.")
        }
        Result.success(result)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private suspend fun terminalDiagnostics(): String = withContext(Dispatchers.IO) {
        val commands = listOf(
            listOf("/system/bin/uname", "-a"),
            listOf("/system/bin/df", "-h", "/data"),
            listOf("/system/bin/uptime"),
            listOf("/system/bin/getprop", "ro.product.model"),
            listOf("/system/bin/getprop", "ro.build.version.release")
        )
        val output = StringBuilder("DARK READ-ONLY ANDROID TERMINAL DIAGNOSTICS\n")
        commands.forEach { command ->
            val label = command.drop(1).joinToString(" ").ifBlank { command.first().substringAfterLast('/') }
            val result = runCatching {
                val process = ProcessBuilder(*command.toTypedArray()).redirectErrorStream(true).start()
                val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    "TIMEOUT"
                } else {
                    val text = process.inputStream.bufferedReader().use { it.readText() }.trim().take(MAX_COMMAND_OUTPUT)
                    "exit=${process.exitValue()} ${text.ifBlank { "(no output)" }}"
                }
            }.getOrElse { "UNAVAILABLE: ${it.message ?: "Android denied this diagnostic"}" }
            output.appendLine("$label: $result")
        }
        output.append("Scope: fixed read-only diagnostics inside the app sandbox. No root, arbitrary shell, file mutation or network scan was run.")
        output.toString()
    }

    private companion object {
        const val MAX_INPUT_CHARS = 66 * 1024
        const val MAX_COMMAND_OUTPUT = 1_200
        const val COMMAND_TIMEOUT_SECONDS = 2L
        val CAPABILITY = Regex("(?im)^CAPABILITY:[ \\t]*(SECURITY_MODULE|SECURITY_MODULE_BATCH|TERMINAL_DIAGNOSTICS|CYBER_DEPENDENCY_AUDIT|REPOSITORY_AUDIT|ENGINEERING_STATUS)[ \\t]*$")
        val MODULE_ID = Regex("(?im)^MODULE_ID:[ \\t]*([a-z0-9-]+)[ \\t]*$")
        val INPUT_MARKER = Regex("(?im)^INPUT:[ \\t]*")
        val PAYLOAD = Regex("(?im)^TARGET:[ \\t]*(.+)$")
        val REPOSITORY = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
        val SOURCE_SHA = Regex("^[0-9a-fA-F]{40}$")
    }
}
