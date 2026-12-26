package com.deadshot.ai.core.workflow

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class GitHubAppDeviceFlowClientTest {
    private val authorization = GitHubDeviceAuthorization(
        deviceCode = "device-code-secret",
        userCode = "WDJB-MJHT",
        verificationUri = GitHubAppDeviceFlowClient.DEVICE_VERIFICATION_URI,
        expiresAtEpochMillis = 120_000L,
        pollingIntervalSeconds = 5L
    )

    @Test fun pendingThenSlowDownThenTokenHonorsServerInterval() = runBlocking {
        var now = 0L
        val waits = mutableListOf<Long>()
        var polls = 0
        val transport = object : GitHubAppDeviceFlowTransport {
            override fun requestDeviceCode(clientId: String) = authorization
            override fun pollForToken(clientId: String, deviceCode: String): GitHubDevicePollResponse {
                polls++
                return when (polls) {
                    1 -> GitHubDevicePollResponse(error = "authorization_pending")
                    2 -> GitHubDevicePollResponse(error = "slow_down")
                    else -> GitHubDevicePollResponse(accessToken = "ghu-test-token", expiresInSeconds = 28_800)
                }
            }
        }
        val client = GitHubAppDeviceFlowClient(
            clientId = "Iv1234567890",
            transport = transport,
            now = { now },
            wait = { millis -> waits += millis; now += millis }
        )
        val token = client.awaitAuthorization(authorization)
        assertEquals("ghu-test-token", token.accessToken)
        assertEquals(28_800_000L + now, token.expiresAtEpochMillis)
        assertEquals(listOf(5_000L, 5_000L, 10_000L), waits)
    }

    @Test fun deniedAuthorizationFailsClosed() = runBlocking {
        val transport = object : GitHubAppDeviceFlowTransport {
            override fun requestDeviceCode(clientId: String) = authorization
            override fun pollForToken(clientId: String, deviceCode: String) =
                GitHubDevicePollResponse(error = "access_denied")
        }
        val client = GitHubAppDeviceFlowClient("Iv1234567890", transport, now = { 0L }, wait = { _ -> })
        assertThrows(IOException::class.java) { runBlocking { client.awaitAuthorization(authorization) } }
        Unit
    }

    @Test fun tokenWithoutExpiryIsRejected() = runBlocking {
        val transport = object : GitHubAppDeviceFlowTransport {
            override fun requestDeviceCode(clientId: String) = authorization
            override fun pollForToken(clientId: String, deviceCode: String) =
                GitHubDevicePollResponse(accessToken = "ghu-test-token")
        }
        val client = GitHubAppDeviceFlowClient("Iv1234567890", transport, now = { 0L }, wait = { _ -> })
        assertThrows(IOException::class.java) { runBlocking { client.awaitAuthorization(authorization) } }
        Unit
    }

    @Test fun acceptsGitHubAppClientIdFormat() {
        GitHubAppDeviceFlowClient("Iv1.0123456789abcdef0123")
    }

    @Test fun invalidClientIdCannotStartFlow() {
        assertThrows(IllegalArgumentException::class.java) {
            GitHubAppDeviceFlowClient("not-configured")
        }
    }

    @Test fun verificationUriMustBeGitHubDeviceEndpoint() {
        val transport = object : GitHubAppDeviceFlowTransport {
            override fun requestDeviceCode(clientId: String) = authorization.copy(
                verificationUri = "https://attacker.example/device"
            )
            override fun pollForToken(clientId: String, deviceCode: String) =
                GitHubDevicePollResponse(error = "authorization_pending")
        }
        val client = GitHubAppDeviceFlowClient("Iv1234567890", transport, now = { 0L })
        assertThrows(IllegalArgumentException::class.java) { client.beginAuthorization() }
    }
}
