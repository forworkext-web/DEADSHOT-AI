package com.deadshot.ai.core.network

import java.net.URI
import java.util.Locale

/** HTTPS-only URL policy shared by Android WebView navigation and resource interception. */
object PublicHttpsUrlPolicy {
    fun isSyntacticallyAllowed(value: String): Boolean = runCatching {
        val uri = URI(value)
        val host = uri.host?.lowercase(Locale.ROOT)?.trim('[', ']')?.trimEnd('.') ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.userInfo != null ||
            host.isBlank() || uri.port !in setOf(-1, 443) ||
            !PublicNetworkAddressPolicy.isCanonicalNumericHost(host)
        ) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".lan")
        ) return false
        val isIpLiteral = host.contains(":") || host.matches(Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$"))
        !isIpLiteral || PublicNetworkAddressPolicy.resolvesOnlyToPublicAddresses(host)
    }.getOrDefault(false)

    fun isAllowed(value: String): Boolean {
        if (!isSyntacticallyAllowed(value)) return false
        val host = runCatching { URI(value).host?.trim('[', ']') }.getOrNull() ?: return false
        return PublicNetworkAddressPolicy.resolvesOnlyToPublicAddresses(host)
    }

    fun normalizeAndValidate(value: String): String {
        val trimmed = value.trim()
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        require(isAllowed(candidate)) { "Only public HTTPS webpages are allowed in DEADSHOT Browser." }
        return candidate
    }
}
