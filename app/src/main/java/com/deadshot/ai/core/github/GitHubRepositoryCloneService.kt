package com.deadshot.ai.core.github

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipInputStream

internal fun normalizeSafeGitHubArchivePath(entryName: String): List<String> {
    val normalized = entryName.replace(92.toChar(), '/')
    require(!normalized.startsWith('/')) { "Archive contains an absolute file path." }
    val parts = normalized.split('/').filter { it.isNotEmpty() }
    require(parts.isNotEmpty() && parts.all { part ->
        part != "." && part != ".." && !part.contains(':') && part.all { it.code >= 0x20 }
    }) { "Archive contains an unsafe path." }
    return parts
}

data class GitHubRepositoryCloneResult(
    val fullName: String,
    val commitSha: String,
    val workspaceDirectory: File,
    val fileCount: Int,
    val unpackedBytes: Long,
    val licenseSpdx: String,
    val reusedExistingSnapshot: Boolean
)

/**
 * Downloads a commit-pinned public source snapshot into app-private storage.
 * It does not include Git history and never runs repository or build scripts.
 */
class GitHubRepositoryCloneService(
    context: Context,
    private val inspector: GitHubRepositoryInspector = GitHubRepositoryInspector()
) {
    private val appContext = context.applicationContext

    suspend fun clonePublicRepository(owner: String, repository: String): GitHubRepositoryCloneResult =
        withContext(Dispatchers.IO) {
            require(OWNER_REPO.matches(owner) && OWNER_REPO.matches(repository)) {
                "GitHub owner/repository name is invalid."
            }
            val audit = inspector.inspectPublicRepository(owner, repository)
            require(!audit.isPrivate) { "Private repositories need an authenticated owner-approved connection." }
            require(!audit.archived && !audit.sourceTreeTruncated) {
                "Archived or truncated repositories cannot be safely staged."
            }
            require(audit.licenseDisposition == RepositoryLicenseDisposition.ALLOWLISTED) {
                "Repository license '${audit.licenseSpdx ?: "unknown"}' requires manual review before cloning."
            }

            val commitSha = fetchDefaultBranchCommit(owner, repository, audit.defaultBranch)
            val storageRoot = File(appContext.filesDir, "github-repositories")
            if (!storageRoot.isDirectory && !storageRoot.mkdirs()) {
                throw IOException("Could not create the private GitHub source workspace.")
            }
            val parent = File(File(storageRoot, owner.lowercase()), repository.lowercase())
            if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Could not create the repository workspace.")
            val destination = File(parent, commitSha)
            if (isVerifiedSnapshot(destination, commitSha)) {
                return@withContext readExistingResult(destination, audit.fullName, commitSha, audit.licenseSpdx.orEmpty())
            }

            val archive = File.createTempFile("deadshot-github-", ".zip", storageRoot)
            val staging = File(parent, ".$commitSha-${UUID.randomUUID()}.staging")
            try {
                downloadArchive(owner, repository, commitSha, archive)
                val stats = extractSafely(archive, staging)
                val manifest = JSONObject()
                    .put("schemaVersion", 1)
                    .put("fullName", audit.fullName)
                    .put("commitSha", commitSha)
                    .put("defaultBranch", audit.defaultBranch)
                    .put("licenseSpdx", audit.licenseSpdx)
                    .put("fileCount", stats.first)
                    .put("unpackedBytes", stats.second)
                    .put("sourceStagedOnly", true)
                    .put("repositoryCodeExecuted", false)
                    .put("gitHistoryIncluded", false)
                FileOutputStream(File(staging, SNAPSHOT_MANIFEST)).use { stream ->
                    stream.write(manifest.toString().toByteArray(StandardCharsets.UTF_8))
                    stream.fd.sync()
                }
                if (destination.exists() && !destination.deleteRecursively()) {
                    throw IOException("Could not replace an incomplete earlier source snapshot.")
                }
                if (!staging.renameTo(destination)) throw IOException("Could not commit the verified source snapshot.")
                GitHubRepositoryCloneResult(
                    audit.fullName, commitSha, destination, stats.first, stats.second,
                    audit.licenseSpdx.orEmpty(), false
                )
            } finally {
                archive.delete()
                if (staging.exists()) staging.deleteRecursively()
            }
        }

    private fun fetchDefaultBranchCommit(owner: String, repository: String, branch: String): String {
        val encoded = URLEncoder.encode(branch, StandardCharsets.UTF_8.name()).replace("+", "%20")
        val sha = readJson("https://api.github.com/repos/$owner/$repository/commits/$encoded").optString("sha")
        require(COMMIT_SHA.matches(sha)) { "GitHub did not return a valid immutable commit SHA." }
        return sha.lowercase()
    }

    private suspend fun downloadArchive(owner: String, repository: String, sha: String, destination: File) {
        val connection = (URL("https://codeload.github.com/$owner/$repository/zip/$sha")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/zip")
            setRequestProperty("User-Agent", "DEADSHOT-AI-Android-Repository-Clone/1.0")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText().take(240) }.orEmpty()
                throw IOException("GitHub archive download failed (HTTP $status): $detail")
            }
            require(connection.getHeaderFieldLong("Content-Length", -1L) <= MAX_COMPRESSED_BYTES) {
                "Repository archive exceeds the 64 MiB compressed-size limit."
            }
            var copied = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(destination).use { rawOutput ->
                    rawOutput.buffered(COPY_BUFFER_BYTES).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= MAX_COMPRESSED_BYTES) {
                                "Repository archive exceeded the 64 MiB compressed-size limit."
                            }
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                        rawOutput.fd.sync()
                    }
                }
            }
            require(copied > 0L) { "GitHub returned an empty source archive." }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun extractSafely(archive: File, staging: File): Pair<Int, Long> {
        require(archive.isFile && archive.length() in 1..MAX_COMPRESSED_BYTES) {
            "Downloaded repository archive is empty or too large."
        }
        if (!staging.mkdirs()) throw IOException("Could not create a temporary extraction directory.")
        val root = staging.canonicalFile
        var prefix: String? = null
        var files = 0
        var totalBytes = 0L
        ZipInputStream(FileInputStream(archive).buffered()).use { zip ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zip.nextEntry ?: break
                val parts = normalizeSafeGitHubArchivePath(entry.name)
                if (prefix == null) prefix = parts.first()
                require(parts.first() == prefix) { "Archive contains entries outside its expected root." }
                val relative = parts.drop(1)
                if (relative.isEmpty() || parts.any { it == "__MACOSX" }) {
                    zip.closeEntry()
                    continue
                }
                val target = File(root, relative.joinToString(File.separator)).canonicalFile
                require(target.path.startsWith(root.path + File.separator)) {
                    "Archive attempted to write outside the source workspace."
                }
                if (entry.isDirectory) {
                    if (!target.isDirectory && !target.mkdirs()) throw IOException("Could not create source directory.")
                } else {
                    files++
                    require(files <= MAX_FILES) { "Archive contains more than 12,000 files." }
                    if (!target.parentFile.isDirectory && !target.parentFile.mkdirs()) {
                        throw IOException("Could not create extracted source parent directory.")
                    }
                    var fileBytes = 0L
                    FileOutputStream(target).buffered(COPY_BUFFER_BYTES).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = zip.read(buffer)
                            if (count < 0) break
                            fileBytes += count
                            totalBytes += count
                            require(fileBytes <= MAX_SINGLE_FILE_BYTES && totalBytes <= MAX_UNPACKED_BYTES) {
                                "Archive exceeds the safe expanded-size limit."
                            }
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                    }
                }
                zip.closeEntry()
            }
        }
        require(files > 0) { "GitHub source archive contains no files." }
        return files to totalBytes
    }

    private fun isVerifiedSnapshot(directory: File, sha: String): Boolean = runCatching {
        val manifest = JSONObject(File(directory, SNAPSHOT_MANIFEST).readText(StandardCharsets.UTF_8))
        manifest.optString("commitSha") == sha &&
            manifest.optBoolean("sourceStagedOnly") &&
            !manifest.optBoolean("repositoryCodeExecuted") &&
            manifest.optBoolean("gitHistoryIncluded") == false
    }.getOrDefault(false)

    private fun readExistingResult(directory: File, fullName: String, sha: String, license: String): GitHubRepositoryCloneResult {
        val manifest = JSONObject(File(directory, SNAPSHOT_MANIFEST).readText(StandardCharsets.UTF_8))
        return GitHubRepositoryCloneResult(
            fullName, sha, directory, manifest.optInt("fileCount"),
            manifest.optLong("unpackedBytes"), license, true
        )
    }

    private fun readJson(url: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "DEADSHOT-AI-Android-Repository-Clone/1.0")
        }
        try {
            val status = connection.responseCode
            val input = if (status in 200..299) connection.inputStream else connection.errorStream
            val output = ByteArrayOutputStream()
            input?.use { stream ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_METADATA_BYTES) { "GitHub metadata response exceeded 2 MiB." }
                    output.write(buffer, 0, count)
                }
            }
            if (status !in 200..299) {
                val detail = runCatching {
                    JSONObject(String(output.toByteArray(), StandardCharsets.UTF_8)).optString("message")
                }.getOrNull().orEmpty()
                throw IOException("GitHub API failed (HTTP $status): ${detail.take(240)}")
            }
            return JSONObject(String(output.toByteArray(), StandardCharsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        val OWNER_REPO = Regex("^[A-Za-z0-9_.-]{1,100}$")
        val COMMIT_SHA = Regex("^[a-fA-F0-9]{40}$")
        const val SNAPSHOT_MANIFEST = ".deadshot-source-snapshot.json"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
        const val COPY_BUFFER_BYTES = 128 * 1024
        const val MAX_METADATA_BYTES = 2 * 1024 * 1024
        const val MAX_COMPRESSED_BYTES = 64L * 1024L * 1024L
        const val MAX_UNPACKED_BYTES = 256L * 1024L * 1024L
        const val MAX_SINGLE_FILE_BYTES = 32L * 1024L * 1024L
        const val MAX_FILES = 12_000
    }
}
