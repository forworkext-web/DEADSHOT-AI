package com.deadshot.ai.core.media

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class WikimediaVisualCandidate(
    val title: String,
    val pageUrl: String,
    val imageUrl: String,
    val mimeType: String,
    val license: String,
    val licenseUrl: String,
    val artist: String,
    val credit: String,
    val usageTerms: String
)

data class WikimediaVisualImport(
    val candidate: WikimediaVisualCandidate,
    val asset: CreatorTrustedAssetRecord,
    val ownerReviewRequired: Boolean = true
)

/**
 * Read-only Wikimedia Commons discovery plus bounded download into the trusted
 * asset library. Every import remains UNREVIEWED: provider licence metadata is
 * provenance, not a legal decision or an owner clearance.
 */
class WikimediaCommonsAssetSource(
    private val getJson: (String) -> JSONObject = ::commonsGetJson,
    private val download: (String, File, Long) -> Unit = ::downloadCommonsImage
) {
    fun search(query: String, limit: Int = 5): List<WikimediaVisualCandidate> {
        val normalized = query.replace(Regex("\\s+"), " ").trim()
        require(normalized.length in 3..180) { "Commons visual search requires 3–180 characters." }
        require(limit in 1..10) { "Commons visual result limit must be 1–10." }
        val url = API_ENDPOINT +
            "&gsrsearch=" + enc("filetype:bitmap $normalized") +
            "&gsrnamespace=6&gsrlimit=$limit&inprop=url&prop=imageinfo&iiprop=url|extmetadata"
        val pages = getJson(url).optJSONObject("query")?.optJSONObject("pages")
            ?: return emptyList()
        val candidates = mutableListOf<WikimediaVisualCandidate>()
        val keys = pages.keys()
        while (keys.hasNext() && candidates.size < limit) {
            val page = pages.optJSONObject(keys.next()) ?: continue
            val image = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val imageUrl = image.optString("url")
            val mime = image.optString("mime").lowercase()
            val pageUrl = page.optString("canonicalurl")
            if (!isAllowedImageUrl(imageUrl) || !isSupportedMime(mime) || !isAllowedPageUrl(pageUrl)) continue
            val metadata = image.optJSONObject("extmetadata") ?: JSONObject()
            val license = clean(metadata.text("LicenseShortName"), 100)
            if (!isCommercialDerivativeLicense(license)) continue
            candidates += WikimediaVisualCandidate(
                title = clean(page.optString("title"), 300),
                pageUrl = pageUrl,
                imageUrl = imageUrl,
                mimeType = mime,
                license = license,
                licenseUrl = clean(metadata.text("LicenseUrl"), 500),
                artist = clean(metadata.text("Artist"), 600),
                credit = clean(metadata.text("Credit"), 600),
                usageTerms = clean(metadata.text("UsageTerms"), 600)
            )
        }
        return candidates.distinctBy { it.pageUrl }.take(limit)
    }

    /** Search Commons for actual video footage; returned files remain unreviewed until owner rights clearance. */
    fun searchVideos(query: String, limit: Int = 5): List<WikimediaVisualCandidate> {
        val normalized = query.replace(Regex("\\s+"), " ").trim()
        require(normalized.length in 3..180) { "Commons video search requires 3–180 characters." }
        require(limit in 1..10) { "Commons video result limit must be 1–10." }
        val url = API_ENDPOINT +
            "&gsrsearch=" + enc("filetype:video $normalized") +
            "&gsrnamespace=6&gsrlimit=$limit&inprop=url&prop=imageinfo&iiprop=url|extmetadata"
        val pages = getJson(url).optJSONObject("query")?.optJSONObject("pages")
            ?: return emptyList()
        val candidates = mutableListOf<WikimediaVisualCandidate>()
        val keys = pages.keys()
        while (keys.hasNext() && candidates.size < limit) {
            val page = pages.optJSONObject(keys.next()) ?: continue
            val media = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mediaUrl = media.optString("url")
            val mime = media.optString("mime").lowercase()
            val pageUrl = page.optString("canonicalurl")
            if (!isAllowedImageUrl(mediaUrl) || !isSupportedVideoMime(mime) || !isAllowedPageUrl(pageUrl)) continue
            val metadata = media.optJSONObject("extmetadata") ?: JSONObject()
            val license = clean(metadata.text("LicenseShortName"), 100)
            if (!isCommercialDerivativeLicense(license)) continue
            candidates += WikimediaVisualCandidate(
                title = clean(page.optString("title"), 300),
                pageUrl = pageUrl,
                imageUrl = mediaUrl,
                mimeType = mime,
                license = license,
                licenseUrl = clean(metadata.text("LicenseUrl"), 500),
                artist = clean(metadata.text("Artist"), 600),
                credit = clean(metadata.text("Credit"), 600),
                usageTerms = clean(metadata.text("UsageTerms"), 600)
            )
        }
        return candidates.distinctBy { it.pageUrl }.take(limit)
    }

    fun searchAndImportVideos(
        query: String,
        assetsRoot: File,
        limit: Int = 5,
        maxAssetBytes: Long = DEFAULT_MAX_ASSET_BYTES
    ): List<WikimediaVisualImport> {
        require(maxAssetBytes in 1_024L..DEFAULT_MAX_ASSET_BYTES) { "Asset size limit is outside the safe range." }
        val library = CreatorTrustedAssetLibrary(assetsRoot)
        return searchVideos(query, limit).mapNotNull { candidate ->
            val id = "commons_" + sha256(candidate.pageUrl).take(24)
            val existing = runCatching { library.record(id) }.getOrNull()
            if (existing != null) {
                library.resolve(id)
                return@mapNotNull WikimediaVisualImport(candidate, existing)
            }
            val extension = when (candidate.mimeType) {
                "video/webm" -> "webm"
                "video/mp4" -> "mp4"
                else -> return@mapNotNull null
            }
            val stagingParent = assetsRoot.parentFile ?: assetsRoot
            require(stagingParent.isDirectory || stagingParent.mkdirs()) {
                "Could not create the private Commons staging directory."
            }
            val staging = File(stagingParent, ".commons-$id.part.$extension")
            try {
                download(candidate.imageUrl, staging, maxAssetBytes)
                require(staging.isFile && staging.length() in 1..maxAssetBytes) {
                    "Commons video is empty or exceeds the configured download limit."
                }
                require(matchesVideoSignature(staging, candidate.mimeType)) {
                    "Downloaded Commons bytes do not match the declared video MIME type."
                }
                val provenance = buildString {
                    append("Wikimedia Commons video page: ").append(candidate.pageUrl)
                    append(" | provider licence: ").append(candidate.license)
                    if (candidate.licenseUrl.isNotBlank()) append(" | licence URL: ").append(candidate.licenseUrl)
                }
                val rightsEvidence = buildString {
                    append("PENDING OWNER REVIEW; provider metadata only. Licence: ").append(candidate.license)
                    if (candidate.licenseUrl.isNotBlank()) append("; licence URL: ").append(candidate.licenseUrl)
                    if (candidate.artist.isNotBlank()) append("; artist: ").append(candidate.artist)
                    if (candidate.credit.isNotBlank()) append("; credit: ").append(candidate.credit)
                    if (candidate.usageTerms.isNotBlank()) append("; usage terms: ").append(candidate.usageTerms)
                }.take(2_000)
                val asset = library.importAsset(
                    source = staging,
                    id = id,
                    sourceReference = provenance,
                    rights = CreatorAssetRights.UNREVIEWED,
                    licenseEvidence = rightsEvidence
                )
                WikimediaVisualImport(candidate, asset)
            } finally {
                staging.delete()
            }
        }
    }

    fun searchAndImport(
        query: String,
        projectId: String,
        assetsRoot: File,
        limit: Int = 5,
        maxAssetBytes: Long = DEFAULT_MAX_ASSET_BYTES
    ): List<WikimediaVisualImport> {
        require(projectId.matches(Regex("^[A-Za-z0-9._-]{4,64}$"))) { "Creator workflow ID is invalid." }
        require(maxAssetBytes in 1_024L..DEFAULT_MAX_ASSET_BYTES) { "Asset size limit is outside the safe range." }
        val library = CreatorTrustedAssetLibrary(assetsRoot)
        return search(query, limit).mapNotNull { candidate ->
            val id = "commons_" + sha256(candidate.pageUrl).take(24)
            val existing = runCatching { library.record(id) }.getOrNull()
            if (existing != null) {
                library.resolve(id)
                return@mapNotNull WikimediaVisualImport(candidate, existing)
            }
            val extension = when (candidate.mimeType) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> return@mapNotNull null
            }
            val stagingParent = assetsRoot.parentFile ?: assetsRoot
            require(stagingParent.isDirectory || stagingParent.mkdirs()) {
                "Could not create the private Commons staging directory."
            }
            val staging = File(stagingParent, ".commons-$id.part.$extension")
            try {
                download(candidate.imageUrl, staging, maxAssetBytes)
                require(staging.isFile && staging.length() in 1..maxAssetBytes) {
                    "Commons image is empty or exceeds the configured download limit."
                }
                require(matchesImageSignature(staging, candidate.mimeType)) {
                    "Downloaded Commons bytes do not match the declared image MIME type."
                }
                val provenance = buildString {
                    append("Wikimedia Commons page: ").append(candidate.pageUrl)
                    append(" | provider licence: ").append(candidate.license)
                    if (candidate.licenseUrl.isNotBlank()) append(" | licence URL: ").append(candidate.licenseUrl)
                }
                val rightsEvidence = buildString {
                    append("PENDING OWNER REVIEW; provider metadata only. Licence: ").append(candidate.license)
                    if (candidate.licenseUrl.isNotBlank()) append("; licence URL: ").append(candidate.licenseUrl)
                    if (candidate.artist.isNotBlank()) append("; artist: ").append(candidate.artist)
                    if (candidate.credit.isNotBlank()) append("; credit: ").append(candidate.credit)
                    if (candidate.usageTerms.isNotBlank()) append("; usage terms: ").append(candidate.usageTerms)
                }.take(2_000)
                val asset = library.importAsset(
                    source = staging,
                    id = id,
                    sourceReference = provenance,
                    rights = CreatorAssetRights.UNREVIEWED,
                    licenseEvidence = rightsEvidence
                )
                WikimediaVisualImport(candidate, asset)
            } finally {
                staging.delete()
            }
        }
    }

    private fun isCommercialDerivativeLicense(value: String): Boolean {
        val normalized = value.uppercase().replace(Regex("\\s+"), " ").trim()
        if (normalized.contains("-NC") || normalized.contains("-ND")) return false
        return normalized == "CC0" || normalized.startsWith("CC0 ") ||
            normalized.contains("PUBLIC DOMAIN") ||
            Regex("^CC BY(?:-SA)?(?: [0-9]+(?:\\.[0-9]+)?(?: [A-Z]+)?)?$").matches(normalized)
    }

    private fun isAllowedImageUrl(raw: String): Boolean = runCatching {
        val uri = URL(raw)
        uri.protocol.equals("https", true) &&
            uri.host.equals("upload.wikimedia.org", true) &&
            uri.userInfo == null && uri.port in setOf(-1, 443) &&
            uri.path.startsWith("/wikipedia/commons/")
    }.getOrDefault(false)

    private fun isAllowedPageUrl(raw: String): Boolean = runCatching {
        val uri = URL(raw)
        uri.protocol.equals("https", true) &&
            uri.host.equals("commons.wikimedia.org", true) &&
            uri.userInfo == null && uri.port in setOf(-1, 443) &&
            uri.path.startsWith("/wiki/")
    }.getOrDefault(false)

    private fun isSupportedMime(mime: String): Boolean =
        mime in setOf("image/jpeg", "image/png", "image/webp")

    private fun isSupportedVideoMime(mime: String): Boolean =
        mime in setOf("video/mp4", "video/webm")

    private fun matchesVideoSignature(file: File, mime: String): Boolean {
        val bytes = ByteArray(16).also { buffer -> file.inputStream().use { input -> input.read(buffer) } }
        return when (mime) {
            "video/webm" -> bytes.size >= 4 &&
                bytes.sliceArray(0..3).contentEquals(byteArrayOf(0x1a.toByte(), 0x45.toByte(), 0xdf.toByte(), 0xa3.toByte()))
            "video/mp4" -> bytes.size >= 8 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp"
            else -> false
        }
    }

    private fun matchesImageSignature(file: File, mime: String): Boolean {
        val bytes = ByteArray(16).also { buffer -> file.inputStream().use { input -> input.read(buffer) } }
        return when (mime) {
            "image/jpeg" -> bytes.size >= 3 && bytes[0] == 0xff.toByte() &&
                bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()
            "image/png" -> bytes.size >= 8 && bytes.sliceArray(0..7).contentEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
            )
            "image/webp" -> bytes.size >= 12 &&
                String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
            else -> false
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun clean(value: String, max: Int): String =
        value.replace(Regex("<[^>]{1,300}>"), " ")
            .replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&")
            .replace(Regex("\\s+"), " ").trim().take(max)

    private fun JSONObject.text(key: String): String =
        optJSONObject(key)?.optString("value").orEmpty()

    private companion object {
        const val API_ENDPOINT =
            "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search"
        const val DEFAULT_MAX_ASSET_BYTES = 25L * 1024L * 1024L
    }
}

private fun commonsGetJson(raw: String): JSONObject {
    require(raw.startsWith("https://commons.wikimedia.org/w/api.php?")) {
        "Only the configured Wikimedia Commons API endpoint is allowed."
    }
    val connection = (URL(raw).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 8_000
        readTimeout = 12_000
        requestMethod = "GET"
        useCaches = false
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "DEADSHOT-AI-Android/1.0 (Commons visual asset sourcing)")
    }
    try {
        val status = connection.responseCode
        if (status !in 200..299) throw java.io.IOException("Wikimedia Commons returned HTTP $status.")
        val bytes = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 1_500_000) { "Wikimedia Commons metadata response exceeded the size limit." }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        return JSONObject(String(bytes, StandardCharsets.UTF_8))
    } finally {
        connection.disconnect()
    }
}

private fun downloadCommonsImage(raw: String, destination: File, maxBytes: Long) {
    val uri = URL(raw)
    require(uri.protocol.equals("https", true) && uri.host.equals("upload.wikimedia.org", true) &&
        uri.userInfo == null && uri.port in setOf(-1, 443) &&
        uri.path.startsWith("/wikipedia/commons/")) {
        "External image URL is outside the approved Wikimedia Commons media host."
    }
    val connection = (uri.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 20_000
        requestMethod = "GET"
        useCaches = false
        setRequestProperty("User-Agent", "DEADSHOT-AI-Android/1.0 (Commons visual asset sourcing)")
    }
    try {
        val status = connection.responseCode
        if (status !in 200..299) throw java.io.IOException("Wikimedia Commons image download returned HTTP $status.")
        val declared = connection.contentLengthLong
        require(declared == -1L || declared in 1L..maxBytes) { "Wikimedia Commons image exceeds the configured download limit." }
        val parent = destination.parentFile ?: error("Invalid image staging path.")
        require(parent.exists() || parent.mkdirs()) { "Could not create image staging directory." }
        connection.inputStream.use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "Wikimedia Commons image exceeded the download limit." }
                    output.write(buffer, 0, count)
                }
                output.fd.sync()
            }
        }
    } finally {
        connection.disconnect()
    }
}
