package com.deadshot.ai.core.network

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicNetworkAddressPolicyTest {
    @Test fun rejectsAmbiguousLegacyNumericHostSpellings() {
        listOf("2130706433", "0x7f000001", "0x7f.0.0.1", "0177.0.0.1", "127.000.0.1", "999.1.1.1")
            .forEach { assertFalse("Expected $it to be rejected", PublicNetworkAddressPolicy.isCanonicalNumericHost(it)) }
        assertTrue(PublicNetworkAddressPolicy.isCanonicalNumericHost("127.0.0.1"))
        assertTrue(PublicNetworkAddressPolicy.isCanonicalNumericHost("example.com"))
    }

    @Test fun acceptsPublicIpv4AndIpv6Addresses() {
        assertTrue(PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName("1.1.1.1")))
        assertTrue(PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun rejectsPrivateLoopbackLinkLocalAndReservedIpv4Addresses() {
        listOf(
            "0.0.0.1", "10.0.0.1", "100.64.0.1", "127.0.0.1",
            "169.254.169.254", "172.16.0.1", "192.168.1.1",
            "198.18.0.1", "192.0.2.1", "198.51.100.1",
            "203.0.113.1", "192.88.99.1", "224.0.0.1", "240.0.0.1"
        ).forEach { host ->
            assertFalse("Expected $host to be blocked", PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName(host)))
        }
    }

    @Test fun rejectsIpv6LoopbackUniqueLocalDocumentationAndMappedAddresses() {
        listOf("::1", "fc00::1", "fd00::1", "2001:db8::1", "2001:0::1", "2002::1", "3fff::1", "64:ff9b::1", "::ffff:127.0.0.1").forEach { host ->
            assertFalse("Expected $host to be blocked", PublicNetworkAddressPolicy.isPublicAddress(InetAddress.getByName(host)))
        }
    }
}
