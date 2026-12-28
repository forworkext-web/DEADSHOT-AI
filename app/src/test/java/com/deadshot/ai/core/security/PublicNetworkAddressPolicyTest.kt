package com.deadshot.ai.core.security

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicNetworkAddressPolicyTest {
    @Test fun rejectsPrivateSharedDocumentationAndBenchmarkIpv4Ranges() {
        listOf(
            "10.0.0.1", "172.16.0.1", "192.168.1.1", "100.64.0.1", "169.254.1.1",
            "192.0.2.10", "198.18.0.1", "203.0.113.10", "224.0.0.1"
        ).forEach { assertFalse(it, PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName(it))) }
        assertTrue(PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName("8.8.8.8")))
    }

    @Test fun rejectsUniqueLocalAndDocumentationIpv6ButAllowsGlobalUnicast() {
        assertFalse(PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName("fc00::1")))
        assertFalse(PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName("2001:db8::1")))
        assertTrue(PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun remoteEndpointMustUseHttpsAndResolveOnlyToPublicAddresses() {
        try {
            PublicNetworkAddressPolicy.requirePublicEndpoint("https://127.0.0.1/mcp")
            throw AssertionError("Loopback HTTPS must be blocked for remote MCP.")
        } catch (_: IllegalArgumentException) { }
        PublicNetworkAddressPolicy.requirePublicEndpoint("https://8.8.8.8/mcp")
    }
}
