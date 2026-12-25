package com.deadshot.ai.core.engines

import android.content.Context
import org.json.JSONObject
import java.io.File

data class InstalledGitHubToolBundle(
    val repository: String,
    val commitSha: String,
    val licenseSpdx: String,
    val archiveSha256: String,
    val sourceTreeSha256: String,
    val capabilities: Set<String>,
    val extractedFiles: Int,
    val extractedBytes: Long,
    val directory: File,
    val installedAtEpochMillis: Long,
    val executionState: String
)

/**
 * Local inventory for previously staged GitHub tool sources.
 * A source bundle is reported as installed only when its private directory,
 * manifest, pinned commit and archive receipt are structurally valid.
 */
class GitHubToolInstalledCatalog(context: Context) {
    private val root = File(context.applicationContext.filesDir, "github-tool-source").canonicalFile

    fun all(): List<InstalledGitHubToolBundle> {
        if (!root.isDirectory || root.canonicalFile != root) return emptyList()
        return root.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory && it.canonicalFile.parentFile == root }
            ?.mapNotNull(::readBundle)
            ?.sortedByDescending { it.installedAtEpochMillis }
            ?.toList()
            .orEmpty()
    }

    fun find(repository: String, commitSha: String? = null): InstalledGitHubToolBundle? =
        all().firstOrNull {
            it.repository.equals(repository, ignoreCase = true) &&
                (commitSha == null || it.commitSha.equals(commitSha, ignoreCase = true))
        }

    fun findRelevant(taskDescription: String, limit: Int = 8, runnableOnly: Boolean = true): List<InstalledGitHubToolBundle> {
        require(limit in 1..20)
        val terms = taskDescription.lowercase().split(Regex("[^\\p{L}\\p{N}\\p{M}]+"))
            .filter { it.length >= 3 }.toSet()
        if (terms.isEmpty()) return emptyList()
        return all().filter { !runnableOnly || it.executionState == "SANDBOX_READY" }.mapNotNull { bundle ->
            val haystack = (bundle.repository + " " + bundle.capabilities.joinToString(" "))
                .lowercase()
            val score = terms.count { term -> haystack.contains(term) }
            if (score == 0) null else bundle to score
        }.sortedWith(compareByDescending<Pair<InstalledGitHubToolBundle, Int>> { it.second }
            .thenByDescending { it.first.installedAtEpochMillis })
            .take(limit)
            .map { it.first }
    }

    private fun readBundle(directory: File): InstalledGitHubToolBundle? = runCatching {
        val canonical = directory.canonicalFile
        require(canonical.parentFile == root)
        val manifestFile = File(canonical, MANIFEST_FILE).canonicalFile
        require(manifestFile.parentFile == canonical && manifestFile.isFile && manifestFile.length() <= MAX_MANIFEST_BYTES)
        val json = JSONObject(manifestFile.readText(Charsets.UTF_8))
        require(GitHubToolManifestIntegrity.verify(json)) { "Installed tool receipt failed its Android Keystore authentication check." }
        require(json.optInt("schemaVersion", 0) == 1)
        val repository = json.getString("repository")
        require(repository.matches(REPOSITORY))
        val commit = json.getString("commitSha")
        require(commit.matches(FULL_SHA))
        val archiveSha = json.getString("archiveSha256")
        require(archiveSha.matches(SHA256))
        val sourceTreeSha = json.getString("sourceTreeSha256")
        require(sourceTreeSha.matches(SHA256) && sha256Tree(canonical).equals(sourceTreeSha, ignoreCase = true)) {
            "Installed source bundle failed its source-tree integrity check."
        }
        val license = json.getString("licenseSpdx")
        require(license.isNotBlank() && license.length <= 100)
        val capabilities = json.getJSONArray("capabilities").let { values ->
            buildSet { for (i in 0 until values.length()) add(values.getString(i)) }
        }
        require(capabilities.size <= 64)
        InstalledGitHubToolBundle(
            repository = repository,
            commitSha = commit,
            licenseSpdx = license,
            archiveSha256 = archiveSha,
            sourceTreeSha256 = sourceTreeSha,
            capabilities = capabilities,
            extractedFiles = json.getInt("extractedFiles").also { require(it in 1..MAX_FILES) },
            extractedBytes = json.getLong("extractedBytes").also { require(it in 1..MAX_EXPANDED_BYTES) },
            directory = canonical,
            installedAtEpochMillis = json.getLong("installedAtEpochMillis").also { require(it > 0) },
            executionState = json.getString("executionState").also { require(it in setOf("SOURCE_ONLY_INACTIVE", "SANDBOX_READY")) }
        )
    }.getOrNull()

    private fun sha256Tree(directory: File): String {
        val root = directory.canonicalFile
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val files = root.walkTopDown().filter { it.isFile && it.name != MANIFEST_FILE }
            .onEach { file ->
                require(file.canonicalFile.toPath().startsWith(root.toPath()))
            }
            .sortedBy { it.relativeTo(root).invariantSeparatorsPath }
            .toList()
        require(files.size <= MAX_FILES)
        files.forEach { file ->
            digest.update(file.relativeTo(root).invariantSeparatorsPath.toByteArray(Charsets.UTF_8))
            digest.update(0)
            file.inputStream().use { input ->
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

    private companion object {
        const val MANIFEST_FILE = ".deadshot-source.json"
        const val MAX_MANIFEST_BYTES = 32 * 1024L
        const val MAX_FILES = 3_000
        const val MAX_EXPANDED_BYTES = 250L * 1024L * 1024L
        val REPOSITORY = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
        val FULL_SHA = Regex("(?i)^[a-f0-9]{40}$")
        val SHA256 = Regex("(?i)^[a-f0-9]{64}$")
    }
}
