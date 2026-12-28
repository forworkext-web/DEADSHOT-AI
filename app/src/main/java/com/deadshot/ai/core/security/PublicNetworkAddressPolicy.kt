package com.deadshot.ai.core.security

import java.net.InetAddress
import java.net.URI

/** Fail-closed DNS/IP policy for remote browser and MCP destinations. */
object PublicNetworkAddressPolicy {
    fun isPublicHost(host: String): Boolean = runCatching {
        val normalized = host.trim().trim('[', ']').trimEnd('.')
        require(normalized.isNotBlank())
        val resolved = InetAddress.getAllByName(normalized)
        resolved.isNotEmpty() && resolved.all(::isPublicAddress)
    }.getOrDefault(false)

    fun requirePublicHost(host: String) {
        require(isPublicHost(host)) { "The destination resolves to a private or special-purpose network address." }
    }

    fun requirePublicEndpoint(endpoint: String, allowLoopbackHttp: Boolean = false) {
        val uri = URI(endpoint)
        val host = uri.host?.trim('[', ']') ?: throw IllegalArgumentException("Endpoint host is invalid.")
        val normalized = host.lowercase().trimEnd('.')
        val loopbackName = normalized == "localhost" || normalized == "127.0.0.1" || normalized == "::1"
        if (uri.scheme == "http" && allowLoopbackHttp && loopbackName) {
            val resolved = InetAddress.getAllByName(normalized)
            require(resolved.isNotEmpty() && resolved.all { it.isLoopbackAddress }) {
                "Loopback HTTP endpoint did not resolve exclusively to loopback addresses."
            }
            return
        }
        require(uri.scheme == "https") { "Remote endpoints must use HTTPS." }
        requirePublicHost(normalized)
    }

    fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val bytes = address.address.map { it.toInt() and 0xff }
        if (bytes.size == 4) {
            val a = bytes[0]
            val b = bytes[1]
            val c = bytes[2]
            return when {
                a == 0 || a >= 224 -> false
                a == 100 && b in 64..127 -> false
                a == 192 && b == 0 && c in setOf(0, 2) -> false
                a == 192 && b == 88 && c == 99 -> false
                a == 198 && b in 18..19 -> false
                a == 198 && b == 51 && c == 100 -> false
                a == 203 && b == 0 && c == 113 -> false
                else -> true
            }
        }
        if (bytes.size == 16) {
            if (bytes.take(10).all { it == 0 } && bytes[10] == 255 && bytes[11] == 255) {
                val ipv4 = bytes.takeLast(4).map { it.toByte() }.toByteArray()
                return isPublicAddress(InetAddress.getByAddress(ipv4))
            }
            val first = bytes[0]
            if (first !in 0x20..0x3f) return false
            if (first == 0x20 && bytes[1] == 0x01 &&
                (bytes[2] == 0x0d && bytes[3] == 0xb8 || bytes[2] == 0x00 && bytes[3] == 0x00)
            ) return false
            if (first == 0x20 && bytes[1] == 0x02) return false
            return true
        }
        return false
    }
}
