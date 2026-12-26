package com.deadshot.ai.core.media

import java.net.URI
import java.util.Locale

/**
 * Conservative eTLD+1 grouping for source independence checks. This prevents
 * sibling subdomains of one publisher from masquerading as independent sources.
 * The suffix list covers common multi-label public suffixes used by scholarly hosts.
 */
internal object EvidenceSourceHost {
    private val multiLabelPublicSuffixes = setOf(
        "ac.uk", "co.uk", "gov.uk", "org.uk",
        "com.au", "edu.au", "net.au", "org.au",
        "ac.nz", "co.nz", "org.nz",
        "co.in", "firm.in", "net.in", "org.in",
        "com.bd", "com.br", "com.cn", "com.hk", "com.my",
        "com.ph", "com.pk", "com.sg", "com.tr", "com.tw",
        "co.za", "com.za", "co.jp", "co.kr", "org.za",
        "ne.jp", "or.jp"
    )

    fun fromUrl(raw: String): String? = runCatching {
        if (raw.length > 2_048) return null
        val uri = URI(raw)
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.userInfo != null) return null
        val host = uri.host?.trimEnd('.')?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it.length <= 253 } ?: return null
        if (host == "doi.org" || host == "dx.doi.org") {
            val doiPrefix = uri.path.orEmpty().removePrefix("/").substringBefore('/')
            if (Regex("10\\.[0-9]{4,9}").matches(doiPrefix)) {
                return "doi-prefix:$doiPrefix"
            }
            return null
        }
        if (host.contains(':') || host.matches(Regex("[0-9.]+"))) return host
        val labels = host.split('.')
        if (labels.size <= 2) return host
        val suffix = labels.takeLast(2).joinToString(".")
        val publicSuffixLabelCount = if (suffix in multiLabelPublicSuffixes) 2 else 1
        labels.takeLast(minOf(labels.size, publicSuffixLabelCount + 1)).joinToString(".")
    }.getOrNull()
}
