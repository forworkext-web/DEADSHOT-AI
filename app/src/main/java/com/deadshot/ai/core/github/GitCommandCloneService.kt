package com.deadshot.ai.core.github

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File
import java.net.URI
import java.util.UUID

data class GitCloneCommand(
    val owner: String,
    val repository: String,
    val remoteUrl: String,
    val branch: String?,
    val depth: Int?,
    val destinationName: String
) {
    val fullName: String get() = "$owner/$repository"
}

data class GitCloneReceipt(
    val fullName: String,
    val remoteUrl: String,
    val branch: String,
    val headSha: String,
    val workspacePath: String,
    val sourceFileCount: Int,
    val shallow: Boolean
)

/** Parses one allowlisted Git command; this is not an arbitrary shell. */
object GitCloneCommandParser {
    private val branchPattern = Regex("^[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$")
    private val destinationPattern = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$")

    fun parse(command: String): GitCloneCommand {
        val input = command.trim()
        require(input.length in 10..2_048) { "Enter one complete git clone command." }
        require(!input.any { it in charArrayOf(';', '&', '|', '<', '>', '$', '\n', '\r') } &&
            !input.contains(96.toChar())) {
            "Shell operators and command chaining are not supported."
        }
        require(!input.contains('"') && !input.contains(39.toChar()) && !input.contains(92.toChar())) {
            "Quotes and escape sequences are not accepted. Paste a plain git clone command."
        }
        val tokens = input.split(Regex("\\s+")).filter { it.isNotBlank() }
        require(tokens.size >= 3 && tokens[0].equals("git", ignoreCase = true) && tokens[1].equals("clone", ignoreCase = true)) {
            "Only the git clone command is supported here."
        }

        var index = 2
        var branch: String? = null
        var depth: Int? = null
        while (index < tokens.size && tokens[index].startsWith("-")) {
            when (val option = tokens[index]) {
                "--depth" -> {
                    require(index + 1 < tokens.size) { "--depth requires a number." }
                    val selectedDepth = tokens[index + 1].toIntOrNull()
                        ?: throw IllegalArgumentException("Clone depth must be a number.")
                    require(selectedDepth in 1..100_000) { "Clone depth must be between 1 and 100000." }
                    depth = selectedDepth
                    index += 2
                }
                "--branch", "-b" -> {
                    require(index + 1 < tokens.size) { "$option requires a branch name." }
                    val selectedBranch = tokens[index + 1]
                    require(branchPattern.matches(selectedBranch) && !selectedBranch.contains("..") && !selectedBranch.endsWith("/")) {
                        "Branch name is invalid."
                    }
                    branch = selectedBranch
                    index += 2
                }
                else -> throw IllegalArgumentException("Unsupported git clone option: $option")
            }
        }

        val positional = tokens.drop(index)
        require(positional.size in 1..2) { "Provide one GitHub URL and at most one destination folder." }
        val remoteToken = positional[0].trimEnd('.', ',', ';', ')', ']')
        val remote = URI(remoteToken)
        require(remote.scheme?.equals("https", true) == true && remote.host?.equals("github.com", true) == true) {
            "For safety, this console currently accepts HTTPS GitHub repository URLs only."
        }
        require(remote.userInfo == null && remote.query == null && remote.fragment == null && remote.port == -1) {
            "Do not embed credentials, query strings or custom ports in the repository URL."
        }
        val parts = remote.path.trim('/').split('/').filter { it.isNotBlank() }
        require(parts.size == 2) { "Use a repository URL in the form https://github.com/owner/repository.git." }
        val owner = parts[0]
        val repository = parts[1].removeSuffix(".git")
        require(owner.matches(Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?$"))) { "GitHub owner name is invalid." }
        require(repository.matches(Regex("^[A-Za-z0-9_.-]{1,100}$")) && repository != "." && repository != "..") {
            "GitHub repository name is invalid."
        }
        val destination = positional.getOrNull(1) ?: "$owner-$repository".take(80)
        require(destinationPattern.matches(destination) && destination != "." && destination != "..") {
            "Destination folder name is invalid."
        }
        return GitCloneCommand(
            owner = owner,
            repository = repository,
            remoteUrl = "https://github.com/$owner/$repository.git",
            branch = branch,
            depth = depth,
            destinationName = destination
        )
    }
}

/**
 * Performs a real JGit clone in app-private storage and preserves Git history.
 * It never executes repository hooks, Gradle tasks or other repository scripts.
 */
class GitCommandCloneService(context: Context) {
    private val root = File(context.applicationContext.filesDir, "repositories")

    suspend fun clone(commandText: String, accessToken: String? = null): GitCloneReceipt {
        val request = GitCloneCommandParser.parse(commandText)
        return withContext(Dispatchers.IO) {
            val job = currentCoroutineContext()[Job]
            root.mkdirs()
            val destination = File(root, request.destinationName + "-" + UUID.randomUUID().toString().take(8))
            val monitor = object : ProgressMonitor {
                override fun start(totalTasks: Int) = Unit
                override fun beginTask(title: String, totalWork: Int) = Unit
                override fun update(completed: Int) {
                    job?.let { if (!it.isActive) throw kotlinx.coroutines.CancellationException("Git clone cancelled.") }
                }
                override fun endTask() = Unit
                override fun isCancelled(): Boolean = job?.isActive == false
            }
            try {
                val clone = Git.cloneRepository()
                    .setURI(request.remoteUrl)
                    .setDirectory(destination)
                    .setProgressMonitor(monitor)
                    .setCloneAllBranches(request.branch == null && request.depth == null)
                    .setTimeout(45)
                request.branch?.let { selected ->
                    clone.setBranch("refs/heads/$selected")
                    clone.setBranchesToClone(listOf("refs/heads/$selected"))
                }
                request.depth?.let { depth -> clone.setDepth(depth) }
                accessToken?.takeIf { it.isNotBlank() }?.let { token ->
                    require(token.length <= 4_096) { "GitHub access token is too long." }
                    clone.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", token))
                }
                val git = clone.call()
                try {
                    currentCoroutineContext().ensureActive()
                    val head = git.repository.resolve("HEAD")
                        ?: throw IllegalStateException("Git clone completed without a HEAD commit.")
                    val fileCount = destination.walkTopDown()
                        .filter {
                            it.isFile &&
                                it.relativeTo(destination).path != ".git" &&
                                !it.relativeTo(destination).path.startsWith(".git/")
                        }
                        .count()
                    GitCloneReceipt(
                        fullName = request.fullName,
                        remoteUrl = request.remoteUrl,
                        branch = git.repository.branch,
                        headSha = head.name,
                        workspacePath = destination.absolutePath,
                        sourceFileCount = fileCount,
                        shallow = File(destination, ".git/shallow").isFile
                    )
                } finally {
                    git.close()
                }
            } catch (error: Throwable) {
                destination.deleteRecursively()
                throw error
            }
        }
    }
}
