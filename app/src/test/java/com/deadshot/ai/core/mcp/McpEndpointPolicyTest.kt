package com.deadshot.ai.core.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class McpEndpointPolicyTest {
    @Test fun permitsHttpsPublicServer() {
        assertEquals("https", McpEndpointPolicy.validate("https://1.1.1.1/mcp").protocol)
    }

    @Test fun rejectsAllCleartextHttpIncludingLoopback() {
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("http://127.0.0.1:8080/mcp")
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("http://10.0.0.2:8080/mcp")
        }
    }

    @Test fun rejectsLoopbackHttpsAndUrlCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("https://127.0.0.1/mcp")
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("https://user:secret@1.1.1.1/mcp")
        }
    }
}
