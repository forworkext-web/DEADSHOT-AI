package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.browser.BrowserAutomationSession
import java.security.MessageDigest

/** Android WebView browser skill with approval-bound clicks and non-submitting form fill. */
class BrowserAutomationSkill : DescribedDeadshotSkill, ApprovalAwareDeadshotSkill, ProofAwareDeadshotSkill, ActionKindAwareDeadshotSkill {
    override val id: String = "android_browser_automation"
    override val displayName: String = "Android Browser Automation"
    override val actionKind: ActionKind = ActionKind.NAVIGATE_UI
    override val description: String =
        "Control the visible DEADSHOT Browser tab. Commands: 'navigate to https://example.com', " +
            "'snapshot current page', 'click exact visible label: Continue', " +
            "'fill empty field labelled: Search | query'. Open the Browser tab first. " +
            "All navigation is public HTTPS only. Click/fill require separate owner approval. " +
            "Form-submit, payment, purchase, delete and credential controls are blocked; forms are never submitted."

    private sealed interface Command {
        data class Navigate(val url: String) : Command
        data object Snapshot : Command
        data class Click(val label: String) : Command
        data class Fill(val label: String, val value: String) : Command
        data object Back : Command
    }

    override fun actionKindFor(task: BrainTask): ActionKind = when (parse(task.instruction)) {
        Command.Snapshot -> ActionKind.READ_LOCAL_FILE
        is Command.Navigate, Command.Back -> ActionKind.NAVIGATE_UI
        is Command.Click, is Command.Fill -> ActionKind.INTERACT_WITH_UI
        null -> throw IllegalArgumentException("Unsupported browser command.")
    }

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        when (parse(task.instruction)) {
            is Command.Click, is Command.Fill -> true
            else -> false
        }

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Android Browser Automation." }
        val command = parse(task.instruction) ?: throw IllegalArgumentException("Unsupported browser command.")
        if (requiresOwnerApproval(task) && !ownerApproved) {
            throw SecurityException("Owner approval is required for this browser interaction.")
        }
        val result = when (command) {
            is Command.Navigate -> BrowserAutomationSession.navigate(command.url)
            Command.Snapshot -> BrowserAutomationSession.snapshot()
            is Command.Click -> BrowserAutomationSession.clickExactVisibleLabel(command.label)
            is Command.Fill -> BrowserAutomationSession.fillUniqueEmptyField(command.label, command.value)
            Command.Back -> if (BrowserAutomationSession.goBack()) {
                "Verified: browser navigated back to ${BrowserAutomationSession.state.value.currentUrl}."
            } else {
                "Verified: browser history has no previous page; no navigation was performed."
            }
        }
        Result.success(result)
    } catch (error: Exception) {
        Result.failure(error)
    }

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        if (!output.startsWith("Verified:")) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((task.id + "\\u0000" + output).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return SkillExecutionProof(task.id, "android-browser:$digest", javaClass.name)
    }

    private fun parse(raw: String): Command? {
        val value = raw.trim()
        return when {
            value.equals("snapshot current page", ignoreCase = true) ||
                value.equals("inspect current page", ignoreCase = true) -> Command.Snapshot
            value.equals("browser back", ignoreCase = true) || value.equals("go back", ignoreCase = true) -> Command.Back
            value.startsWith("navigate to ", ignoreCase = true) ->
                Command.Navigate(value.substringAfter("navigate to ", "").trim()).takeIf { it.url.isNotBlank() }
            value.startsWith("click exact visible label:", ignoreCase = true) ->
                Command.Click(value.substringAfter(":", "").trim().removeSurrounding(""").removeSurrounding("'"))
                    .takeIf { it.label.isNotBlank() }
            value.startsWith("fill empty field labelled:", ignoreCase = true) -> {
                val payload = value.substringAfter(":", "").trim()
                val separator = payload.indexOf('|')
                if (separator <= 0) null else {
                    val label = payload.substring(0, separator).trim()
                    val text = payload.substring(separator + 1).trim()
                    Command.Fill(label, text).takeIf { label.isNotBlank() && text.isNotBlank() }
                }
            }
            else -> null
        }
    }
}
