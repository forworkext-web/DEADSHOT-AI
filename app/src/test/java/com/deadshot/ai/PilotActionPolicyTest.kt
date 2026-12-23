package com.deadshot.ai

import com.deadshot.ai.core.device.PilotAction
import com.deadshot.ai.core.device.PilotActionPolicy
import com.deadshot.ai.core.device.PilotOperation
import org.junit.Assert.*
import org.junit.Test

class PilotActionPolicyTest {
    @Test fun requiresExactlyOneExactSelector() {
        assertFalse(PilotActionPolicy.check(PilotAction(PilotOperation.CLICK), "com.android.settings", false).allowed)
        assertFalse(PilotActionPolicy.check(PilotAction(PilotOperation.CLICK, exactText = "Wi-Fi", viewId = "id/wifi"), "com.android.settings", false).allowed)
        assertTrue(PilotActionPolicy.check(PilotAction(PilotOperation.CLICK, exactText = "Wi-Fi"), "com.android.settings", false).allowed)
    }

    @Test fun blocksFinancialAndCredentialApps() {
        for (pkg in listOf("com.phonepe.app", "com.google.android.apps.nbu.paisa.user", "com.example.passwordmanager")) {
            assertFalse(pkg, PilotActionPolicy.check(PilotAction(PilotOperation.SCROLL_FORWARD, exactText = "History"), pkg, true).allowed)
        }
    }

    @Test fun sensitiveClicksAndAllTypingNeedApproval() {
        val send = PilotAction(PilotOperation.CLICK, exactText = "Send message")
        assertTrue(PilotActionPolicy.check(send, "com.whatsapp", false).approvalRequired)
        assertFalse(PilotActionPolicy.check(send, "com.whatsapp", false).allowed)
        assertTrue(PilotActionPolicy.check(send, "com.whatsapp", true).allowed)
        val type = PilotAction(PilotOperation.TYPE_TEXT, exactText = "Message", text = "Hello")
        assertFalse(PilotActionPolicy.check(type, "com.whatsapp", false).allowed)
        assertTrue(PilotActionPolicy.check(type, "com.whatsapp", true).allowed)
    }

    @Test fun blocksCredentialLikeTextAndOversizedInput() {
        for (value in listOf("OTP 482913", "password is hunter2", "4111 1111 1111 1111", "x".repeat(501))) {
            assertFalse(PilotActionPolicy.check(PilotAction(PilotOperation.TYPE_TEXT, exactText = "Search", text = value), "com.android.settings", true).allowed)
        }
    }

    @Test fun boundsSessions() {
        assertTrue(PilotActionPolicy.validateSessionStep(1))
        assertTrue(PilotActionPolicy.validateSessionStep(20))
        assertFalse(PilotActionPolicy.validateSessionStep(21))
        assertFalse(PilotActionPolicy.validateSessionStep(0))
    }
}
