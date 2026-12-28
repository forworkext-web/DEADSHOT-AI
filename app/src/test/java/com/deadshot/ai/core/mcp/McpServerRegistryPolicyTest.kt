package com.deadshot.ai.core.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpServerRegistryPolicyTest {
    @Test fun acceptsTrustedHttpsEndpointAndNormalizesIt() {
        assertEquals("https://mcp.example.com/tools", McpServerRegistry.validateEndpoint("https://mcp.example.com/tools"))
    }

    @Test fun rejectsPlainHttpOutsideExplicitLoopback() {
        assertTrue(runCatching {
            McpServerRegistry.validateEndpoint("http://mcp.example.com/mcp")
        }.isFailure)
    }

    @Test fun loopbackHttpRequiresExplicitOptIn() {
        assertTrue(runCatching {
            McpServerRegistry.validateEndpoint("http://127.0.0.1:8080/mcp")
        }.isFailure)
        assertEquals(
            "http://127.0.0.1:8080/mcp",
            McpServerRegistry.validateEndpoint("http://127.0.0.1:8080/mcp", allowLoopbackHttp = true)
        )
    }

    @Test fun blocksPrivateAndSpecialIpv4Addresses() {
        listOf("10.0.0.8", "192.168.1.2", "172.20.0.4", "169.254.1.2", "127.0.0.2", "224.0.0.1")
            .forEach { host ->
                assertTrue(host, runCatching {
                    McpServerRegistry.validateEndpoint("https://$host/mcp")
                }.isFailure)
            }
    }

    @Test fun rejectsEmbeddedCredentialsAndPrivateNetworkSuffixes() {
        assertTrue(runCatching {
            McpServerRegistry.validateEndpoint("https://user:pass@mcp.example.com/tools")
        }.isFailure)
        assertTrue(runCatching {
            McpServerRegistry.validateEndpoint("https://controller.local/mcp")
        }.isFailure)
    }
}
