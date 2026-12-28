package com.deadshot.ai.core.network

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Rejects DNS answers that route to private, local, reserved or special-purpose networks. */
object PublicNetworkAddressPolicy {
    /** Reject legacy numeric host spellings that different HTTP stacks may resolve differently. */
    fun isCanonicalNumericHost(host: String): Boolean {
        val value = host.trim().trim('[', ']').trimEnd('.')
        if (value.matches(Regex("(?i)^(?:0x[0-9a-f]+|[0-9]+)$"))) return false
        if (value.contains('.') && value.split('.').any { part ->
                part.startsWith("0x", ignoreCase = true) ||
                    (part.length > 1 && part.startsWith('0') && part.all(Char::isDigit))
            }) return false
        if (!value.matches(Regex("^[0-9.]+$"))) return true
        val octets = value.split('.')
        return octets.size == 4 && octets.all { part ->
            part.isNotEmpty() &&
                (part == "0" || !part.startsWith('0')) &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    fun resolvesOnlyToPublicAddresses(host: String): Boolean = runCatching {
        val normalized = host.trim().trim('[', ']').trimEnd('.')
        if (normalized.isBlank() || !isCanonicalNumericHost(normalized)) return false
        val addresses = InetAddress.getAllByName(normalized)
        addresses.isNotEmpty() && addresses.all(::isPublicAddress)
    }.getOrDefault(false)

    fun resolvesOnlyToLoopback(host: String): Boolean = runCatching {
        val normalized = host.trim().trim('[', ']').trimEnd('.')
        if (normalized.isBlank() || !isCanonicalNumericHost(normalized)) return false
        val addresses = InetAddress.getAllByName(normalized)
        addresses.isNotEmpty() && addresses.all { it.isLoopbackAddress }
    }.getOrDefault(false)

    fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) return false
        val bytes = address.address
        return when (address) {
            is Inet4Address -> {
                val a = bytes[0].toInt() and 0xff
                val b = bytes[1].toInt() and 0xff
                val c = bytes[2].toInt() and 0xff
                !(a == 0 || a == 10 || a == 100 && b in 64..127 || a == 127 ||
                    a == 169 && b == 254 || a == 172 && b in 16..31 ||
                    a == 192 && (b == 0 || b == 88 && c == 99 || b == 168) ||
                    a == 198 && b in 18..19 ||
                    a == 198 && b == 51 && c == 100 ||
                    a == 203 && b == 0 && c == 113 || a >= 224)
            }
            is Inet6Address -> {
                val first = bytes[0].toInt() and 0xff
                val second = bytes[1].toInt() and 0xff
                val third = bytes[2].toInt() and 0xff
                val fourth = bytes[3].toInt() and 0xff
                val mappedIpv4 = bytes.take(10).all { it.toInt() == 0 } &&
                    (bytes[10].toInt() and 0xff) == 0xff &&
                    (bytes[11].toInt() and 0xff) == 0xff
                val globalUnicast = first in 0x20..0x3f // 2000::/3 only
                val reserved2001Block = first == 0x20 && second == 0x01 && (third and 0xfe) == 0
                val documentation = first == 0x20 && second == 0x01 && third == 0x0d && fourth == 0xb8
                val deprecated6to4 = first == 0x20 && second == 0x02
                val documentation3fff = first == 0x3f && second == 0xff && (third and 0xf0) == 0
                globalUnicast && !mappedIpv4 && !reserved2001Block &&
                    !documentation && !deprecated6to4 && !documentation3fff
            }
            else -> false
        }
    }
}
