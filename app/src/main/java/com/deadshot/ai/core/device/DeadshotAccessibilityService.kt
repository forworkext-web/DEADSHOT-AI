package com.deadshot.ai.core.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owner-enabled bridge for supported, no-root Android accessibility actions.
 * No screen text is collected or persisted in the background. Screen
 * understanding must be explicit, foreground-visible and owner-requested.
 * Android secure windows and protected surfaces remain inaccessible.
 */
enum class PilotExecutionResult {
    EXECUTED, NEEDS_APPROVAL, BLOCKED, NO_ACCESSIBLE_WINDOW,
    AMBIGUOUS_OR_MISSING_TARGET, TARGET_NOT_ACTIONABLE, ACTION_FAILED
}

enum class AccessibilityDiagnosticAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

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

    override fun onInterrupt() {
        stopPilotSession()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (activeService === this) activeService = null
        serviceConnected = false
        stopPilotSession()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        serviceConnected = false
        stopPilotSession()
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var serviceConnected: Boolean = false

        @Volatile
        private var activeService: DeadshotAccessibilityService? = null

        @Volatile
        private var pilotSessionActive: Boolean = false

        private val pilotSessionSteps = AtomicInteger(0)

        /** Starts a fresh bounded Pilot session; only one session may run at a time. */
        fun beginPilotSession(): Boolean {
            synchronized(this) {
                if (pilotSessionActive) return false
                pilotSessionSteps.set(0)
                pilotSessionActive = true
                return true
            }
        }

        /** STOP control: prevents every subsequent Pilot action immediately. */
        fun stopPilotSession() {
            pilotSessionActive = false
        }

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
            val globalAction = when (action) {
                AccessibilityDiagnosticAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
                AccessibilityDiagnosticAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
                AccessibilityDiagnosticAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
                AccessibilityDiagnosticAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                AccessibilityDiagnosticAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            }
            return runCatching { service.performGlobalAction(globalAction) }.getOrDefault(false)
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

        /**
         * Executes one typed Pilot step against the current foreground window.
         * Selectors are exact and unique; arbitrary coordinates and gestures are rejected.
         */
        fun performPilotAction(
            context: Context,
            action: PilotAction,
            ownerApproved: Boolean = false
        ): PilotExecutionResult {
            if (!isConnected(context) || !pilotSessionActive) return PilotExecutionResult.BLOCKED
            val step = pilotSessionSteps.incrementAndGet()
            if (!PilotActionPolicy.validateSessionStep(step)) {
                stopPilotSession()
                return PilotExecutionResult.BLOCKED
            }
            if (!pilotSessionActive) return PilotExecutionResult.BLOCKED
            val service = activeService ?: return PilotExecutionResult.BLOCKED
            val root = runCatching { service.rootInActiveWindow }.getOrNull()
                ?: return PilotExecutionResult.NO_ACCESSIBLE_WINDOW
            try {
                val check = PilotActionPolicy.check(action, root.packageName?.toString(), ownerApproved)
                if (!check.allowed) {
                    return if (check.approvalRequired) PilotExecutionResult.NEEDS_APPROVAL
                    else PilotExecutionResult.BLOCKED
                }
                val selector = action.exactText ?: action.viewId ?: return PilotExecutionResult.BLOCKED
                val matches = ArrayList<AccessibilityNodeInfo>(2)
                collectExactMatches(root, selector, action.viewId != null, matches)
                if (matches.size != 1) {
                    matches.forEach { runCatching { it.recycle() } }
                    return PilotExecutionResult.AMBIGUOUS_OR_MISSING_TARGET
                }
                val target = matches.single()
                try {
                    if (!target.isEnabled || !target.isVisibleToUser) return PilotExecutionResult.TARGET_NOT_ACTIONABLE
                    return when (action.operation) {
                        PilotOperation.CLICK -> {
                            if (!target.isClickable) PilotExecutionResult.TARGET_NOT_ACTIONABLE
                            else if (runCatching { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) PilotExecutionResult.EXECUTED
                            else PilotExecutionResult.ACTION_FAILED
                        }
                        PilotOperation.TYPE_TEXT -> {
                            if (!target.isEditable || target.isPassword) PilotExecutionResult.TARGET_NOT_ACTIONABLE
                            else {
                                val args = android.os.Bundle().apply {
                                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text)
                                }
                                if (runCatching { target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)) PilotExecutionResult.EXECUTED
                                else PilotExecutionResult.ACTION_FAILED
                            }
                        }
                        PilotOperation.SCROLL_FORWARD, PilotOperation.SCROLL_BACKWARD -> {
                            if (!target.isScrollable) PilotExecutionResult.TARGET_NOT_ACTIONABLE
                            else {
                                val command = if (action.operation == PilotOperation.SCROLL_FORWARD) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                                if (runCatching { target.performAction(command) }.getOrDefault(false)) PilotExecutionResult.EXECUTED
                                else PilotExecutionResult.ACTION_FAILED
                            }
                        }
                    }
                } finally {
                    runCatching { target.recycle() }
                }
            } finally {
                runCatching { root.recycle() }
            }
        }

        private fun collectExactMatches(
            node: AccessibilityNodeInfo,
            selector: String,
            byViewId: Boolean,
            matches: MutableList<AccessibilityNodeInfo>
        ) {
            if (matches.size > 1) return
            val actual = if (byViewId) node.viewIdResourceName.orEmpty()
                else node.text?.toString().orEmpty().ifBlank { node.contentDescription?.toString().orEmpty() }
            if (actual == selector && node.isVisibleToUser) matches += AccessibilityNodeInfo.obtain(node)
            for (index in 0 until node.childCount) {
                if (matches.size > 1) break
                val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                try {
                    collectExactMatches(child, selector, byViewId, matches)
                } finally {
                    runCatching { child.recycle() }
                }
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
