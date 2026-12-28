package com.deadshot.ai.core.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.deadshot.ai.core.telemetry.ExecutionClockStage
import com.deadshot.ai.core.telemetry.ExecutionTelemetry

/**
 * Owner-enabled bridge for supported, no-root Android accessibility actions.
 * No screen text is collected or persisted in the background. Screen
 * understanding must be explicit, foreground-visible and owner-requested.
 * Android secure windows and protected surfaces remain inaccessible.
 */
enum class AccessibilityDiagnosticAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, SCROLL_FORWARD, SCROLL_BACKWARD }

class DeadshotAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 120L
        }
        activeService = this
        serviceConnected = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no background screen scraping or event-content logging.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (activeService === this) activeService = null
        serviceConnected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        serviceConnected = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var serviceConnected: Boolean = false

        @Volatile
        private var activeService: DeadshotAccessibilityService? = null

        /**
         * Direct diagnostic actions only. Model-generated text cannot call this
         * method; the Security screen invokes it from an explicit owner tap.
         */
        fun performDiagnosticAction(
            context: Context,
            action: AccessibilityDiagnosticAction
        ): Boolean {
            if (!isConnected(context)) return false
            val service = activeService ?: return false
            return when (action) {
                AccessibilityDiagnosticAction.SCROLL_FORWARD ->
                    runCatching { scrollActiveWindow(service, true) }.getOrDefault(false)
                AccessibilityDiagnosticAction.SCROLL_BACKWARD ->
                    runCatching { scrollActiveWindow(service, false) }.getOrDefault(false)
                else -> {
                    val globalAction = when (action) {
                        AccessibilityDiagnosticAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
                        AccessibilityDiagnosticAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
                        AccessibilityDiagnosticAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
                        AccessibilityDiagnosticAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                        AccessibilityDiagnosticAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                        AccessibilityDiagnosticAction.SCROLL_FORWARD,
                        AccessibilityDiagnosticAction.SCROLL_BACKWARD -> return false
                    }
                    runCatching { service.performGlobalAction(globalAction) }.getOrDefault(false)
                }
            }
        }

        /**
         * Performs one exact-label click only after the host's per-action approval.
         * A changed foreground accessibility snapshot is required before success is reported.
         */
        suspend fun performOwnerApprovedTap(context: Context, exactLabel: String): String =
            withContext(Dispatchers.Main.immediate) {
                require(exactLabel.isNotBlank() && exactLabel.length <= MAX_NODE_TEXT_CHARS) {
                    "The requested tap label is empty or too long."
                }
                check(isConnected(context)) { "DEADSHOT Accessibility is not connected." }
                check(!isSensitiveActionLabel(exactLabel)) {
                    "This control is protected. DEADSHOT will not automate payment, account-security or destructive actions."
                }
                val service = activeService ?: error("DEADSHOT Accessibility service is unavailable.")
                val appResponseStartedAt = System.nanoTime()
                val before = inspectVisibleScreenText(context).orEmpty()
                check(before.startsWith("OWNER-REQUESTED FOREGROUND SCREEN TEXT")) {
                    "The foreground window does not expose verifiable text; the tap was not executed."
                }
                check(!isSensitiveFinancialScreen(before)) {
                    "UI automation is disabled on credential, banking, wallet and payment screens."
                }
                val root = service.rootInActiveWindow ?: error("The current foreground window exposes no accessibility tree.")
                val packageName = root.packageName?.toString().orEmpty()
                try {
                    check(packageName.isNotBlank()) { "The foreground app identity is unavailable; the tap was blocked." }
                    check(!isSensitiveAppPackage(packageName)) {
                        "UI automation is disabled inside financial, wallet and payment apps."
                    }
                    val matches = mutableListOf<AccessibilityNodeInfo>()
                    try {
                        collectExactLabelMatches(root, exactLabel, matches, intArrayOf(0))
                    } finally {
                        runCatching { root.recycle() }
                    }
                    if (matches.size != 1) {
                        matches.forEach { runCatching { it.recycle() } }
                        error(if (matches.isEmpty()) {
                            "No unique visible control matched '$exactLabel'. Nothing was tapped."
                        } else {
                            "More than one visible control matched '$exactLabel'. Nothing was tapped."
                        })
                    }
                    val target = matches.single()
                    val targetPackage = target.packageName?.toString().orEmpty()
                    val clicked = try {
                        check(!target.isPassword) { "Password and protected fields cannot be tapped by this skill." }
                        check(!isSensitiveAppPackage(targetPackage)) { "UI automation is disabled in this app." }
                        clickTargetOrClickableAncestor(target)
                    } finally {
                        runCatching { target.recycle() }
                    }
                    check(clicked) { "Android did not accept the exact-label tap." }
                    delay(ACTION_VERIFY_DELAY_MS)
                    val after = inspectVisibleScreenText(context).orEmpty()
                    check(after.startsWith("OWNER-REQUESTED FOREGROUND SCREEN TEXT") && after != before) {
                        "Android accepted the tap, but no foreground screen change could be verified. No follow-up action was run."
                    }
                    ExecutionTelemetry.record(
                        ExecutionClockStage.APP_RESPONSE,
                        ((System.nanoTime() - appResponseStartedAt) / 1_000_000L).coerceAtLeast(0L)
                    )
                    "Verified: tapped the unique visible control '$exactLabel'; foreground screen content changed."
                } catch (error: Throwable) {
                    runCatching { root.recycle() }
                    throw error
                }
            }

        /**
         * Types only into one already-focused, empty, non-sensitive editable field.
         * It never presses Enter, Send or any submit button.
         */
        suspend fun performOwnerApprovedTextEntry(context: Context, text: String): String =
            withContext(Dispatchers.Main.immediate) {
                require(text.isNotBlank() && text.length <= MAX_TEXT_ENTRY_CHARS) {
                    "Text is empty or exceeds the 500-character limit."
                }
                check(isConnected(context)) { "DEADSHOT Accessibility is not connected." }
                val service = activeService ?: error("DEADSHOT Accessibility service is unavailable.")
                val before = inspectVisibleScreenText(context).orEmpty()
                check(before.startsWith("OWNER-REQUESTED FOREGROUND SCREEN TEXT") && !isSensitiveFinancialScreen(before)) {
                    "Text entry is disabled when the foreground screen is protected or cannot be safely inspected."
                }
                val root = service.rootInActiveWindow ?: error("The current foreground window exposes no accessibility tree.")
                val packageName = root.packageName?.toString().orEmpty()
                val matches = mutableListOf<AccessibilityNodeInfo>()
                try {
                    check(packageName.isNotBlank()) { "The foreground app identity is unavailable; text entry was blocked." }
                    check(!isSensitiveAppPackage(packageName)) {
                        "Text entry is disabled inside financial, wallet and payment apps."
                    }
                    collectFocusedEditableNodes(root, matches, intArrayOf(0))
                } finally {
                    runCatching { root.recycle() }
                }
                if (matches.size != 1) {
                    matches.forEach { runCatching { it.recycle() } }
                    error(if (matches.isEmpty()) {
                        "No already-focused editable field was found. Focus a normal text field first; nothing was typed."
                    } else {
                        "More than one focused editable field was found. Nothing was typed."
                    })
                }
                val field = matches.single()
                try {
                    check(field.isVisibleToUser && field.isEnabled && field.isEditable && field.isFocused) {
                        "The target field is not a visible, enabled, focused text field."
                    }
                    check(!field.isPassword && !isSensitiveField(field)) {
                        "Password, PIN, OTP, verification, card and security fields are blocked."
                    }
                    check(field.text.isNullOrBlank()) {
                        "The focused field already contains text. DEADSHOT will not overwrite it."
                    }
                    val arguments = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                    }
                    check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
                        "Android rejected the text-entry action."
                    }
                } finally {
                    runCatching { field.recycle() }
                }
                delay(ACTION_VERIFY_DELAY_MS)
                val after = inspectVisibleScreenText(context).orEmpty()
                check(after.startsWith("OWNER-REQUESTED FOREGROUND SCREEN TEXT") && after.contains(text)) {
                    "Android accepted text entry, but the field did not expose the entered text for verification. It was not submitted."
                }
                "Verified: entered the requested text into the focused field. It was not submitted."
            }

        private fun collectExactLabelMatches(
            node: AccessibilityNodeInfo,
            exactLabel: String,
            matches: MutableList<AccessibilityNodeInfo>,
            count: IntArray
        ) {
            if (count[0] >= MAX_SCREEN_NODES || matches.size >= 2) return
            count[0] += 1
            if (node.isVisibleToUser && node.isEnabled && !node.isPassword) {
                val text = node.text?.toString()?.trim().orEmpty()
                val description = node.contentDescription?.toString()?.trim().orEmpty()
                if (text.equals(exactLabel, ignoreCase = true) ||
                    description.equals(exactLabel, ignoreCase = true)
                ) {
                    matches += AccessibilityNodeInfo.obtain(node)
                }
            }
            for (index in 0 until node.childCount) {
                if (count[0] >= MAX_SCREEN_NODES || matches.size >= 2) break
                val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                try {
                    collectExactLabelMatches(child, exactLabel, matches, count)
                } finally {
                    runCatching { child.recycle() }
                }
            }
        }

        private fun clickTargetOrClickableAncestor(target: AccessibilityNodeInfo): Boolean {
            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(target)
            repeat(MAX_CLICK_ANCESTORS) {
                val node = current ?: return false
                if (node.isVisibleToUser && node.isEnabled && node.isClickable) {
                    val accepted = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                        .getOrDefault(false)
                    runCatching { node.recycle() }
                    return accepted
                }
                val parent = runCatching { node.parent }.getOrNull()
                runCatching { node.recycle() }
                current = parent
            }
            current?.let { runCatching { it.recycle() } }
            return false
        }

        private fun collectFocusedEditableNodes(
            node: AccessibilityNodeInfo,
            matches: MutableList<AccessibilityNodeInfo>,
            count: IntArray
        ) {
            if (count[0] >= MAX_SCREEN_NODES || matches.size >= 2) return
            count[0] += 1
            if (node.isVisibleToUser && node.isEnabled && node.isEditable && node.isFocused &&
                !node.isPassword && !isSensitiveField(node)
            ) {
                matches += AccessibilityNodeInfo.obtain(node)
            }
            for (index in 0 until node.childCount) {
                if (count[0] >= MAX_SCREEN_NODES || matches.size >= 2) break
                val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                try {
                    collectFocusedEditableNodes(child, matches, count)
                } finally {
                    runCatching { child.recycle() }
                }
            }
        }

        private fun isSensitiveField(node: AccessibilityNodeInfo): Boolean {
            val hints = listOf(
                node.text?.toString().orEmpty(),
                node.contentDescription?.toString().orEmpty(),
                node.hintText?.toString().orEmpty(),
                node.viewIdResourceName.orEmpty()
            ).joinToString(" ").lowercase()
            return SENSITIVE_FIELD_TERMS.any { term -> hints.contains(term) }
        }

        private fun isSensitiveActionLabel(label: String): Boolean {
            val normalized = label.lowercase()
            return SENSITIVE_ACTION_TERMS.any { term -> normalized.contains(term) }
        }

        private fun isSensitiveFinancialScreen(screenText: String): Boolean {
            val normalized = screenText.lowercase()
            return SENSITIVE_SCREEN_TERMS.any { term -> normalized.contains(term) }
        }

        private fun isSensitiveAppPackage(packageName: String): Boolean {
            val normalized = packageName.lowercase()
            return SENSITIVE_APP_TERMS.any { term -> normalized.contains(term) }
        }

        /** Scroll only the first visible, enabled scroll container in the foreground window. */
        private fun scrollActiveWindow(service: DeadshotAccessibilityService, forward: Boolean): Boolean {
            val root = runCatching { service.rootInActiveWindow }.getOrNull() ?: return false
            return try {
                performScrollOnFirstContainer(root, forward)
            } finally {
                runCatching { root.recycle() }
            }
        }

        private fun performScrollOnFirstContainer(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
            if (node.isVisibleToUser && node.isEnabled && node.isScrollable) {
                val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (runCatching { node.performAction(action) }.getOrDefault(false)) return true
            }
            for (index in 0 until node.childCount) {
                val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                val handled = try {
                    performScrollOnFirstContainer(child, forward)
                } finally {
                    runCatching { child.recycle() }
                }
                if (handled) return true
            }
            return false
        }

 
        /**
         * Reads only accessible text from the current foreground window after an
         * exact owner command. Nothing is logged, saved or uploaded by this service.
         * Password fields are always excluded; secure windows may expose no root.
         */
        fun inspectVisibleScreenText(context: Context): String? {
            if (!isConnected(context)) return null
            val root = runCatching { activeService?.rootInActiveWindow }.getOrNull()
                ?: return "The current window exposes no readable accessibility tree. Secure or protected screens may block access."
            val output = StringBuilder()
            val seen = LinkedHashSet<String>()
            val count = intArrayOf(0)
            try {
                collectVisibleText(root, output, seen, count)
            } finally {
                runCatching { root.recycle() }
            }
            return if (output.isBlank()) {
                "No accessible text was exposed by the current window. This does not mean the screen is empty; secure surfaces, images and canvas-only content may not expose text."
            } else {
                "OWNER-REQUESTED FOREGROUND SCREEN TEXT (local accessibility data; not a screenshot or OCR):\n" +
                    output.toString().take(MAX_SCREEN_TEXT_CHARS)
            }
        }

        private fun collectVisibleText(
            node: AccessibilityNodeInfo,
            output: StringBuilder,
            seen: MutableSet<String>,
            count: IntArray
        ) {
            if (count[0] >= MAX_SCREEN_NODES || output.length >= MAX_SCREEN_TEXT_CHARS) return
            count[0] += 1

            if (!node.isPassword) {
                val text = node.text?.toString()?.trim().orEmpty()
                val description = node.contentDescription?.toString()?.trim().orEmpty()
                listOf(text, description).forEach { value ->
                    if (value.isNotBlank() && value.length <= MAX_NODE_TEXT_CHARS &&
                        seen.add(value) && output.length < MAX_SCREEN_TEXT_CHARS
                    ) {
                        output.appendLine(value)
                    }
                }
            }

            for (index in 0 until node.childCount) {
                if (count[0] >= MAX_SCREEN_NODES || output.length >= MAX_SCREEN_TEXT_CHARS) break
                val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                try {
                    collectVisibleText(child, output, seen, count)
                } finally {
                    runCatching { child.recycle() }
                }
            }
        }

        private const val ACTION_VERIFY_DELAY_MS = 350L
        private const val MAX_CLICK_ANCESTORS = 5
        private const val MAX_TEXT_ENTRY_CHARS = 500
        private val SENSITIVE_FIELD_TERMS = listOf(
            "password", "passcode", "pin", "otp", "one time code", "verification code",
            "security code", "card", "card number", "cvv", "cvc", "account number", "recovery code"
        )
        private val SENSITIVE_ACTION_TERMS = listOf(
            "payment", "pay", "pay now", "purchase", "buy now", "transfer", "withdraw",
            "delete", "remove", "uninstall", "reset", "revoke", "sign out", "log out", "factory reset", "confirm payment", "confirm purchase",
            "password", "passcode", "otp", "pin", "security code"
        )
        private val SENSITIVE_APP_TERMS = listOf(
            "bank", "wallet", "payment", "pay", "finance", "bkash", "nagad", "rocket", "upay",
            "paytm", "upi", "com.android.vending", "walletnfcrel"
        )
        private val SENSITIVE_SCREEN_TERMS = listOf(
            "password", "passcode", "pin", "otp", "one time code", "verification code", "security code", "card number",
            "cvv", "cvc", "bank", "wallet", "payment", "pay", "pay now", "transfer", "withdraw",
            "bkash", "nagad", "rocket", "upi"
        )
        private const val MAX_SCREEN_NODES = 180
        private const val MAX_NODE_TEXT_CHARS = 700
        private const val MAX_SCREEN_TEXT_CHARS = 6_000

        /** Android's installed-service inventory, independent of the enabled toggle. */
        fun isInstalled(context: Context): Boolean {
            val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return false
            return runCatching {
                manager.installedAccessibilityServiceList.any { entry ->
                    val resolved = entry.resolveInfo?.serviceInfo
                    resolved != null &&
                        resolved.packageName == context.packageName &&
                        resolved.name == DeadshotAccessibilityService::class.java.name
                }
            }.getOrDefault(false)
        }

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, DeadshotAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
        }

        /** Process-local liveness check; avoids a stale persisted "connected" flag. */
        fun isConnected(context: Context): Boolean =
            isEnabled(context) && serviceConnected && activeService != null
    }
}
