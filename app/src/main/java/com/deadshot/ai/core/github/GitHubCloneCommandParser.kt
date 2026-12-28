package com.deadshot.ai.core.github

import java.net.URI

data class GitHubCloneTarget(val owner: String, val repository: String)

/** Parses one GitHub clone command. Arbitrary shell text is never executed. */
object GitHubCloneCommandParser {
    private val namePattern = Regex("^[A-Za-z0-9_.-]{1,100}$")

    fun parse(command: String): GitHubCloneTarget {
        val input = command.trim()
        require(input.length in 1..512) { "Enter one GitHub clone command." }
        val tokens = input.split(Regex("\\s+"))
        require(tokens.size == 3 && tokens[0].equals("git", true) && tokens[1].equals("clone", true)) {
            "Use exactly: git clone https://github.com/owner/repository.git"
        }
        val target = tokens[2].removeSurrounding("\"", "\"").removeSurrounding("'", "'")
        require(!target.startsWith("-")) { "Clone flags are not accepted in the command field." }
        val path = if (target.startsWith("git@github.com:", ignoreCase = true)) {
            target.substringAfter(':')
        } else {
            val uri = try { URI(target) } catch (_: Exception) {
                throw IllegalArgumentException("Repository URL is invalid.")
            }
            require(uri.scheme.equals("https", true) && uri.host.equals("github.com", true)) {
                "Only HTTPS URLs from github.com or git@github.com SSH URLs are accepted."
            }
            require(uri.userInfo == null && uri.port == -1 && uri.rawQuery == null && uri.rawFragment == null) {
                "Repository URL must not contain credentials, ports, queries or fragments."
            }
            uri.path.removePrefix("/")
        }
        val parts = path.removeSuffix("/").split('/')
        require(parts.size == 2) { "Repository URL must contain exactly owner/repository." }
        val owner = parts[0]
        val repository = parts[1].removeSuffix(".git")
        require(namePattern.matches(owner) && owner != "." && owner != "..") { "GitHub owner name is invalid." }
        require(namePattern.matches(repository) && repository != "." && repository != "..") { "GitHub repository name is invalid." }
        return GitHubCloneTarget(owner, repository)
    }
}
