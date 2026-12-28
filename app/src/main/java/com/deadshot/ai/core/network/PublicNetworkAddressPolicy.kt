package com.deadshot.ai.core.network

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Rejects DNS answers that route to private, local, reserved or special-purpose networks. */
object PublicNetworkAddressPolicy {
    fun resolvesOnlyToPublicAddresses(host: String): Boolean = runCatching {
        val normalized = host.trim().trim('[', ']').trimEnd('.')
        if (normalized.isBlank()) return false
        val addresses = InetAddress.getAllByName(normalized)
        addresses.isNotEmpty() && addresses.all(::isPublicAddress)
    }.getOrDefault(false)

    fun resolvesOnlyToLoopback(host: String): Boolean = runCatching {
        val normalized = host.trim().trim('[', ']').trimEnd('.')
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
                    a == 192 && (b == 0 || b == 168) ||
                    a == 198 && b in 18..19 ||
                    a == 198 && b == 51 && c == 100 ||
                    a == 203 && b == 0 && c == 113 || a >= 224)
            }
            is Inet6Address -> {
                val first = bytes[0].toInt() and 0xff
                val second = bytes[1].toInt() and 0xff
                val mappedIpv4 = bytes.take(10).all { it.toInt() == 0 } &&
                    (bytes[10].toInt() and 0xff) == 0xff &&
                    (bytes[11].toInt() and 0xff) == 0xff
                !mappedIpv4 && first != 0xfc && first != 0xfd &&
                    !(first == 0x20 && second == 0x01 &&
                        (bytes[2].toInt() and 0xff) == 0x0d &&
                        (bytes[3].toInt() and 0xff) == 0xb8)
            }
            else -> false
        }
    }
}
