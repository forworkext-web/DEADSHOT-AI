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
    /** Exact tool names explicitly reviewed by the owner as read-only. */
    val readOnlyToolNames: Set<String> = emptySet()
)

/** Endpoint metadata is local; bearer tokens are encrypted with a per-server Android Keystore key. */
class McpServerRegistry(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun save(id: String, endpoint: String, bearerToken: String = "", allowLoopbackHttp: Boolean = false) {
        validateId(id)
        val safeEndpoint = validateEndpoint(endpoint, allowLoopbackHttp)
        require(bearerToken.length <= MAX_TOKEN_CHARS) { "MCP bearer token is too long." }
        val vault = SecureVault(aliasFor(id))
        val sealed = if (bearerToken.isBlank()) null else vault.encrypt(bearerToken.toByteArray(Charsets.UTF_8))
        val item = JSONObject()
            .put("id", id)
            .put("endpoint", safeEndpoint)
            .put("allow_loopback_http", allowLoopbackHttp)
        if (sealed != null) {
            item.put("iv", Base64.encodeToString(sealed.iv, Base64.NO_WRAP))
            item.put("token", Base64.encodeToString(sealed.ciphertext, Base64.NO_WRAP))
        }
        val all = readAll()
        val existing = all.optJSONObject(id)
        if (sealed == null) {
            existing?.optString("iv")?.takeIf { it.isNotBlank() }?.let { item.put("iv", it) }
            existing?.optString("token")?.takeIf { it.isNotBlank() }?.let { item.put("token", it) }
        }
        existing?.optJSONArray("read_only_tools")?.let { item.put("read_only_tools", it) }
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
        val readOnlyToolsJson = item.optJSONArray("read_only_tools")
        val readOnlyTools = (0 until (readOnlyToolsJson?.length() ?: 0))
            .map { readOnlyToolsJson!!.optString(it) }.toSet()
        return McpServerConfig(
            id, endpoint, token, item.optBoolean("allow_loopback_http", false),
            validateReadOnlyToolNames(readOnlyTools)
        )
    }

    @Synchronized
    fun setReadOnlyToolNames(id: String, names: Set<String>) {
        validateId(id)
        val normalized = validateReadOnlyToolNames(names)
        val all = readAll()
        val item = all.optJSONObject(id)
            ?: throw IllegalArgumentException("MCP server '$id' is not configured.")
        item.put("read_only_tools", org.json.JSONArray(normalized.sorted()))
        check(preferences.edit().putString(KEY_SERVERS, all.toString()).commit()) {
            "MCP read-only tool policy could not be saved."
        }
    }

    @Synchronized
    fun isReadOnlyTool(id: String, toolName: String): Boolean =
        get(id)?.readOnlyToolNames?.contains(toolName) == true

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

        fun validateReadOnlyToolNames(names: Set<String>): Set<String> {
            require(names.size <= 250) { "At most 250 MCP tools may be allowlisted." }
            val normalized = names.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            require(normalized.size == names.count { it.isNotBlank() }) {
                "MCP read-only tool names must be unique."
            }
            require(normalized.all { it.matches(Regex("^[A-Za-z0-9_.-]{1,100}$")) }) {
                "MCP read-only tool names contain an invalid identifier."
            }
            return normalized
        }

        /**
         * Re-resolve the configured host on the IO dispatcher immediately before connecting.
         * Reject mixed public/private answers as well as hosts that resolve only to local space.
         * Explicit loopback HTTP remains available only for the exact loopback hosts above.
         */
        fun validateResolvedEndpoint(
            endpoint: String,
            allowLoopbackHttp: Boolean = false,
            resolveHost: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) }
        ) {
            val uri = URI(validateEndpoint(endpoint, allowLoopbackHttp))
            val host = uri.host?.lowercase()?.trimEnd('.')
                ?: throw IllegalArgumentException("MCP endpoint host is invalid.")
            val addresses = resolveHost(host)
            require(addresses.isNotEmpty()) { "MCP endpoint did not resolve to an address." }
            val explicitLoopback = allowLoopbackHttp && uri.scheme == "http" &&
                host in setOf("localhost", "127.0.0.1", "::1")
            if (explicitLoopback) {
                require(addresses.all { it.isLoopbackAddress }) {
                    "The opted-in loopback MCP hostname resolved outside loopback."
                }
            } else {
                require(addresses.all(::isPublicAddress)) {
                    "MCP endpoint resolved to a private, local or special-purpose network address."
                }
            }
        }

        private fun isPublicAddress(address: InetAddress): Boolean {
            if (address.isAnyLocalAddress || address.isLoopbackAddress ||
                address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress
            ) return false
            val bytes = address.address
            if (bytes.size == 4) {
                val a = bytes[0].toInt() and 0xff
                val b = bytes[1].toInt() and 0xff
                val c = bytes[2].toInt() and 0xff
                return when {
                    a == 0 || a == 10 || a == 127 || a >= 224 -> false
                    a == 100 && b in 64..127 -> false // Shared address space (100.64/10).
                    a == 169 && b == 254 -> false
                    a == 172 && b in 16..31 -> false
                    a == 192 && (b == 0 || b == 168) -> false
                    a == 198 && b in 18..19 -> false
                    a == 198 && b == 51 && c == 100 -> false
                    a == 203 && b == 0 && c == 113 -> false
                    else -> true
                }
            }
            if (bytes.size == 16) {
                val first = bytes[0].toInt() and 0xff
                val second = bytes[1].toInt() and 0xff
                if ((first and 0xfe) == 0xfc) return false // IPv6 unique-local fc00/7.
                if (first == 0xfe && (second and 0xc0) == 0x80) return false // fe80/10.
                if (first == 0xff) return false
                if (bytes.take(10).all { it.toInt() == 0 } &&
                    bytes[10].toInt() == -1 && bytes[11].toInt() == -1
                ) {
                    val mapped = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                    return isPublicAddress(mapped)
                }
            }
            return true
        }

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
            if (host.matches(Regex("^\\\\d{1,3}(?:\\\\.\\\\d{1,3}){3}$"))) {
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
