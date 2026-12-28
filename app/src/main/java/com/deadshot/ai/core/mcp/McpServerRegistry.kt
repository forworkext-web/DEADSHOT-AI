package com.deadshot.ai.core.mcp

import android.content.Context
import android.util.Base64
import com.deadshot.ai.core.security.SecureVault
import java.net.URI
import java.net.InetAddress
import org.json.JSONObject

data class McpServerConfig(
    val id: String,
    val endpoint: String,
    val bearerToken: String?,
    val allowLoopbackHttp: Boolean,
    val enabled: Boolean = true
)

/** Endpoint metadata is local; bearer tokens are encrypted with a per-server Android Keystore key. */
class McpServerRegistry(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun save(id: String, endpoint: String, bearerToken: String = "", allowLoopbackHttp: Boolean = false, enabled: Boolean = true) {
        validateId(id)
        val safeEndpoint = validateEndpoint(endpoint, allowLoopbackHttp)
        require(bearerToken.length <= MAX_TOKEN_CHARS) { "MCP bearer token is too long." }
        val vault = SecureVault(aliasFor(id))
        val sealed = if (bearerToken.isBlank()) null else vault.encrypt(bearerToken.toByteArray(Charsets.UTF_8))
        val item = JSONObject()
            .put("id", id)
            .put("endpoint", safeEndpoint)
            .put("allow_loopback_http", allowLoopbackHttp)
            .put("enabled", enabled)
        if (sealed != null) {
            item.put("iv", Base64.encodeToString(sealed.iv, Base64.NO_WRAP))
            item.put("token", Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP))
        }
        val all = readAll()
        all.put(id, item)
        check(preferences.edit().putString(KEY_SERVERS, all.toString()).commit()) {
            "MCP server settings could not be saved."
        }
    }

    @Synchronized
    fun listServerIds(): List<String> = readAll().keys().asSequence().toList().sorted()

    @Synchronized
    fun get(id: String): McpServerConfig? {
        validateId(id)
        val item = readAll().optJSONObject(id) ?: return null
        val endpoint = validateEndpoint(item.optString("endpoint"), item.optBoolean("allow_loopback_http", false))
        val token = if (item.has("iv") && item.has("token")) {
            val sealed = SecureVault.SealedValue(
                Base64.decode(item.getString("iv"), Base64.NO_WRAP),
                Base64.decode(item.getString("token"), Base64.NO_WRAP)
            )
            String(SecureVault(aliasFor(id)).decrypt(sealed), Charsets.UTF_8)
        } else null
        return McpServerConfig(id, endpoint, token, item.optBoolean("allow_loopback_http", false), item.optBoolean("enabled", true))
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) {
        validateId(id)
        val all = readAll()
        val item = all.optJSONObject(id) ?: throw IllegalArgumentException("MCP server '$id' is not configured.")
        item.put("enabled", enabled)
        check(preferences.edit().putString(KEY_SERVERS, all.toString()).commit()) {
            "MCP connector state could not be updated."
        }
    }

    @Synchronized
    fun remove(id: String) {
        validateId(id)
        val all = readAll()
        all.remove(id)
        check(preferences.edit().putString(KEY_SERVERS, all.toString()).commit()) {
            "MCP server settings could not be removed."
        }
    }

    private fun readAll(): JSONObject =
        runCatching { JSONObject(preferences.getString(KEY_SERVERS, "{}").orEmpty()) }.getOrDefault(JSONObject())

    private fun aliasFor(id: String) = "deadshot.mcp.$id.v1"

    private fun validateId(id: String) {
        require(id.matches(Regex("^[a-z][a-z0-9_-]{1,39}$"))) {
            "MCP server ID must be 2–40 lowercase letters, digits, '_' or '-'."
        }
    }

    companion object {
        private const val PREFERENCES = "deadshot_mcp_servers"
        private const val KEY_SERVERS = "servers"
        private const val MAX_TOKEN_CHARS = 4_096

        fun validateEndpoint(endpoint: String, allowLoopbackHttp: Boolean = false): String {
            require(endpoint.length in 12..2_048) { "MCP endpoint URL is empty or too long." }
            val uri = URI(endpoint.trim())
            val host = uri.host?.lowercase()?.trimEnd('.') ?: throw IllegalArgumentException("MCP endpoint host is invalid.")
            require(uri.userInfo == null && uri.fragment == null) {
                "Credentials and fragments must not be embedded in the MCP URL."
            }
            val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1"
            require(uri.scheme == "https" || (allowLoopbackHttp && isLoopback && uri.scheme == "http")) {
                "MCP endpoints must use HTTPS. Plain HTTP is allowed only for explicitly enabled loopback services."
            }
            require(!host.endsWith(".local") && !host.endsWith(".lan") && !host.endsWith(".internal")) {
                "Private-network MCP hostnames are blocked. Use a trusted HTTPS endpoint or explicit loopback service."
            }
            if (host.matches(Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$"))) {
                val octets = host.split('.').map { it.toIntOrNull() ?: -1 }
                require(octets.all { it in 0..255 }) { "MCP endpoint IPv4 address is invalid." }
                val privateAddress = octets[0] == 10 || octets[0] == 127 || octets[0] == 0 ||
                    (octets[0] == 192 && octets[1] == 168) ||
                    (octets[0] == 172 && octets[1] in 16..31) ||
                    (octets[0] == 169 && octets[1] == 254) || octets[0] >= 224
                require(!privateAddress || (allowLoopbackHttp && isLoopback && uri.scheme == "http")) {
                    "Private or special-purpose MCP IP addresses are blocked."
                }
            }
            if (host.contains(":")) {
                val address = InetAddress.getByName(host.trim('[', ']'))
                require(!address.isAnyLocalAddress && !address.isLoopbackAddress &&
                    !address.isLinkLocalAddress && !address.isSiteLocalAddress &&
                    !address.isMulticastAddress
                ) { "Private or special-purpose MCP IPv6 addresses are blocked." }
            }
            return uri.toASCIIString()
        }
    }
}
