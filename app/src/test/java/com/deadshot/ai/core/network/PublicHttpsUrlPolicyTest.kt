package com.deadshot.ai.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicHttpsUrlPolicyTest {
    @Test fun acceptsPublicHttpsHostsAndNormalizesMissingScheme() {
        assertTrue(PublicHttpsUrlPolicy.isAllowed("https://1.1.1.1/"))
        assertEquals(
            "https://1.1.1.1/",
            PublicHttpsUrlPolicy.normalizeAndValidate("1.1.1.1/")
        )
    }

    @Test fun rejectsCleartextCredentialsNonstandardPortsAndLocalHosts() {
        listOf(
            "http://1.1.1.1/",
            "https://user:pass@1.1.1.1/",
            "https://1.1.1.1:8443/",
            "https://localhost/",
            "https://printer.local/",
            "https://service.internal/"
        ).forEach { assertFalse(it, PublicHttpsUrlPolicy.isSyntacticallyAllowed(it)) }
    }

    @Test fun rejectsPrivateAndReservedIpLiterals() {
        listOf(
            "https://10.0.0.1/",
            "https://127.0.0.1/",
            "https://169.254.169.254/",
            "https://192.168.1.1/",
            "https://[::1]/",
            "https://[fc00::1]/"
        ).forEach { assertFalse(it, PublicHttpsUrlPolicy.isAllowed(it)) }
    }

    @Test fun rejectsMalformedUrls() {
        assertFalse(PublicHttpsUrlPolicy.isSyntacticallyAllowed("not a url"))
        assertFalse(PublicHttpsUrlPolicy.isSyntacticallyAllowed("https:///missing-host"))
    }
}
