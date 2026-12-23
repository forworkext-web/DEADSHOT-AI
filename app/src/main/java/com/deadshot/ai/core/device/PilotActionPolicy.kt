package com.deadshot.ai.core.device

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRisk
import com.deadshot.ai.core.domain.ActionRiskPolicy

enum class PilotOperation { CLICK, TYPE_TEXT, SCROLL_FORWARD, SCROLL_BACKWARD }

data class PilotAction(
    val operation: PilotOperation,
    val exactText: String? = null,
    val viewId: String? = null,
    val text: String? = null
)

data class PilotActionCheck(
    val allowed: Boolean,
    val approvalRequired: Boolean,
    val risk: ActionRisk,
    val reason: String
)

/**
 * Typed, fail-closed contract for foreground Android UI automation.
 * Selectors must be exact and unambiguous; coordinates and model-authored
 * gestures are deliberately not accepted.
 */
object PilotActionPolicy {
    const val MAX_STEPS_PER_SESSION = 20
    const val MAX_TYPED_CHARS = 500
    const val MAX_SELECTOR_CHARS = 180

    private val blockedPackageFragments = setOf(
        "bank", "wallet", "paytm", "phonepe", "gpay", "authenticator",
        "password", "bitwarden", "1password", "keepass", "spay", "bkash", "nagad",
        "rocket", "upay", "paisa", "mfs", "financial", "money", "cash", "credit", "debit"
    )
    private val riskyControlWords = setOf(
        "send", "submit", "post", "publish", "share", "delete", "remove",
        "buy", "purchase", "pay", "transfer", "allow", "grant", "confirm",
        "অনুমোদন", "পাঠান", "পোস্ট", "মুছুন", "কিনুন", "পেমেন্ট"
    )
    private val secretPatterns = listOf(
        Regex("(?i)\\b(?:otp|one[- ]time password|pin|password|passcode)\\b"),
        Regex("\\b\\d{4,8}\\b"),
        Regex("\\b(?:\\d[ -]*?){13,19}\\b")
    )

    fun check(action: PilotAction, packageName: String?, ownerApproved: Boolean): PilotActionCheck {
        val pkg = packageName.orEmpty().lowercase()
        if (pkg.isBlank()) return blocked("Foreground package is unavailable.")
        if (blockedPackageFragments.any { it in pkg }) return blocked("Pilot is disabled in banking, wallet, authentication and password apps.")
        if (action.exactText.isNullOrBlank() == action.viewId.isNullOrBlank()) {
            return blocked("Provide exactly one exact-text or view-ID selector.")
        }
        val selector = action.exactText ?: action.viewId.orEmpty()
        if (selector.length > MAX_SELECTOR_CHARS || selector.any { it.isISOControl() }) {
            return blocked("Selector is invalid or too long.")
        }

        val kind = when (action.operation) {
            PilotOperation.TYPE_TEXT -> {
                val value = action.text.orEmpty()
                if (value.isBlank() || value.length > MAX_TYPED_CHARS || value.any { it == '\u0000' }) {
                    return blocked("Typed text is empty or exceeds the safe input limit.")
                }
                if (secretPatterns.any { it.containsMatchIn(value) }) {
                    return blocked("Text resembles a credential, verification code or payment-card number.")
                }
                ActionKind.SEND_MESSAGE // Typing into another app can create external effects.
            }
            PilotOperation.CLICK -> {
                val label = (action.exactText.orEmpty() + " " + action.viewId.orEmpty()).lowercase().replace(Regex("[_./-]+"), " ")
                if (riskyControlWords.any { it in label }) ActionKind.SEND_MESSAGE else ActionKind.NAVIGATE_UI
            }
            PilotOperation.SCROLL_FORWARD, PilotOperation.SCROLL_BACKWARD -> ActionKind.SCROLL_OR_SEARCH
        }
        val decision = ActionRiskPolicy.decision(kind)
        if (decision.required && !ownerApproved) {
            return PilotActionCheck(false, true, decision.risk, decision.reason)
        }
        return PilotActionCheck(true, decision.required, decision.risk, "Typed action passed policy checks.")
    }

    fun validateSessionStep(stepNumber: Int): Boolean =
        stepNumber in 1..MAX_STEPS_PER_SESSION

    private fun blocked(reason: String) =
        PilotActionCheck(false, true, ActionRisk.UNKNOWN, reason)
}
