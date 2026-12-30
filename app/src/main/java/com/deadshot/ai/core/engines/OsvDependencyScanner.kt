package com.deadshot.ai.core.engines

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A resolved Maven dependency; source version must come from a lock or build report. */
data class EngineMavenDependency(
    val group: String,
    val artifact: String,
    val version: String
) {
    init {
        require(IDENTIFIER.matches(group) && IDENTIFIER.matches(artifact)) {
            "Maven group and artifact must be simple, explicit coordinates."
        }
        require(VERSION.matches(version)) {
            "Dependency version must be pinned; ranges, dynamic versions and placeholders are not accepted."
        }
    }

    val osvPackageName: String get() = "$group:$artifact"

    companion object {
        private val IDENTIFIER = Regex("^[A-Za-z0-9_.-]{1,160}$")
        private val VERSION = Regex("^(?!.*(?:SNAPSHOT|latest))(?!.*\\+$)[A-Za-z0-9][A-Za-z0-9_.+\\-]{0,99}$", RegexOption.IGNORE_CASE)

        fun parse(coordinate: String): EngineMavenDependency {
            val parts = coordinate.trim().split(':')
            require(parts.size == 3) {
                "Use an exact group:artifact:version coordinate (no classifier or version range)."
            }
            return EngineMavenDependency(parts[0], parts[1], parts[2])
        }
    }
}

data class OsvVulnerabilityId(val id: String, val modified: String?)
data class OsvDependencyFinding(
    val dependency: EngineMavenDependency,
    val vulnerabilities: List<OsvVulnerabilityId>
)
data class OsvDependencyScanReport(
    val scannedCount: Int,
    val findings: List<OsvDependencyFinding>,
    val queriedAtEpochMillis: Long
) {
    val vulnerableCount: Int get() = findings.count { it.vulnerabilities.isNotEmpty() }
    val vulnerabilityCount: Int get() = findings.sumOf { it.vulnerabilities.size }
}

/** Injectable transport keeps the OSV response mapping independently testable. */
fun interface OsvQueryBatchTransport {
    suspend fun query(dependencies: List<EngineMavenDependency>): List<List<OsvVulnerabilityId>>
}

class OsvDependencyScanner(
    private val transport: OsvQueryBatchTransport = HttpOsvQueryBatchTransport(),
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun scan(dependencies: List<EngineMavenDependency>): OsvDependencyScanReport {
        require(dependencies.isNotEmpty() && dependencies.size <= MAX_DEPENDENCIES) {
            "Provide between 1 and $MAX_DEPENDENCIES pinned Maven dependencies."
        }
        val unique = dependencies.distinctBy { "${it.group}:${it.artifact}:${it.version}" }
        val results = unique.chunked(MAX_QUERY_BATCH_SIZE).flatMap { batch ->
            transport.query(batch).also { batchResults ->
                require(batchResults.size == batch.size) {
                    "OSV batch response count did not match the submitted dependency inventory."
                }
            }
        }
        val findings = unique.mapIndexed { index, dependency ->
            OsvDependencyFinding(
                dependency,
                results[index].distinctBy { it.id }.sortedBy { it.id }
            )
        }
        return OsvDependencyScanReport(unique.size, findings, now())
    }

    companion object {
        const val MAX_DEPENDENCIES = 500
        const val MAX_QUERY_BATCH_SIZE = 100
    }
}

private class HttpOsvQueryBatchTransport : OsvQueryBatchTransport {
    override suspend fun query(
        dependencies: List<EngineMavenDependency>
    ): List<List<OsvVulnerabilityId>> = withContext(Dispatchers.IO) {
        require(dependencies.isNotEmpty() && dependencies.size <= OsvDependencyScanner.MAX_QUERY_BATCH_SIZE)
        withTimeout(25_000L) {
            val queries = JSONArray()
            dependencies.forEach { dependency ->
                queries.put(
                    JSONObject()
                        .put("package", JSONObject()
                            .put("name", dependency.osvPackageName)
                            .put("ecosystem", "Maven"))
                        .put("version", dependency.version)
                )
            }
            val body = JSONObject().put("queries", queries).toString().toByteArray(Charsets.UTF_8)
            require(body.size <= MAX_REQUEST_BYTES) { "OSV dependency query exceeds the request size limit." }

            val connection = (URL(OSV_QUERY_BATCH_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "DEADSHOT-AI-EngineForge/1.0")
                setFixedLengthStreamingMode(body.size)
            }
            try {
                connection.outputStream.use { it.write(body) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.use(::readBoundedUtf8).orEmpty()
                if (code !in 200..299) {
                    throw IOException("OSV querybatch returned HTTP $code: ${response.take(512)}")
                }
                val root = JSONObject(response)
                val array = root.getJSONArray("results")
                require(array.length() == dependencies.size) {
                    "OSV querybatch returned an unexpected number of result records."
                }
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index)
                            ?: throw IOException("OSV result $index is malformed.")
                        val vulns = item.optJSONArray("vulns")
                        val matches = buildList {
                            if (vulns != null) {
                                for (v in 0 until vulns.length()) {
                                    val vuln = vulns.optJSONObject(v) ?: continue
                                    val id = vuln.optString("id").trim()
                                    if (id.matches(OSV_ID)) {
                                        add(OsvVulnerabilityId(id, vuln.optString("modified").ifBlank { null }))
                                    }
                                }
                            }
                        }
                        add(matches)
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun readBoundedUtf8(input: java.io.InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_RESPONSE_BYTES) {
                throw IOException("OSV response exceeds the 2 MiB safety limit.")
            }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val OSV_QUERY_BATCH_URL = "https://api.osv.dev/v1/querybatch"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_REQUEST_BYTES = 64 * 1024
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        val OSV_ID = Regex("^(?:GHSA-[A-Za-z0-9-]+|[A-Z][A-Z0-9_-]+-\\d{4}-\\d+)$")
    }
}
