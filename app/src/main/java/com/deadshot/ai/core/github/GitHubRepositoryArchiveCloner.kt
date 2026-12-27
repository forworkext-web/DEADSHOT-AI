package com.deadshot.ai.core.github

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.skills.DeadshotSkill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

data class GitHubRepositoryCloneReceipt(
    val fullName: String,
    val branch: String,
    val directory: File,
    val files: Int,
    val bytes: Long,
    val manifest: File
)

/**
 * Downloads a public GitHub source snapshot into app-private staging.
 * Extracted source is data only: this class never runs scripts, Gradle, binaries or plugins.
 */
class GitHubRepositoryArchiveCloner(private val root: File) {
    suspend fun clonePublicRepository(owner: String, repository: String, audit: GitHubRepositoryAudit): GitHubRepositoryCloneReceipt =
        withContext(Dispatchers.IO) {
            require(owner.matches(OWNER) && repository.matches(OWNER)) { "Invalid GitHub repository identity." }
            require(audit.fullName.equals("$owner/$repository", ignoreCase = true)) { "Repository audit identity mismatch." }
            require(!audit.archived && !audit.sourceTreeTruncated) { "Archived or truncated repositories cannot be imported." }
            require(audit.licenseDisposition == RepositoryLicenseDisposition.ALLOWLISTED &&
                audit.recommendation == RepositoryRecommendation.ANDROID_CANDIDATE
            ) { "Repository license or Android suitability requires manual review; cloning was blocked." }
            if (!root.exists() && !root.mkdirs()) throw IOException("Could not create private repository staging.")
            val staging = File(root, ".staging-" + UUID.randomUUID().toString().replace("-", ""))
            if (!staging.mkdirs()) throw IOException("Could not create isolated repository staging directory.")
            var committed = false
            try {
                val urlBranch = URLEncoder.encode(audit.defaultBranch, StandardCharsets.UTF_8.name()).replace("+", "%20")
                val connection = (URL("https://api.github.com/repos/$owner/$repository/zipball/$urlBranch").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    useCaches = false
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "DEADSHOT-AI-Source-Stager/1.0")
                }
                var fileCount = 0
                var totalBytes = 0L
                val index = JSONArray()
                try {
                    val status = connection.responseCode
                    if (status !in 200..299) throw IOException("GitHub source archive failed (HTTP $status).")
                    ZipInputStream(connection.inputStream.buffered()).use { zip ->
                        var rootPrefix: String? = null
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            val raw = entry.name
                            require(!raw.startsWith("/") && !raw.contains('\\') && !raw.contains('\u0000')) {
                                "Archive contains an unsafe path."
                            }
                            val normalizedEntry = raw.trimEnd('/')
                            if (normalizedEntry.isBlank()) {
                                zip.closeEntry()
                                continue
                            }
                            val segments = normalizedEntry.split('/')
                            require(segments.none { it.isBlank() || it == "." || it == ".." }) {
                                "Archive contains path traversal or an invalid root."
                            }
                            if (rootPrefix == null) rootPrefix = segments.first() + "/"
                            // GitHub ZIP archives normally begin with a single top-level directory.
                            // Accept that directory entry and skip it; every extracted file must remain below it.
                            if (segments.size == 1 && raw.endsWith("/")) {
                                zip.closeEntry()
                                continue
                            }
                            require(segments.size >= 2 && normalizedEntry.startsWith(rootPrefix!!)) {
                                "Archive contains more than one root directory."
                            }
                            val relative = normalizedEntry.removePrefix(rootPrefix!!).trimEnd('/')
                            if (relative.isBlank()) {
                                zip.closeEntry()
                                continue
                            }
                            val destination = File(staging, relative)
                            val canonicalRoot = staging.canonicalFile
                            val canonicalDestination = destination.canonicalFile
                            require(canonicalDestination.path.startsWith(canonicalRoot.path + File.separator)) {
                                "Archive entry escapes the staging directory."
                            }
                            if (entry.isDirectory) {
                                if (!destination.exists() && !destination.mkdirs()) throw IOException("Could not create imported source directory.")
                            } else {
                                fileCount++
                                require(fileCount <= MAX_FILES) { "Repository exceeds the $MAX_FILES-file import limit." }
                                destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Could not create source parent directory.") }
                                val digest = MessageDigest.getInstance("SHA-256")
                                var fileBytes = 0L
                                FileOutputStream(destination).use { output ->
                                    val buffer = ByteArray(32 * 1024)
                                    while (true) {
                                        val count = zip.read(buffer)
                                        if (count < 0) break
                                        fileBytes += count
                                        totalBytes += count
                                        require(fileBytes <= MAX_FILE_BYTES && totalBytes <= MAX_TOTAL_BYTES) {
                                            "Repository archive exceeds the bounded source import size."
                                        }
                                        digest.update(buffer, 0, count)
                                        output.write(buffer, 0, count)
                                    }
                                    output.fd.sync()
                                }
                                index.put(JSONObject()
                                    .put("path", relative)
                                    .put("size_bytes", fileBytes)
                                    .put("sha256", digest.digest().joinToString("") { "%02x".format(it) }))
                            }
                            zip.closeEntry()
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                require(fileCount > 0) { "GitHub archive contained no source files." }
                val manifest = JSONObject()
                    .put("repository", audit.fullName)
                    .put("default_branch", audit.defaultBranch)
                    .put("cloned_at_epoch_ms", System.currentTimeMillis())
                    .put("file_count", fileCount)
                    .put("total_bytes", totalBytes)
                    .put("review_state", "SOURCE_ONLY_UNREVIEWED")
                    .put("execution_enabled", false)
                    .put("files", index)
                val manifestFile = File(staging, "DEADSHOT_SOURCE_REVIEW.json")
                manifestFile.writeText(manifest.toString(2), Charsets.UTF_8)
                val destination = File(root, owner.lowercase() + "_" + repository.lowercase() + "_" +
                    UUID.randomUUID().toString().replace("-", "").take(10))
                if (!staging.renameTo(destination)) throw IOException("Could not atomically commit repository source snapshot.")
                committed = true
                GitHubRepositoryCloneReceipt(audit.fullName, audit.defaultBranch, destination, fileCount, totalBytes, File(destination, manifestFile.name))
            } finally {
                if (!committed) staging.deleteRecursively()
            }
        }

    companion object {
        private val OWNER = Regex("^[A-Za-z0-9_.-]{1,100}$")
        private const val MAX_FILES = 2_500
        private const val MAX_FILE_BYTES = 12L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 80L * 1024 * 1024
    }
}

/** Owner requests a public, license-allowlisted source snapshot; no downloaded code is executed. */
class GitHubRepositoryCloneSkill(
    private val inspector: GitHubRepositoryInspector,
    private val cloner: GitHubRepositoryArchiveCloner
) : DeadshotSkill {
    override val id: String = "github_repository_clone"
    override val displayName: String = "GitHub Repository Source Import"

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID mismatch." }
        require(task.sensitivity == DataSensitivity.PUBLIC) { "Repository cloning accepts public repository metadata only." }
        val target = parseGitHubRepositoryTarget(task.instruction)
        val audit = inspector.inspectPublicRepository(target.owner, target.repository)
        val receipt = cloner.clonePublicRepository(target.owner, target.repository, audit)
        Result.success(buildString {
            appendLine("GITHUB SOURCE SNAPSHOT IMPORTED")
            appendLine("Repository: ${receipt.fullName}")
            appendLine("Branch: ${receipt.branch}")
            appendLine("Files: ${receipt.files}")
            appendLine("Uncompressed bytes: ${receipt.bytes}")
            appendLine("Staging directory: ${receipt.directory.name}")
            appendLine("Manifest: ${receipt.manifest.name}")
            appendLine("Status: SOURCE_ONLY_UNREVIEWED")
            appendLine("Execution: DISABLED — a separately reviewed, statically compiled Android adapter is required.")
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
