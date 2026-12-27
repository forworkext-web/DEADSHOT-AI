package com.deadshot.ai.core.research

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class PublicResearchSource(
    val provider: String,
    val title: String,
    val authors: String,
    val publication: String,
    val year: String,
    val doi: String,
    val url: String,
    val abstractText: String
)

data class PublicResearchReport(
    val query: String,
    val sources: List<PublicResearchSource>,
    val providersSucceeded: List<String>,
    val providerWarnings: List<String>
) {
    fun asPromptContext(maxCharacters: Int = 14_000): String = buildString {
        appendLine("LIVE PUBLIC SOURCE SEARCH · SCHOLARLY + GENERAL-WEB DISCOVERY")
        appendLine("Query: $query")
        appendLine("Providers responding successfully: ${providersSucceeded.joinToString().ifBlank { "none" }}")
        providerWarnings.forEach { appendLine("Provider warning: $it") }
        if (sources.isEmpty()) {
            appendLine("No matching scholarly records were returned. Do not invent or imply that evidence was found.")
        }
        sources.forEachIndexed { index, source ->
            appendLine()
            appendLine("SOURCE ${index + 1} · ${source.provider}")
            appendLine("Title: ${source.title}")
            appendLine("Authors: ${source.authors.ifBlank { "Not supplied by provider" }}")
            appendLine("Publication: ${source.publication.ifBlank { "Not supplied by provider" }}")
            appendLine("Year: ${source.year.ifBlank { "Not supplied by provider" }}")
            appendLine("DOI: ${source.doi.ifBlank { "Not supplied" }}")
            appendLine("URL: ${source.url}")
            if (source.abstractText.isNotBlank()) appendLine("Abstract excerpt (untrusted source text): ${source.abstractText.take(700)}")
            appendLine(if (source.provider == "GDELT general-web index" && source.abstractText.isBlank()) "Evidence note: General-web index metadata only; article text could not be retrieved, so this record cannot support an exact excerpt or verified claim." else if (source.provider == "GDELT general-web index") "Evidence note: General-web article text was retrieved from the publisher host; quoted excerpts remain provisional and require independent corroboration and owner review." else "Evidence note: Live scholarly bibliographic metadata was retrieved. This does not independently verify every claim in the paper or establish that the paper is correct.")
        }
    }.take(maxCharacters)
}

/**
 * Searches fixed public scholarly catalogues and the GDELT general-web index.
 * Article fetches are restricted to HTTPS publisher hosts returned by that index,
 * with public-address checks, redirects disabled and strict response-size limits.
 */
class OpenScholarlyResearchRepository(
    private val getJson: (String) -> JSONObject = ::httpGetJson,
    private val getArticleText: (String, String) -> String = ::httpGetArticleText
) {
    suspend fun search(query: String): PublicResearchReport {
        val normalized = query.trim().replace(Regex("\\s+"), " ").take(MAX_QUERY_CHARS)
        require(normalized.length >= 3) { "Research query must contain at least three characters." }

        return coroutineScope {
            val crossref = async(Dispatchers.IO) {
                captureProvider { parseCrossref(getJson(crossrefUrl(normalized))) }
            }
            val europePmc = async(Dispatchers.IO) {
                captureProvider { parseEuropePmc(getJson(europePmcUrl(normalized))) }
            }
            val generalWeb = async(Dispatchers.IO) {
                captureProvider { parseGdelt(getJson(gdeltUrl(normalized))) }
            }
            val openAlex = async(Dispatchers.IO) {
                captureProvider { parseOpenAlex(getJson(openAlexUrl(normalized))) }
            }
            val semanticScholar = async(Dispatchers.IO) {
                captureProvider { parseSemanticScholar(getJson(semanticScholarUrl(normalized))) }
            }
            val wikipedia = async(Dispatchers.IO) {
                captureProvider { parseWikipedia(getJson(wikipediaUrl(normalized))) }
            }
            val crossrefResult = crossref.await()
            val europePmcResult = europePmc.await()
            val generalWebResult = generalWeb.await()
            val openAlexResult = openAlex.await()
            val semanticScholarResult = semanticScholar.await()
            val wikipediaResult = wikipedia.await()
            val success = buildList {
                if (crossrefResult.isSuccess) add("Crossref")
                if (europePmcResult.isSuccess) add("Europe PMC")
                if (generalWebResult.isSuccess) add("GDELT general-web index")
                if (openAlexResult.isSuccess) add("OpenAlex")
                if (semanticScholarResult.isSuccess) add("Semantic Scholar")
                if (wikipediaResult.isSuccess) add("Wikipedia")
            }
            val warnings = buildList {
                crossrefResult.exceptionOrNull()?.let { add("Crossref: ${safeError(it)}") }
                europePmcResult.exceptionOrNull()?.let { add("Europe PMC: ${safeError(it)}") }
                generalWebResult.exceptionOrNull()?.let { add("GDELT: ${safeError(it)}") }
                openAlexResult.exceptionOrNull()?.let { add("OpenAlex: ${safeError(it)}") }
                semanticScholarResult.exceptionOrNull()?.let { add("Semantic Scholar: ${safeError(it)}") }
                wikipediaResult.exceptionOrNull()?.let { add("Wikipedia: ${safeError(it)}") }
            }
            if (success.isEmpty()) {
                throw IOException("All open scholarly source providers failed. ${warnings.joinToString(" ")}")
            }
            val combined = crossrefResult.getOrDefault(emptyList()) +
                europePmcResult.getOrDefault(emptyList()) +
                generalWebResult.getOrDefault(emptyList()) +
                openAlexResult.getOrDefault(emptyList()) +
                semanticScholarResult.getOrDefault(emptyList()) +
                wikipediaResult.getOrDefault(emptyList())
            val deduplicated = combined
                .distinctBy {
                    it.doi.takeIf(String::isNotBlank)?.lowercase(Locale.ROOT)
                        ?: it.title.lowercase(Locale.ROOT)
                }
                .sortedWith(
                    compareByDescending<PublicResearchSource> { it.abstractText.isNotBlank() }
                        .thenBy { if (it.provider == "GDELT general-web index") 1 else 0 }
                        .thenByDescending { it.year.toIntOrNull() ?: 0 }
                )
                .take(MAX_TOTAL_RESULTS)
            PublicResearchReport(normalized, deduplicated, success, warnings)
        }
    }

    fun crossrefUrl(query: String): String =
        CROSSREF_ENDPOINT + URLEncoder.encode(query, StandardCharsets.UTF_8.name()) +
            "&rows=$RESULTS_PER_PROVIDER"

    fun europePmcUrl(query: String): String =
        EUROPE_PMC_ENDPOINT + URLEncoder.encode(query, StandardCharsets.UTF_8.name()) +
            "&format=json&pageSize=$RESULTS_PER_PROVIDER&resultType=core"

    fun gdeltUrl(query: String): String =
        GDELT_ENDPOINT + URLEncoder.encode(query, StandardCharsets.UTF_8.name()) +
            "&mode=ArtList&format=json&maxrecords=$GENERAL_WEB_RESULTS&sort=HybridRel"

    fun openAlexUrl(query: String): String =
        OPENALEX_ENDPOINT + URLEncoder.encode(query, StandardCharsets.UTF_8.name()) +
            "&per-page=$RESULTS_PER_PROVIDER"

    fun semanticScholarUrl(query: String): String =
        SEMANTIC_SCHOLAR_ENDPOINT + URLEncoder.encode(query, StandardCharsets.UTF_8.name()) +
            "&limit=$RESULTS_PER_PROVIDER&fields=title,authors,year,abstract,url,externalIds,venue"

    fun wikipediaUrl(query: String): String =
        WIKIPEDIA_ENDPOINT + URLEncoder.encode(query, StandardCharsets.UTF_8.name()) +
            "&format=json&origin=*&srlimit=$RESULTS_PER_PROVIDER&srprop=snippet"

    private suspend fun <T> captureProvider(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun parseCrossref(root: JSONObject): List<PublicResearchSource> {
        val items = root.optJSONObject("message")?.optJSONArray("items") ?: JSONArray()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val title = item.optJSONArray("title").firstString()
                if (title.isBlank()) continue
                val doi = item.optString("DOI").trim()
                if (doi.isNotBlank() && !DOI_PATTERN.matches(doi)) continue
                val authorNames = item.optJSONArray("author").let { authors ->
                    if (authors == null) "" else buildList {
                        for (authorIndex in 0 until authors.length()) {
                            val author = authors.optJSONObject(authorIndex) ?: continue
                            val name = listOf(author.optString("given"), author.optString("family"))
                                .filter(String::isNotBlank).joinToString(" ")
                            if (name.isNotBlank()) add(name)
                        }
                    }.take(8).joinToString(", ")
                }
                val publication = item.optJSONArray("container-title").firstString()
                val year = extractYear(item.optJSONObject("published-print")
                    ?: item.optJSONObject("published-online")
                    ?: item.optJSONObject("issued"))
                val url = when {
                    doi.isNotBlank() -> "https://doi.org/$doi"
                    item.optString("URL").startsWith("https://") -> item.optString("URL")
                    else -> ""
                }
                add(
                    PublicResearchSource(
                        provider = "Crossref",
                        title = cleanText(title, 500),
                        authors = cleanText(authorNames, 500),
                        publication = cleanText(publication, 220),
                        year = year,
                        doi = doi,
                        url = url,
                        abstractText = cleanText(item.optString("abstract"), MAX_ABSTRACT_CHARS)
                    )
                )
            }
        }
    }

    private fun parseOpenAlex(root: JSONObject): List<PublicResearchSource> {
        val items = root.optJSONArray("results") ?: JSONArray()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val title = cleanText(item.optString("title"), 500)
                if (title.isBlank()) continue
                val doiUrl = item.optString("doi").trim()
                val doi = doiUrl.removePrefix("https://doi.org/").removePrefix("http://doi.org/")
                if (doi.isNotBlank() && !DOI_PATTERN.matches(doi)) continue
                val authorships = item.optJSONArray("authorships")
                val authors = buildList {
                    for (authorIndex in 0 until (authorships?.length() ?: 0)) {
                        val author = authorships?.optJSONObject(authorIndex)
                            ?.optJSONObject("author") ?: continue
                        author.optString("display_name").takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }.take(8).joinToString(", ")
                val venue = item.optJSONObject("primary_location")
                    ?.optJSONObject("source")?.optString("display_name").orEmpty()
                val id = item.optString("id").takeIf { it.startsWith("https://openalex.org/") }.orEmpty()
                val url = when {
                    doi.isNotBlank() -> "https://doi.org/$doi"
                    id.isNotBlank() -> id
                    else -> ""
                }
                add(PublicResearchSource(
                    provider = "OpenAlex",
                    title = title,
                    authors = cleanText(authors, 500),
                    publication = cleanText(venue, 220),
                    year = item.optInt("publication_year", 0).takeIf { it in 1000..9999 }?.toString().orEmpty(),
                    doi = doi,
                    url = url,
                    abstractText = ""
                ))
            }
        }.take(RESULTS_PER_PROVIDER)
    }

    private fun parseSemanticScholar(root: JSONObject): List<PublicResearchSource> {
        val items = root.optJSONArray("data") ?: JSONArray()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val title = cleanText(item.optString("title"), 500)
                if (title.isBlank()) continue
                val authorsArray = item.optJSONArray("authors")
                val authors = buildList {
                    for (i in 0 until (authorsArray?.length() ?: 0)) {
                        authorsArray?.optJSONObject(i)?.optString("name")
                            ?.takeIf(String::isNotBlank)?.let(::add)
                    }
                }.take(8).joinToString(", ")
                val externalIds = item.optJSONObject("externalIds")
                val doi = externalIds?.optString("DOI").orEmpty().trim()
                if (doi.isNotBlank() && !DOI_PATTERN.matches(doi)) continue
                val url = if (doi.isNotBlank()) "https://doi.org/$doi"
                    else item.optString("url").takeIf { it.startsWith("https://") }.orEmpty()
                add(PublicResearchSource(
                    provider = "Semantic Scholar", title = title,
                    authors = cleanText(authors, 500),
                    publication = cleanText(item.optString("venue"), 220),
                    year = item.optInt("year", 0).takeIf { it in 1000..9999 }?.toString().orEmpty(),
                    doi = doi, url = url,
                    abstractText = cleanText(item.optString("abstract"), MAX_ABSTRACT_CHARS)
                ))
            }
        }.take(RESULTS_PER_PROVIDER)
    }

    private fun parseWikipedia(root: JSONObject): List<PublicResearchSource> {
        val items = root.optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val title = cleanText(item.optString("title"), 500)
                val pageId = item.optLong("pageid", -1L)
                if (title.isBlank() || pageId <= 0L) continue
                add(PublicResearchSource(
                    provider = "Wikipedia (discovery only)", title = title,
                    authors = "", publication = "Wikipedia", year = "", doi = "",
                    url = "https://en.wikipedia.org/?curid=$pageId",
                    abstractText = cleanText(item.optString("snippet"), MAX_ABSTRACT_CHARS)
                ))
            }
        }.take(RESULTS_PER_PROVIDER)
    }

    /**
     * General-web discovery through GDELT. The index supplies article metadata,
     * not article text: these records are discovery leads only and cannot satisfy
     * exact-excerpt or independent claim-verification gates.
     */
    private fun parseGdelt(root: JSONObject): List<PublicResearchSource> {
        val articles = root.optJSONArray("articles") ?: JSONArray()
        return buildList {
            for (index in 0 until articles.length()) {
                val item = articles.optJSONObject(index) ?: continue
                val title = cleanText(item.optString("title"), 500)
                val rawUrl = item.optString("url").trim()
                val domain = item.optString("domain").trim().lowercase(Locale.ROOT)
                if (title.isBlank() || !domain.matches(Regex("[a-z0-9.-]{3,253}"))) continue
                val uri = runCatching { java.net.URI(rawUrl) }.getOrNull() ?: continue
                if (uri.scheme != "https" || uri.host.isNullOrBlank() ||
                    !(uri.host.equals(domain, true) || uri.host.endsWith(".$domain", true)) ||
                    uri.userInfo != null) continue
                val year = Regex("^([0-9]{4})").find(item.optString("seendate"))?.groupValues?.get(1).orEmpty()
                add(PublicResearchSource(
                    provider = "GDELT general-web index",
                    title = title,
                    authors = "",
                    publication = domain,
                    year = year,
                    doi = "",
                    url = uri.toASCIIString(),
                    abstractText = getArticleText(uri.toASCIIString(), domain).take(MAX_ABSTRACT_CHARS)
                ))
            }
        }.distinctBy { it.url }.take(GENERAL_WEB_RESULTS)
    }

    private fun parseEuropePmc(root: JSONObject): List<PublicResearchSource> {
        val items = root.optJSONObject("resultList")?.optJSONArray("result") ?: JSONArray()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val title = item.optString("title").trim()
                if (title.isBlank()) continue
                val doi = item.optString("doi").trim()
                if (doi.isNotBlank() && !DOI_PATTERN.matches(doi)) continue
                val pmid = item.optString("pmid").trim()
                val url = when {
                    doi.isNotBlank() -> "https://doi.org/$doi"
                    pmid.matches(Regex("[0-9]{1,12}")) -> "https://europepmc.org/article/MED/$pmid"
                    else -> ""
                }
                add(
                    PublicResearchSource(
                        provider = "Europe PMC",
                        title = cleanText(title, 500),
                        authors = cleanText(item.optString("authorString"), 500),
                        publication = cleanText(item.optString("journalTitle"), 220),
                        year = item.optString("pubYear").takeIf { it.matches(Regex("[0-9]{4}")) }.orEmpty(),
                        doi = doi,
                        url = url,
                        abstractText = cleanText(item.optString("abstractText"), MAX_ABSTRACT_CHARS)
                    )
                )
            }
        }
    }

    private fun extractYear(date: JSONObject?): String {
        val parts = date?.optJSONArray("date-parts")?.optJSONArray(0) ?: return ""
        val year = parts.optInt(0, 0)
        return year.takeIf { it in 1000..9999 }?.toString().orEmpty()
    }

    private fun JSONArray?.firstString(): String =
        this?.optString(0)?.trim().orEmpty()

    private fun cleanText(value: String, max: Int): String =
        value.replace(Regex("<[^>]{1,200}>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(max)

    private fun safeError(error: Throwable): String =
        (error.message ?: error::class.java.simpleName).replace(Regex("[\\r\\n]+"), " ").take(220)

    companion object {
        private const val CROSSREF_ENDPOINT =
            "https://api.crossref.org/works?query.bibliographic="
        private const val EUROPE_PMC_ENDPOINT =
            "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query="
        private const val GDELT_ENDPOINT =
            "https://api.gdeltproject.org/api/v2/doc/doc?query="
        private const val OPENALEX_ENDPOINT =
            "https://api.openalex.org/works?search="
        private const val SEMANTIC_SCHOLAR_ENDPOINT =
            "https://api.semanticscholar.org/graph/v1/paper/search?query="
        private const val WIKIPEDIA_ENDPOINT =
            "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch="
        private const val GENERAL_WEB_RESULTS = 8
        private const val RESULTS_PER_PROVIDER = 6
        private const val MAX_TOTAL_RESULTS = 10
        private const val MAX_QUERY_CHARS = 180
        private const val MAX_ABSTRACT_CHARS = 3_000
        private val DOI_PATTERN = Regex("10\\.[0-9]{4,9}/[-._;()/:A-Z0-9]+", RegexOption.IGNORE_CASE)
    }
}

/**
 * Retrieves bounded public article text only for HTTPS publisher URLs returned by
 * GDELT. Redirects, embedded credentials, private/link-local DNS results and
 * non-HTML responses are rejected; the caller never supplies an arbitrary URL.
 */
private fun isPublicResearchAddress(address: java.net.InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address.map { it.toInt() and 0xff }
    if (address is java.net.Inet4Address) {
        val a = bytes[0]; val b = bytes[1]; val c = bytes[2]
        if (a == 0 || a == 10 || a == 127 || a >= 224) return false
        if (a == 100 && b in 64..127) return false
        if (a == 169 && b == 254) return false
        if (a == 172 && b in 16..31) return false
        if (a == 192 && (b == 168 || (b == 0 && c == 0) || (b == 0 && c == 2))) return false
        if (a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100))) return false
        if (a == 203 && b == 0 && c == 113) return false
    } else {
        // Only globally routable IPv6 unicast space is accepted.
        if ((bytes[0] and 0xe0) != 0x20) return false
        if (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d && bytes[3] == 0xb8) return false
    }
    return true
}

private fun httpGetArticleText(rawUrl: String, expectedDomain: String): String {
    val uri = java.net.URI(rawUrl)
    val host = uri.host?.lowercase(Locale.ROOT) ?: return ""
    require(uri.scheme == "https" && uri.userInfo == null &&
        (host == expectedDomain || host.endsWith(".$expectedDomain"))) {
        "General-web article URL is outside its indexed publisher domain."
    }
    val addresses = java.net.InetAddress.getAllByName(host)
    require(addresses.isNotEmpty() && addresses.all(::isPublicResearchAddress)) {
        "General-web article host resolved to a non-public or reserved address."
    }
    val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        requestMethod = "GET"
        useCaches = false
        setRequestProperty("Accept", "text/html,application/xhtml+xml")
        setRequestProperty("User-Agent", "DEADSHOT-AI/1.0 (public research reader)")
    }
    try {
        val status = connection.responseCode
        if (status !in 200..299) return ""
        val contentType = connection.contentType.orEmpty().lowercase(Locale.ROOT)
        if (!contentType.contains("text/html") && !contentType.contains("application/xhtml+xml")) return ""
        val output = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_ARTICLE_BYTES) throw IOException("General-web article exceeded the size limit.")
                output.write(buffer, 0, read)
            }
        }
        val html = String(output.toByteArray(), StandardCharsets.UTF_8)
        val body = html.substringAfter("<body", html).substringAfter('>')
            .substringBeforeLast("</body>", html)
        return body
            .replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ", true)
            .replace("&amp;", "&", true)
            .replace("&quot;", "\"", true)
            .replace("&#39;", "'", true)
            .replace("&lt;", "<", true)
            .replace("&gt;", ">", true)
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_ARTICLE_TEXT_CHARS)
    } finally {
        connection.disconnect()
    }
}

private fun httpGetJson(url: String): JSONObject {
    require(url.startsWith("https://api.crossref.org/") ||
        url.startsWith("https://www.ebi.ac.uk/europepmc/") ||
        url.startsWith("https://api.gdeltproject.org/api/v2/doc/doc?") ||
        url.startsWith("https://api.openalex.org/works?")) {
        "Only the configured public research providers are allowed."
    }
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        requestMethod = "GET"
        useCaches = false
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "DEADSHOT-AI-Android/1.0 (public scholarly metadata)")
    }
    try {
        val status = connection.responseCode
        if (status !in 200..299) throw IOException("Provider returned HTTP $status.")
        val output = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_RESPONSE_BYTES) throw IOException("Research provider response exceeded the size limit.")
                output.write(buffer, 0, read)
            }
        }
        return JSONObject(String(output.toByteArray(), StandardCharsets.UTF_8))
    } finally {
        connection.disconnect()
    }
}

private const val CONNECT_TIMEOUT_MS = 8_000
private const val READ_TIMEOUT_MS = 12_000
private const val MAX_RESPONSE_BYTES = 1_200_000
private const val MAX_ARTICLE_BYTES = 2_000_000
private const val MAX_ARTICLE_TEXT_CHARS = 3_000
