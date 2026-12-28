package com.deadshot.ai.core.skills

import android.content.Context
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.device.DeadshotAccessibilityService
import com.deadshot.ai.core.device.OwnerApprovedUiCommand
import com.deadshot.ai.core.device.OwnerApprovedUiCommandParser
import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.CancellationException

/**
 * Per-action owner-approved accessibility interaction. It can only tap one
 * exact visible label or type into one already-focused, empty, non-sensitive
 * field. It cannot submit, pay, delete, enter credentials or use coordinates.
 */
class OwnerApprovedUiInteractionSkill(context: Context) :
    DescribedDeadshotSkill,
    ApprovalAwareDeadshotSkill,
    ProofProvidingDeadshotSkill {

    private val appContext = context.applicationContext

    override val id: String = "owner_approved_ui_interaction"
    override val displayName: String = "Owner-approved Screen Interaction"
    override val actionKind: ActionKind = ActionKind.INTERACT_WITH_UI
    override val description: String =
        "Use only for an owner-requested foreground UI action. Exact formats: " +
            "'tap exact visible text: Settings' or 'type into focused field: hello'. " +
            "Every request requires a separate owner approval card. Tap must match one unique visible label. " +
            "Text entry is allowed only in one already-focused, empty, non-sensitive field and is never submitted. " +
            "Do not use for banking, wallet, payment, password, PIN, OTP, deletion, purchase or account-security actions. " +
            "Coordinates, arbitrary swipes and hidden/background interaction are not supported."

    override fun verifyExecutionEvidence(
        task: BrainTask,
        output: String
    ): com.deadshot.ai.core.brain.TaskExecutionProof? {
        if (task.skillId != id || !output.startsWith("Verified:")) return null
        return com.deadshot.ai.core.brain.TaskExecutionProof(
            level = com.deadshot.ai.core.brain.ExecutionProofLevel.ACTION_STATE_VERIFIED,
            evidenceReference = "android-accessibility:" + task.id,
            summary = output.take(500)
        )
    }

    override fun requiresOwnerApproval(task: BrainTask): Boolean = true

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> {
        if (!ownerApproved) return Result.failure(SecurityException("A separate owner approval is required for every UI interaction."))
        return try {
            require(task.skillId == id) { "Task skill ID does not match Owner-approved Screen Interaction." }
            val command = OwnerApprovedUiCommandParser.parse(task.instruction)
                ?: throw IllegalArgumentException("Unsupported UI interaction. Use an exact visible-label tap or focused-field text command.")
            check(DeadshotAccessibilityService.isInstalled(appContext)) {
                "DEADSHOT Accessibility Service is not installed."
            }
            check(DeadshotAccessibilityService.isEnabled(appContext) &&
                DeadshotAccessibilityService.isConnected(appContext)
            ) { "Owner-enabled DEADSHOT Accessibility is not connected. Enable it in Android Settings first." }

            val result = when (command) {
                is OwnerApprovedUiCommand.TapExactLabel ->
                    DeadshotAccessibilityService.performOwnerApprovedTap(appContext, command.label)
                is OwnerApprovedUiCommand.TypeIntoFocusedField ->
                    DeadshotAccessibilityService.performOwnerApprovedTextEntry(appContext, command.text)
            }
            Result.success(result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}
