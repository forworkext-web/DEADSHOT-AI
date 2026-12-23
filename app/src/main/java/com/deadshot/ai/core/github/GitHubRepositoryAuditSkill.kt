package com.deadshot.ai.core.github

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.skills.DeadshotSkill
import kotlinx.coroutines.CancellationException

internal data class GitHubRepositoryTarget(val owner: String, val repository: String)

internal fun parseGitHubRepositoryTarget(instruction: String): GitHubRepositoryTarget {
    val match = GITHUB_URL.find(instruction) ?: REPO_PAIR.find(instruction)
        ?: throw IllegalArgumentException("Provide a public GitHub repository URL or owner/repository.")
    val owner = match.groupValues[1]
    val repository = match.groupValues[2].removeSuffix(".git")
    require(OWNER_REPO.matches(owner) && OWNER_REPO.matches(repository)) {
        "GitHub repository owner/name is invalid."
    }
    return GitHubRepositoryTarget(owner, repository)
}

private val GITHUB_URL = Regex(
    """(?:https?://)?(?:www\.)?github\.com/([A-Za-z0-9_.-]{1,100})/([A-Za-z0-9_.-]{1,100})(?:\.git)?""",
    RegexOption.IGNORE_CASE
)
private val REPO_PAIR = Regex(
    """(?<![A-Za-z0-9_.-])([A-Za-z0-9_.-]{1,100})/([A-Za-z0-9_.-]{1,100})(?![A-Za-z0-9_.-])"""
)
private val OWNER_REPO = Regex("^[A-Za-z0-9_.-]{1,100}$")

/** Read-only GitHub audit skill. It never executes or integrates repository code. */
class GitHubRepositoryAuditSkill(
    private val inspector: GitHubRepositoryInspector
) : DeadshotSkill {
    override val id: String = "github_repository_intelligence"
    override val displayName: String = "GitHub Repository Intelligence"

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match GitHub Repository Intelligence." }
        val target = parseGitHubRepositoryTarget(task.instruction)
        val audit = inspector.inspectPublicRepository(target.owner, target.repository)
        Result.success(buildString {
            appendLine("GITHUB REPOSITORY AUDIT")
            appendLine("Repository: ${audit.fullName}")
            appendLine("Default branch: ${audit.defaultBranch}")
            appendLine("Visibility: ${if (audit.isPrivate) "PRIVATE" else "PUBLIC"}")
            appendLine("Archived: ${audit.archived}")
            appendLine("Declared license: ${audit.licenseSpdx ?: "UNKNOWN"} (${audit.licenseDisposition})")
            appendLine("Primary language: ${audit.primaryLanguage ?: "UNKNOWN"}")
            appendLine("Kotlin source files: ${audit.kotlinFileCount}")
            appendLine("Java source files: ${audit.javaFileCount}")
            appendLine("Native C/C++ files: ${audit.nativeCppFileCount}")
            appendLine("Android manifest: ${audit.hasAndroidManifest}")
            appendLine("Gradle build: ${audit.hasGradleBuild}")
            appendLine("Gradle wrapper: ${audit.hasGradleWrapper}")
            appendLine("Source tree truncated: ${audit.sourceTreeTruncated}")
            appendLine("Recommendation: ${audit.recommendation}")
            appendLine("WARNINGS:")
            audit.warnings.forEach { appendLine("- $it") }
            appendLine("LIMITATION: Metadata/tree inspection is not source-code security analysis, dependency vulnerability scanning, legal review, build verification or approval to copy code into the APK.")
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
