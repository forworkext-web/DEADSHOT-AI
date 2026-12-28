package com.deadshot.ai.core.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeBrowserUrlPolicyTest {
    @Test fun allowsOnlyHttpsPublicHostSyntax() {
        assertTrue(SafeBrowserUrlPolicy.isSyntacticallySafe("https://example.com/path"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("http://example.com"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("file:///etc/passwd"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://user:pass@example.com"))
    }

    @Test fun rejectsLocalAndPrivateDestinations() {
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://localhost"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://127.0.0.1"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://10.0.0.5"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://192.168.1.1"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://router.local"))
        assertFalse(SafeBrowserUrlPolicy.isSyntacticallySafe("https://169.254.169.254"))
    }
}
