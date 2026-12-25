package com.deadshot.ai.core.workflow

import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Public GitHub App device-flow response shown to the owner. Never persist device_code. */
data class GitHubDeviceAuthorization(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresAtEpochMillis: Long,
    val pollingIntervalSeconds: Long
)

/** Short-lived GitHub App user token. The app must install/authorize the GitHub App on the target repo. */
data class GitHubDeviceToken(val accessToken: String, val expiresAtEpochMillis: Long)

data class GitHubDevicePollResponse(
    val accessToken: String? = null,
    val expiresInSeconds: Long? = null,
    val error: String? = null
)

/** Injectable boundary keeps protocol handling testable without network access. */
interface GitHubAppDeviceFlowTransport {
    fun requestDeviceCode(clientId: String): GitHubDeviceAuthorization
    fun pollForToken(clientId: String, deviceCode: String): GitHubDevicePollResponse
}

/**
 * GitHub App OAuth device flow. No client secret is shipped in the Android APK.
 * GitHub App permissions are configured on GitHub; the owner must install the app
 * on forworkext-web/DEADSHOT-AI and grant Actions: write before dispatch can succeed.
 */
class GitHubAppDeviceFlowClient(
    private val clientId: String,
    private val transport: GitHubAppDeviceFlowTransport = GitHubAppDeviceFlowHttpTransport(),
    private val now: () -> Long = System::currentTimeMillis,
    private val wait: suspend (Long) -> Unit = { delay(it) }
) {
    init {
        require(clientId.matches(Regex("^(?:Iv1\\.[A-Za-z0-9]{8,96}|[A-Za-z0-9]{10,100})$"))) {
            "A valid GitHub App client ID must be configured before connecting GitHub."
        }
    }

    fun beginAuthorization(): GitHubDeviceAuthorization {
        val authorization = transport.requestDeviceCode(clientId)
        require(authorization.deviceCode.isNotBlank() && authorization.deviceCode.length <= 256)
        require(authorization.userCode.matches(Regex("[A-Z0-9-]{4,16}")))
        require(authorization.verificationUri == DEVICE_VERIFICATION_URI)
        require(authorization.expiresAtEpochMillis > now())
        require(authorization.pollingIntervalSeconds in 1L..60L)
        return authorization
    }

    /** Polls at GitHub's requested interval, honoring pending/slow_down/expiry and cancellation. */
    suspend fun awaitAuthorization(authorization: GitHubDeviceAuthorization): GitHubDeviceToken {
        require(authorization.verificationUri == DEVICE_VERIFICATION_URI)
        var intervalSeconds = authorization.pollingIntervalSeconds.coerceAtLeast(5L)
        while (now() < authorization.expiresAtEpochMillis) {
            wait(intervalSeconds * 1_000L)
            if (now() >= authorization.expiresAtEpochMillis) break
            val response = transport.pollForToken(clientId, authorization.deviceCode)
            response.accessToken?.takeIf(String::isNotBlank)?.let { token ->
                val expiresIn = response.expiresInSeconds
                    ?: throw IOException("GitHub did not return an expiry for its device-flow token.")
                require(expiresIn in 60L..86_400L) { "GitHub returned an unsafe token lifetime." }
                return GitHubDeviceToken(token, now() + expiresIn * 1_000L)
            }
            when (response.error) {
                "authorization_pending" -> Unit
                "slow_down" -> intervalSeconds = (intervalSeconds + 5L).coerceAtMost(60L)
                "access_denied" -> throw IOException("GitHub authorization was denied by the owner.")
                "expired_token" -> throw IOException("GitHub device code expired. Start a new connection.")
                "device_flow_disabled" -> throw IOException("Enable device flow in the GitHub App settings.")
                "incorrect_client_credentials" -> throw IOException("The configured GitHub App client ID is incorrect.")
                "incorrect_device_code" -> throw IOException("GitHub rejected the device authorization code.")
                null -> throw IOException("GitHub returned neither an access token nor a device-flow status.")
                else -> throw IOException("GitHub device authorization failed: ${response.error}.")
            }
        }
        throw IOException("GitHub device authorization expired. Start a new connection.")
    }

    companion object {
        const val DEVICE_VERIFICATION_URI = "https://github.com/login/device"
    }
}

private class GitHubAppDeviceFlowHttpTransport : GitHubAppDeviceFlowTransport {
    override fun requestDeviceCode(clientId: String): GitHubDeviceAuthorization {
        val json = post(
            "https://github.com/login/device/code",
            mapOf("client_id" to clientId)
        )
        val deviceCode = json.optString("device_code")
        val userCode = json.optString("user_code")
        val uri = json.optString("verification_uri")
        val expiresIn = json.optLong("expires_in", 0L)
        val interval = json.optLong("interval", 5L)
        if (deviceCode.isBlank() || userCode.isBlank() || expiresIn <= 0L ||
            uri != GitHubAppDeviceFlowClient.DEVICE_VERIFICATION_URI
        ) throw IOException("GitHub returned an invalid device authorization response.")
        return GitHubDeviceAuthorization(
            deviceCode, userCode, uri,
            System.currentTimeMillis() + expiresIn * 1_000L,
            interval.coerceAtLeast(5L)
        )
    }

    override fun pollForToken(clientId: String, deviceCode: String): GitHubDevicePollResponse {
        val json = post(
            "https://github.com/login/oauth/access_token",
            mapOf(
                "client_id" to clientId,
                "device_code" to deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
            )
        )
        return GitHubDevicePollResponse(
            accessToken = json.optString("access_token").takeIf(String::isNotBlank),
            expiresInSeconds = json.optLong("expires_in", 0L).takeIf { it > 0L },
            error = json.optString("error").takeIf(String::isNotBlank)
        )
    }

    private fun post(endpoint: String, fields: Map<String, String>): JSONObject {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
        }
        return try {
            val body = fields.entries.joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val payload = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IOException("GitHub OAuth endpoint returned HTTP $status.")
            runCatching { JSONObject(payload) }
                .getOrElse { throw IOException("GitHub OAuth endpoint returned invalid JSON.") }
        } finally {
            connection.disconnect()
        }
    }
}


/** Connects the device flow to the Android Keystore token provider used by the dispatcher. */
class GitHubAppConnectionCoordinator(
    private val deviceFlow: GitHubAppDeviceFlowClient,
    private val tokenStore: AndroidKeystoreGitHubTokenStore
) {
    fun begin(): GitHubDeviceAuthorization = deviceFlow.beginAuthorization()

    suspend fun complete(authorization: GitHubDeviceAuthorization): GitHubDeviceToken {
        val token = deviceFlow.awaitAuthorization(authorization)
        tokenStore.store(token.accessToken, token.expiresAtEpochMillis)
        return token
    }

    fun disconnect() = tokenStore.clear()
}
