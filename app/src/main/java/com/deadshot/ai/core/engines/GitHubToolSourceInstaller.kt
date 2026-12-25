package com.deadshot.ai.core.engines

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class GitHubToolSourceReceipt(
    val repository: String,
    val commitSha: String,
    val licenseSpdx: String,
    val archiveSha256: String,
    val extractedFiles: Int,
    val extractedBytes: Long,
    val installDirectory: String,
    val installedAtEpochMillis: Long,
    val executionState: String
)

/**
 * Downloads a repository snapshot pinned to a full commit SHA and stages it as
 * an app-private source bundle. It never runs Gradle, shell scripts, binaries,
 * Python, Node.js or repository build hooks. A declared self-contained
 * JavaScript entrypoint is probed only inside AndroidX's out-of-process,
 * heap/time-bounded sandbox; unsupported bundles remain inert source only.
 * Native/dependency integration still requires a reviewed adapter and signed app release.
 */
class GitHubToolSourceInstaller(
    context: Context,
    private val archiveTransport: GitHubArchiveTransport = HttpGitHubArchiveTransport(),
    private val now: () -> Long = System::currentTimeMillis,
    private val candidateVerifier: suspend (GitHubToolCandidate) -> Boolean = {
        GitHubToolDiscoveryClient().revalidate(it)
    }
) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "github-tool-source").canonicalFile

    suspend fun install(candidate: GitHubToolCandidate): GitHubToolSourceReceipt = withContext(Dispatchers.IO) {
        candidate.validate()
        require(candidate.compatible) { "This repository is not compatible with the current Android runtime." }
        require(candidate.executionTarget in setOf(
            GitHubToolExecutionTarget.ANDROID_NATIVE,
            GitHubToolExecutionTarget.ANDROID_NDK,
            GitHubToolExecutionTarget.JAVASCRIPT_SANDBOX
        )) { "Only Android-native source bundles can be staged by this installer." }
        require(isAutoInstallLicense(candidate.licenseSpdx)) {
            "Unknown or review-required licence cannot be installed automatically."
        }
        require(!candidate.archived) { "Archived repositories cannot be installed." }
        val intake = EngineSourceIntakePolicy().assess(
            EngineSourceIntakeRequest(
                repositoryUrl = candidate.repositoryUrl,
                commitSha = candidate.pinnedCommitSha,
                declaredSpdxLicense = candidate.licenseSpdx!!,
                maximumSourceBytes = MAX_ARCHIVE_BYTES
            )
        )
        require(intake.accepted) {
            "Engine Forge source-intake policy rejected this repository: ${intake.blockers.joinToString()}"
        }
        require(candidateVerifier(candidate)) {
            "Repository, pinned commit or licence changed since discovery. Search again before installing."
        }
        // WorkManager may retry after the atomic directory rename but before it
        // records success. Reuse only a fully authenticated, integrity-checked bundle.
        val existing = GitHubToolInstalledCatalog(appContext).find(candidate.repository, candidate.pinnedCommitSha)
        if (existing != null) {
            var reusable = existing
            if (existing.executionState == "SOURCE_ONLY_INACTIVE" &&
                candidate.executionTarget == GitHubToolExecutionTarget.JAVASCRIPT_SANDBOX
            ) {
                val runtimeManifest = SandboxedJavaScriptToolAdapter(appContext).inspect(existing.directory)
                if (runtimeManifest != null) {
                    val metadataFile = File(existing.directory, MANIFEST_FILE)
                    val metadata = JSONObject(metadataFile.readText(Charsets.UTF_8))
                        .put("capabilities", org.json.JSONArray(listOf(runtimeManifest.capability)))
                        .put("executionState", "SANDBOX_READY")
                        .put("runtimeAdapter", SandboxedJavaScriptToolAdapter.RUNTIME_ID)
                        .put("runtimeCapability", runtimeManifest.capability)
                        .put("runtimeEntryPoint", runtimeManifest.entrypoint)
                        .put("executionNotice", "Revalidated and activated through AndroidX out-of-process JavaScript sandbox.")
                    GitHubToolManifestIntegrity.sign(metadata)
                    val replacementFile = File.createTempFile(".manifest-upgrade-", ".tmp", root)
                    try {
                        FileOutputStream(replacementFile).use { stream ->
                            stream.write(metadata.toString(2).toByteArray(Charsets.UTF_8))
                            stream.fd.sync()
                        }
                        java.nio.file.Files.move(
                            replacementFile.toPath(),
                            metadataFile.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE
                        )
                    } finally {
                        replacementFile.delete()
                    }
                    reusable = GitHubToolInstalledCatalog(appContext).find(
                        candidate.repository,
                        candidate.pinnedCommitSha
                    ) ?: throw IllegalStateException("Reactivated tool failed its post-upgrade integrity check.")
                }
            }
            return@withContext GitHubToolSourceReceipt(
                repository = reusable.repository,
                commitSha = reusable.commitSha,
                licenseSpdx = reusable.licenseSpdx,
                archiveSha256 = reusable.archiveSha256,
                extractedFiles = reusable.extractedFiles,
                extractedBytes = reusable.extractedBytes,
                installDirectory = reusable.directory.absolutePath,
                installedAtEpochMillis = reusable.installedAtEpochMillis,
                executionState = reusable.executionState
            )
        }

        root.mkdirs()
        require(root.isDirectory && root.canonicalFile == root) { "Tool source storage is unavailable." }
        val safeName = candidate.repository.replace('/', '_').lowercase()
        val finalDirectory = File(root, "$safeName-${candidate.pinnedCommitSha.take(12)}").canonicalFile
        require(finalDirectory.parentFile == root && !finalDirectory.exists()) {
            "This exact repository revision is already staged or its target path is invalid."
        }
        val temporary = File(root, ".staging-$safeName-${candidate.pinnedCommitSha.take(12)}-${now()}")
        require(temporary.parentFile == root && temporary.mkdirs()) { "Could not create private staging directory." }

        val archiveFile = File.createTempFile(".github-tool-", ".zip", root)
        try {
            val downloadedBytes = archiveTransport.download(
                candidate.repository, candidate.pinnedCommitSha, archiveFile, MAX_ARCHIVE_BYTES
            )
            require(downloadedBytes in 1..MAX_ARCHIVE_BYTES && archiveFile.isFile) {
                "GitHub source archive is empty or too large."
            }
            val archiveSha = sha256(archiveFile)
            val extraction = extractSafely(archiveFile, temporary)
            require(extraction.first > 0) { "GitHub source archive contained no files." }
            val runtimeManifest = if (candidate.executionTarget == GitHubToolExecutionTarget.JAVASCRIPT_SANDBOX) {
                SandboxedJavaScriptToolAdapter(appContext).inspect(temporary)
            } else null
            val executionState = if (runtimeManifest != null) "SANDBOX_READY" else "SOURCE_ONLY_INACTIVE"
            val installedCapabilities = runtimeManifest?.let { setOf(it.capability) } ?: candidate.capabilities
            val sourceTreeSha = sha256Tree(temporary)
            val receipt = GitHubToolSourceReceipt(
                repository = candidate.repository,
                commitSha = candidate.pinnedCommitSha,
                licenseSpdx = candidate.licenseSpdx!!,
                archiveSha256 = archiveSha,
                extractedFiles = extraction.first,
                extractedBytes = extraction.second,
                installDirectory = finalDirectory.absolutePath,
                installedAtEpochMillis = now(),
                executionState = executionState
            )
            val manifest = JSONObject()
                .put("schemaVersion", 1)
                .put("repository", receipt.repository)
                .put("sourceUrl", candidate.repositoryUrl)
                .put("commitSha", receipt.commitSha)
                .put("licenseSpdx", receipt.licenseSpdx)
                .put("capabilities", org.json.JSONArray(installedCapabilities.sorted()))
                .put("archiveSha256", receipt.archiveSha256)
                .put("sourceTreeSha256", sourceTreeSha)
                .put("extractedFiles", receipt.extractedFiles)
                .put("extractedBytes", receipt.extractedBytes)
                .put("installedAtEpochMillis", receipt.installedAtEpochMillis)
                .put("executionState", executionState)
                .put("runtimeAdapter", if (runtimeManifest != null) SandboxedJavaScriptToolAdapter.RUNTIME_ID else JSONObject.NULL)
                .put("runtimeCapability", runtimeManifest?.capability ?: JSONObject.NULL)
                .put("runtimeEntryPoint", runtimeManifest?.entrypoint ?: JSONObject.NULL)
                .put("executionNotice", if (runtimeManifest != null) "Manifest validated; execution is restricted to AndroidX out-of-process JavaScript sandbox." else "Source was staged but no repository code or build hook was executed.")
            GitHubToolManifestIntegrity.sign(manifest)
            File(temporary, MANIFEST_FILE).writeText(manifest.toString(2), Charsets.UTF_8)
            check(temporary.renameTo(finalDirectory)) { "Could not atomically commit staged source bundle." }
            receipt.copy(installDirectory = finalDirectory.absolutePath)
        } catch (error: Exception) {
            temporary.deleteRecursively()
            throw error
        } finally {
            archiveFile.delete()
        }
    }

    private fun extractSafely(archive: File, destination: File): Pair<Int, Long> {
        var count = 0
        var entryCount = 0
        var total = 0L
        var archiveRoot: String? = null
        val seenEntries = mutableSetOf<String>()
        val canonicalRoot = destination.canonicalFile
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= MAX_ENTRIES) { "Archive contains too many entries." }
                val rawName = entry.name.replace('\\', '/').trimEnd('/')
                require(rawName.length <= MAX_ENTRY_PATH_CHARS && rawName.isNotBlank() && !rawName.startsWith("/") &&
                    !rawName.split('/').any { it == ".." || it.isBlank() }) {
                    "Archive contains an unsafe path."
                }
                val parts = rawName.split('/')
                val rootName = parts.first()
                if (archiveRoot == null) archiveRoot = rootName
                require(archiveRoot == rootName) { "Archive contains multiple top-level roots." }
                if (parts.size <= 1) {
                    zip.closeEntry()
                    continue
                }
                val relative = parts.drop(1).joinToString("/")
                if (relative.isBlank()) {
                    zip.closeEntry()
                    continue
                }
                require(seenEntries.add(relative)) { "Archive contains duplicate file paths." }
                val output = File(canonicalRoot, relative).canonicalFile
                require(output.toPath().startsWith(canonicalRoot.toPath()) && output != canonicalRoot) {
                    "Archive entry escapes the private installation directory."
                }
                if (entry.isDirectory) {
                    require(output.mkdirs() || output.isDirectory) { "Could not create an archive directory." }
                    zip.closeEntry()
                    continue
                }
                count++
                require(count <= MAX_FILES) { "Archive contains too many files." }
                val parent = output.parentFile ?: throw IOException("Archive file has no parent directory.")
                require(parent.mkdirs() || parent.isDirectory) { "Could not create an archive file parent." }
                require(parent.canonicalFile.toPath().startsWith(canonicalRoot.toPath())) {
                    "Archive file parent escapes the private installation directory."
                }
                require(!output.exists()) { "Archive attempts to overwrite an existing staged path." }
                FileOutputStream(output).use { stream ->
                    val buffer = ByteArray(16 * 1024)
                    var fileBytes = 0L
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        fileBytes += read
                        total += read
                        require(fileBytes <= MAX_FILE_BYTES && total <= MAX_EXPANDED_BYTES) {
                            "Archive expansion exceeded the safety limit."
                        }
                        stream.write(buffer, 0, read)
                    }
                }
                zip.closeEntry()
            }
        }
        return count to total
    }

    private fun sha256Tree(directory: File): String {
        val root = directory.canonicalFile
        val digest = MessageDigest.getInstance("SHA-256")
        val files = root.walkTopDown().filter { it.isFile && it.name != MANIFEST_FILE }
            .onEach { file ->
                require(file.canonicalFile.toPath().startsWith(root.toPath())) {
                    "Staged source contains a path outside its private directory."
                }
            }
            .sortedBy { it.relativeTo(root).invariantSeparatorsPath }
            .toList()
        require(files.size <= MAX_FILES) { "Staged source contains too many files." }
        files.forEach { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            digest.update(relative.toByteArray(Charsets.UTF_8))
            digest.update(0)
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isAutoInstallLicense(spdx: String?) = spdx?.uppercase() in setOf(
        "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD"
    )

    companion object {
        const val MAX_ARCHIVE_BYTES = 100L * 1024L * 1024L
        private const val MAX_EXPANDED_BYTES = 250L * 1024L * 1024L
        private const val MAX_FILE_BYTES = 50L * 1024L * 1024L
        private const val MAX_FILES = 3_000
        private const val MAX_ENTRIES = 4_000
        private const val MAX_ENTRY_PATH_CHARS = 1_024
        private const val MANIFEST_FILE = ".deadshot-source.json"
    }
}

fun interface GitHubArchiveTransport {
    suspend fun download(repository: String, commitSha: String, destination: File, maxBytes: Long): Long
}

private class HttpGitHubArchiveTransport : GitHubArchiveTransport {
    override suspend fun download(repository: String, commitSha: String, destination: File, maxBytes: Long): Long =
        withContext(Dispatchers.IO) {
            require(repository.matches(Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")))
            require(commitSha.matches(Regex("(?i)^[a-f0-9]{40}$")))
            withTimeout(120_000L) {
                val url = "https://codeload.github.com/$repository/zip/$commitSha"
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 45_000
                    setRequestProperty("Accept", "application/zip")
                    setRequestProperty("User-Agent", "DEADSHOT-AI-Tool-Installer")
                }
                try {
                    val status = connection.responseCode
                    val finalUri = URI(connection.url.toString())
                    require(finalUri.scheme == "https" && finalUri.host in setOf(
                        "codeload.github.com", "github.com", "objects.githubusercontent.com"
                    )) { "GitHub archive redirected to an untrusted host." }
                    if (status !in 200..299) throw IOException("GitHub archive download returned HTTP $status.")
                    val declared = connection.contentLengthLong
                    require(declared <= maxBytes) { "GitHub archive exceeds the download size policy." }
                    var total = 0L
                    FileOutputStream(destination).use { output ->
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                require(total <= maxBytes) {
                                    "GitHub archive exceeded the download size policy."
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                        output.fd.sync()
                    }
                    total
                } finally {
                    connection.disconnect()
                }
            }
        }
}
